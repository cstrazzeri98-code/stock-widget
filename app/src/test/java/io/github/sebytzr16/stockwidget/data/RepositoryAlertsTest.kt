package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.YahooProvider
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Period-alert history caching: failures retry, and histories of deleted alerts are pruned. */
class RepositoryAlertsTest {

    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    @Test(timeout = 10_000)
    fun failedHistoryFetchIsRetriedOnTheNextRefresh() = runBlocking {
        val provider = RecordingProvider()
        val repo = repository(provider)
        repo.addAlert("AAPL", AlertKind.PCT_PERIOD, 5.0, periodDays = 5)

        repo.refresh(force = true)
        assertEquals(1, provider.historyCalls)
        assertTrue(repo.market.value.dailyCloses.isEmpty())

        // A failed history fetch must not silence the alert for the whole 6-hour cache window.
        provider.historySucceeds = true
        repo.refresh(force = true)
        assertEquals(2, provider.historyCalls)
        assertTrue(repo.market.value.dailyCloses.containsKey("AAPL"))
    }

    @Test(timeout = 10_000)
    fun dailyClosesArePrunedWhenThePeriodAlertIsDeleted() = runBlocking {
        val provider = RecordingProvider().apply { historySucceeds = true }
        val repo = repository(provider)
        repo.addAlert("AAPL", AlertKind.PCT_PERIOD, 5.0, periodDays = 5)
        repo.refresh(force = true)
        assertTrue(repo.market.value.dailyCloses.containsKey("AAPL"))

        repo.deleteAlert(repo.user.value.alerts.single().id)
        repo.refresh(force = true)
        assertTrue(repo.market.value.dailyCloses.isEmpty())
    }

    @Test(timeout = 10_000)
    fun oneDayChartUsesEachFreshQuoteResponseEvenAfterAnOlderRangeWasCached() = runBlocking {
        val fixture = javaClass.getResource("/chart/aapl-1d-prepost.json")!!.readText()
        val updated = JSONObject(fixture)
        updated.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
            .getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)
            .getJSONArray("close").put(0, 999.0)
        var calls = 0
        val client = YahooClient(YahooClient.USER_AGENT, System::currentTimeMillis, {}, { 0L }) {
            calls++
            YahooClient.Response(200, if (calls == 1) fixture else updated.toString())
        }
        val repo = repository(YahooProvider(client))
        val before = repo.range("AAPL", ChartRange.D1)!!
        assertEquals(1, calls)

        repo.refresh(force = true, only = setOf("AAPL"))
        val after = repo.range("AAPL", ChartRange.D1)!!
        assertEquals(2, calls)
        assertTrue(before != after)
        assertEquals(repo.market.value.quotes.getValue("AAPL").dayChart, after)
    }

    private fun repository(provider: MarketDataProvider) =
        Repository(FileStore(temp.root), provider, scope, SilentEffects, Dispatchers.Unconfined, null)

    @Test(timeout = 10_000)
    fun freshYahooQuoteWithoutBarsFallsThroughToHistory() = runBlocking {
        val fixture = javaClass.getResource("/chart/aapl-1d-prepost.json")!!.readText()
        val client = YahooClient(YahooClient.USER_AGENT, System::currentTimeMillis, {}, { 0L }) {
            YahooClient.Response(200, fixture)
        }
        FileStore(temp.root).saveMarket(MarketData(quotes = mapOf(
            "AAPL" to Quote("AAPL", price = 100.0, fetchedAt = System.currentTimeMillis()),
        )))
        val repo = repository(YahooProvider(client))
        assertTrue(repo.range("AAPL", ChartRange.D1)!!.points.size >= 2)
    }

    @Test(timeout = 10_000)
    fun chartFetchKeepsItsSeriesWhenConcurrentQuoteHasNoBars() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val series = RangeSeries(listOf(PricePoint(1, 100.0), PricePoint(2, 101.0)), 99.0)
        val provider = object : MarketDataProvider by RecordingProvider() {
            override suspend fun history(symbol: String, range: ChartRange): ProviderResult<RangeSeries> {
                started.complete(Unit)
                resume.await()
                return ProviderResult.Success(series)
            }
        }
        val repo = repository(provider)
        val pending = async { repo.range("AAPL", ChartRange.D1) }
        started.await()
        repo.refresh(force = true, only = setOf("AAPL"))
        resume.complete(Unit)
        assertEquals(series, pending.await())
    }

    private class RecordingProvider : MarketDataProvider {
        var historyCalls = 0
        var historySucceeds = false

        override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> {
            val now = System.currentTimeMillis()
            return ProviderResult.Success(
                Quote(symbol, name ?: symbol, price = 100.0, previousClose = 100.0, fetchedAt = now, marketTime = now),
            )
        }

        override suspend fun history(symbol: String, range: ChartRange): ProviderResult<RangeSeries> {
            historyCalls++
            if (!historySucceeds) return ProviderResult.Failure(ProviderError.Unavailable)
            val now = System.currentTimeMillis()
            val points = listOf(
                PricePoint(now - 10 * 86_400_000L, 95.0),
                PricePoint(now - 1 * 86_400_000L, 99.0),
            )
            return ProviderResult.Success(RangeSeries(points, 95.0))
        }

        override suspend fun search(query: String): ProviderResult<List<SearchResult>> =
            ProviderResult.Failure(ProviderError.Unavailable)

        override suspend fun news(symbol: String, includeRss: Boolean): ProviderResult<List<NewsItem>> =
            ProviderResult.Failure(ProviderError.Unavailable)
    }

    private object SilentEffects : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
