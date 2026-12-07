package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections

class RepositoryVisibleRefreshTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    /** A watchlist of three stocks plus a EUR holding, so a full refresh would also fetch FX. */
    private fun seededStore(): FileStore = FileStore(temp.root).apply {
        saveUser(
            UserData(
                items = listOf(WatchItem("AAPL", "Apple"), WatchItem("MSFT", "Microsoft"), WatchItem("NVDA", "Nvidia")),
                holdings = mapOf("SAP" to Holding(shares = 1.0, avgCost = 100.0)),
                settings = Settings(homeCurrency = "USD"),
            ),
        )
    }

    @Test(timeout = 10_000)
    fun liveRefreshOnlyAsksForTheVisibleSymbolsAndSkipsFx() = runBlocking {
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val repo = Repository(seededStore(), RecordingProvider(requested), scope, SilentEffects, Dispatchers.Unconfined)

        repo.refreshVisible(setOf("AAPL"))

        // Only the symbol on screen is fetched: no other watchlist stock and no EURUSD=X pair.
        assertEquals(listOf("AAPL"), requested.toList())
        assertEquals(5.0, repo.market.value.quotes.getValue("AAPL").price, 0.0)
        assertTrue("other symbols stay unfetched", "MSFT" !in repo.market.value.quotes)
    }

    @Test(timeout = 10_000)
    fun liveRefreshNeverMovesTheNormalRefreshGap() = runBlocking {
        val repo = Repository(seededStore(), RecordingProvider(Collections.synchronizedList(mutableListOf())), scope, SilentEffects, Dispatchers.Unconfined)
        val before = repo.market.value.lastAttempt

        repo.refreshVisible(setOf("AAPL"))

        // The full-refresh timestamp is untouched, so MIN_REFRESH_GAP stays on its own cadence.
        assertEquals(before, repo.market.value.lastAttempt)
    }

    private class RecordingProvider(private val requested: MutableList<String>) : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)

        override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> {
            requested += symbol
            return ProviderResult.Success(Quote(symbol, name ?: symbol, price = 5.0))
        }

        override suspend fun history(symbol: String, range: ChartRange) = unavailable
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean) = unavailable
    }

    private object SilentEffects : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
