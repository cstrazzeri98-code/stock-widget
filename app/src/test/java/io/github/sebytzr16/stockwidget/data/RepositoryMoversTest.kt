package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Mover
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.MoversSnapshot
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.moversKey
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.MoversProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger

class RepositoryMoversTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    @Test(timeout = 10_000)
    fun quoteRefreshDoesNotWaitBehindABlockedMoversFetch() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val repo = repository(moversFactory = { _, _ -> blockingMovers(gate) })

        val moversJob = launch { repo.refreshMovers() }
        yield()
        // The movers network call is still blocked, but the quote refresh must return promptly.
        val result = withTimeout(2_000) { repo.refresh(force = true) }
        assertEquals(0, result.ok)
        assertFalse("no spinner is left behind", repo.refreshing.value)

        gate.complete(Unit)
        moversJob.join()
        assertEquals(Settings.DEFAULT_MOVERS_CATEGORIES.size, repo.market.value.movers.size)
    }

    @Test(timeout = 10_000)
    fun failedMoversAttemptIsNotRepeatedWithinAMinute() = runBlocking {
        val calls = AtomicInteger()
        val repo = repository(moversFactory = { _, _ ->
            object : MoversProvider<MoversSnapshot> {
                override suspend fun movers(): ProviderResult<MoversSnapshot> {
                    calls.incrementAndGet()
                    return ProviderResult.Failure(ProviderError.Network)
                }
            }
        })

        repo.refreshMovers()
        val afterFirst = calls.get()
        assertEquals(Settings.DEFAULT_MOVERS_CATEGORIES.size, afterFirst)

        // Coming back to the foreground while offline must not re-issue the failing requests.
        repo.refreshMovers()
        assertEquals(afterFirst, calls.get())
        assertTrue(repo.market.value.movers.isEmpty())

        // An explicit pull-to-refresh may bypass the throttle.
        repo.refreshMovers(force = true)
        assertEquals(afterFirst * 2, calls.get())
    }

    @Test(timeout = 10_000)
    fun freshMoversAreNotRefetchedByPullToRefresh() = runBlocking {
        val calls = AtomicInteger()
        val repo = repository(moversFactory = { _, category ->
            object : MoversProvider<MoversSnapshot> {
                override suspend fun movers(): ProviderResult<MoversSnapshot> {
                    calls.incrementAndGet()
                    return ProviderResult.Success(snapshot(category))
                }
            }
        })

        repo.refreshMovers()
        assertEquals(Settings.DEFAULT_MOVERS_CATEGORIES.size, calls.get())
        val cached = repo.market.value.movers

        // A forced pull skips the one-minute throttle but still honours the 15-minute TTL.
        repo.refreshMovers(force = true)
        assertEquals(Settings.DEFAULT_MOVERS_CATEGORIES.size, calls.get())
        assertEquals(cached, repo.market.value.movers)
    }

    @Test(timeout = 10_000)
    fun refreshingShowsWhileWaitingForAnotherRefresh() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val store = store()
        store.saveUser(UserData(items = listOf(WatchItem("AAPL", "Apple"))))
        val repo = repository(store = store, provider = blockingQuotes(entered, gate))

        val targeted = launch { repo.refresh(force = true, only = setOf("AAPL")) }
        entered.await()
        assertFalse("a targeted refresh does not show the full spinner", repo.refreshing.value)

        val full = launch { repo.refresh(force = true) }
        yield()
        assertTrue("the spinner shows while waiting for the lock", repo.refreshing.value)

        gate.complete(Unit)
        targeted.join()
        full.join()
        assertFalse(repo.refreshing.value)
    }

    @Test(timeout = 10_000)
    fun targetedRefreshFetchesAndKeepsAnUntrackedMoverQuote() = runBlocking {
        val repo = repository(provider = QuoteProvider)

        // A tapped top gainer is in no list or widget, so a full refresh never tracks it.
        val result = repo.refresh(force = true, only = setOf("TOP"))

        assertEquals(1, result.ok)
        assertEquals(5.0, repo.market.value.quotes.getValue("TOP").price, 0.0)
    }

    @Test(timeout = 10_000)
    fun fullRefreshKeepsTheQuotesOfCachedMovers() = runBlocking {
        val store = store()
        store.saveUser(UserData(items = listOf(WatchItem("MSFT", "Microsoft"))))
        store.saveMarket(
            MarketData(
                quotes = mapOf("AAPL" to Quote("AAPL", price = 5.0)),
                movers = mapOf(moversKey(MoverRegion.US, MoverCategory.GAINERS) to snapshot(MoverCategory.GAINERS)),
            ),
        )
        val repo = repository(store = store, provider = QuoteProvider)

        repo.refresh(force = true)

        // The quote is not tracked by any list, but the cached movers list keeps it so the
        // detail screen of a tapped mover can still render after a refresh.
        assertEquals(5.0, repo.market.value.quotes.getValue("AAPL").price, 0.0)
    }

    @Test(timeout = 10_000)
    fun aMoversWidgetFetchesItsCategoryWithTheHomeStripOff() = runBlocking {
        val store = store()
        store.saveUser(
            UserData(
                settings = Settings(moversEnabled = false, moversCategories = emptyList()),
                widgetConfigs = mapOf(
                    5 to WidgetConfig.create(5, WidgetKind.LIST, WidgetSource.Movers("losers")),
                ),
            ),
        )
        val calls = AtomicInteger()
        val repo = repository(store = store, moversFactory = { _, category ->
            object : MoversProvider<MoversSnapshot> {
                override suspend fun movers(): ProviderResult<MoversSnapshot> {
                    calls.incrementAndGet()
                    return ProviderResult.Success(snapshot(category))
                }
            }
        })

        repo.refreshMovers()

        assertEquals(1, calls.get())
        assertTrue(repo.market.value.movers.containsKey(moversKey(MoverRegion.US, MoverCategory.LOSERS)))
    }

    private fun blockingMovers(gate: CompletableDeferred<Unit>): MoversProvider<MoversSnapshot> =
        object : MoversProvider<MoversSnapshot> {
            override suspend fun movers(): ProviderResult<MoversSnapshot> {
                gate.await()
                return ProviderResult.Success(snapshot(category = MoverCategory.GAINERS))
            }
        }

    private fun blockingQuotes(
        entered: CompletableDeferred<Unit>,
        gate: CompletableDeferred<Unit>,
    ): MarketDataProvider = object : MarketDataProvider {
        override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> {
            entered.complete(Unit)
            gate.await()
            return ProviderResult.Success(Quote(symbol, name ?: symbol, price = 5.0))
        }

        override suspend fun history(symbol: String, range: ChartRange) = unavailable
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean) = unavailable
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
    }

    private fun snapshot(category: MoverCategory) = MoversSnapshot(
        region = MoverRegion.US,
        category = category,
        items = listOf(Mover("AAPL", "Apple", 5.0, 1.0, 1_000L, category)),
        fetchedAt = System.currentTimeMillis(),
        universeLabel = "United States",
    )

    private fun store() = FileStore(temp.root)

    private fun repository(
        store: FileStore = store(),
        provider: MarketDataProvider = OfflineProvider,
        moversFactory: ((MoverRegion, MoverCategory) -> MoversProvider<MoversSnapshot>)? = null,
    ) = Repository(store, provider, scope, SilentEffects, Dispatchers.Unconfined, moversFactory)

    private object OfflineProvider : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
        override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> = unavailable
        override suspend fun history(symbol: String, range: ChartRange) = unavailable
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean) = unavailable
    }

    private object QuoteProvider : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
        override suspend fun quote(symbol: String, name: String?, previous: Quote?) =
            ProviderResult.Success(Quote(symbol, name ?: symbol, price = 5.0))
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
