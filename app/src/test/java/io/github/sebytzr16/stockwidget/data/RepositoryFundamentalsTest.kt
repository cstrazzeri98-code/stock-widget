package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsRules
import io.github.sebytzr16.stockwidget.core.provider.FundamentalsProvider
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class RepositoryFundamentalsTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    @Test(timeout = 10_000)
    fun theDetailScreenFetchesOnceAndTheCacheAnswersAfterwards() = runBlocking {
        val calls = AtomicInteger()
        val repo = repository(
            fundamentals = provider { symbol ->
                calls.incrementAndGet()
                ProviderResult.Success(snapshot(symbol, System.currentTimeMillis()))
            },
        )

        assertNull("nothing is fetched until the detail screen asks", repo.cachedFundamentals("AAPL"))
        assertEquals(0, calls.get())

        assertTrue(repo.fundamentals("AAPL") is ProviderResult.Success)
        assertTrue(repo.fundamentals("AAPL") is ProviderResult.Success)

        assertEquals(1, calls.get())
        assertEquals("AAPL", repo.cachedFundamentals("AAPL")?.symbol)
    }

    @Test(timeout = 10_000)
    fun aDayOldSnapshotIsRefreshedOnceAndReplacesTheCache() = runBlocking {
        val old = snapshot("AAPL", System.currentTimeMillis() - FundamentalsRules.CACHE_TTL_MS - 1_000L)
        val store = store()
        store.saveMarket(MarketData(fundamentals = mapOf("AAPL" to old)))
        val calls = AtomicInteger()
        val fresh = snapshot("AAPL", System.currentTimeMillis())
        val repo = repository(store = store, fundamentals = provider {
            calls.incrementAndGet()
            ProviderResult.Success(fresh)
        })

        val result = repo.fundamentals("AAPL") as ProviderResult.Success

        assertEquals(fresh, result.value)
        assertEquals(1, calls.get())
        assertEquals(fresh, repo.cachedFundamentals("AAPL"))
    }

    @Test(timeout = 10_000)
    fun aFailedRefreshDoesNotRestoreAnExpiredSnapshot() = runBlocking {
        val old = snapshot("AAPL", System.currentTimeMillis() - FundamentalsRules.CACHE_TTL_MS - 1_000L)
        val store = store()
        store.saveMarket(MarketData(fundamentals = mapOf("AAPL" to old)))
        val repo = repository(store = store, fundamentals = provider {
            ProviderResult.Failure(ProviderError.Network)
        })

        assertEquals(ProviderResult.Failure(ProviderError.Network), repo.fundamentals("AAPL"))
        assertNull(repo.cachedFundamentals("AAPL"))
    }

    @Test(timeout = 10_000)
    fun persistedSnapshotsAreShownWithoutANetworkCall() = runBlocking {
        val stored = snapshot("AAPL", System.currentTimeMillis())
        val store = store()
        store.saveMarket(MarketData(fundamentals = mapOf("AAPL" to stored)))
        val repo = repository(store = store, fundamentals = provider {
            error("a fresh persisted snapshot must not be fetched again")
        })

        assertEquals(stored, repo.cachedFundamentals("AAPL"))
        assertEquals(stored, (repo.fundamentals("AAPL") as ProviderResult.Success).value)
    }

    @Test(timeout = 10_000)
    fun aQuoteRefreshKeepsTheFundamentalsCache() = runBlocking {
        val stored = snapshot("AAPL", System.currentTimeMillis())
        val store = store()
        store.saveUser(UserData())
        store.saveMarket(MarketData(fundamentals = mapOf("AAPL" to stored)))
        val repo = repository(store = store, provider = QuoteProvider, fundamentals = provider {
            ProviderResult.Failure(ProviderError.Unavailable)
        })

        repo.refresh(force = true)

        assertEquals(stored, repo.cachedFundamentals("AAPL"))
    }

    @Test(timeout = 10_000)
    fun cachedFundamentalsFillTheKnownEarningsAndDividendDates() = runBlocking {
        val earnings = LocalDate.now(ZoneOffset.UTC).plusDays(5)
        val exDate = earnings.plusDays(12)
        fun millis(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val store = store()
        store.saveUser(UserData())
        store.saveMarket(MarketData(quotes = mapOf("AAPL" to Quote("AAPL", price = 5.0))))
        val repo = repository(store = store, fundamentals = provider { symbol ->
            ProviderResult.Success(
                Fundamentals(
                    symbol = symbol,
                    fetchedAt = System.currentTimeMillis(),
                    currency = "USD",
                    type = "EQUITY",
                    financials = Fundamentals.Financials(nextEarningsDate = millis(earnings)),
                    dividends = Fundamentals.Dividends(exDate = millis(exDate)),
                ),
            )
        })

        assertEquals("no cached snapshot means no dates", null to null, repo.knownEventDates("AAPL"))

        assertTrue(repo.fundamentals("AAPL") is ProviderResult.Success)

        assertEquals(earnings to exDate, repo.knownEventDates("AAPL"))
        // The dates reach the quote too, which is what enables the reminder alerts in the sheet.
        val quote = repo.market.value.quotes.getValue("AAPL")
        assertEquals(millis(earnings), quote.earningsDate)
        assertEquals(millis(exDate), quote.dividendDate)
    }

    @Test(timeout = 10_000)
    fun withoutAFundamentalsProviderTheFeatureIsUnavailable() = runBlocking {
        val repo = repository(fundamentals = null)
        assertEquals(ProviderResult.Failure(ProviderError.Unavailable), repo.fundamentals("AAPL"))
    }

    @Test(timeout = 10_000)
    fun theBlockingFetchRunsOnTheIoDispatcherNotOnTheCallersThread() = runBlocking {
        // The provider blocks on HTTP; the detail screen collects the flow on the main thread,
        // so the fetch has to be moved onto the IO dispatcher or Android throws
        // NetworkOnMainThreadException before it ever returns.
        val executor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "fundamentals-io").apply { isDaemon = true }
        }
        try {
            val ranOn = AtomicReference<String>()
            val repo = repository(
                fundamentals = provider {
                    ranOn.set(Thread.currentThread().name)
                    ProviderResult.Success(snapshot("AAPL", System.currentTimeMillis()))
                },
                ioDispatcher = executor.asCoroutineDispatcher(),
            )

            assertTrue(repo.fundamentals("AAPL") is ProviderResult.Success)
            // kotlinx appends " @coroutine#N" in debug mode, so compare the thread name prefix.
            val threadName = ranOn.get()
            assertTrue("fetch ran on $threadName", threadName != null && threadName.startsWith("fundamentals-io"))
        } finally {
            // Let the queued cache write finish before the dispatcher goes away.
            executor.shutdown()
            executor.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test(timeout = 10_000)
    fun anExpiredSnapshotIsEvictedBeforeAnotherSymbolIsFetched() = runBlocking {
        val stale = snapshot("OLD", System.currentTimeMillis() - FundamentalsRules.CACHE_TTL_MS - 1_000L)
        val store = store()
        store.saveMarket(MarketData(fundamentals = mapOf("OLD" to stale)))
        val repo = repository(store = store, fundamentals = provider { symbol ->
            ProviderResult.Success(snapshot(symbol, System.currentTimeMillis()))
        })

        assertNull(repo.cachedFundamentals("OLD"))
        assertTrue(repo.fundamentals("AAPL") is ProviderResult.Success)

        assertNull("an expired entry would otherwise be persisted forever", repo.cachedFundamentals("OLD"))
        assertEquals("AAPL", repo.cachedFundamentals("AAPL")?.symbol)
    }

    @Test(timeout = 10_000)
    fun backgroundFetchSelectsOnlyEnabledReminderSymbolsAndHonorsTtl() = runBlocking {
        val calls = mutableListOf<String>()
        val store = store()
        store.saveMarket(MarketData(fundamentals = mapOf("CACHED" to snapshot("CACHED", System.currentTimeMillis()))))
        store.saveUser(UserData(alerts = listOf(
            PriceAlert(1, "EARN", AlertKind.EARNINGS, 0.0, periodDays = 2),
            PriceAlert(2, "EARN", AlertKind.DIVIDEND, 0.0, periodDays = 2),
            PriceAlert(3, "OFF", AlertKind.DIVIDEND, 0.0, enabled = false),
            PriceAlert(4, "PRICE", AlertKind.ABOVE, 10.0),
            PriceAlert(5, "CACHED", AlertKind.DIVIDEND, 0.0, periodDays = 2),
        )))
        val repo = repository(store = store, fundamentals = provider {
            calls += it
            ProviderResult.Success(snapshot(it, System.currentTimeMillis()))
        })
        repo.refreshReminderFundamentals()
        repo.refreshReminderFundamentals()
        assertEquals(listOf("EARN"), calls)
    }

    @Test(timeout = 10_000)
    fun backgroundRateLimitStopsTheFetchPassAndThrottlesTheNextOne() = runBlocking {
        val calls = mutableListOf<String>()
        val store = store()
        store.saveUser(UserData(alerts = listOf(
            PriceAlert(1, "FIRST", AlertKind.EARNINGS, 0.0, periodDays = 2),
            PriceAlert(2, "SECOND", AlertKind.DIVIDEND, 0.0, periodDays = 2),
        )))
        val repo = repository(store = store, fundamentals = provider {
            calls += it
            ProviderResult.Failure(ProviderError.RateLimited(60_000L))
        })
        repo.refreshReminderFundamentals()
        repo.refreshReminderFundamentals()
        assertEquals(listOf("FIRST"), calls)
    }

    @Test
    fun loadingLegacySettingsAssociatesTheOldFiringWithTheCachedEvent() {
        val store = store()
        val today = LocalDate.now(ZoneOffset.UTC)
        val event = today.plusDays(2)
        val midnight = event.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        store.saveMarket(MarketData(quotes = mapOf("AAPL" to Quote("AAPL", price = 5.0, earningsDate = midnight))))
        store.saveUser(UserData(alerts = listOf(
            PriceAlert(1, "AAPL", AlertKind.EARNINGS, 0.0, periodDays = 3, lastFiredAt = System.currentTimeMillis()),
        )))
        assertEquals(setOf(event.toEpochDay()), repository(store = store).user.value.alerts.single().remindedEventDays)
    }

    private fun snapshot(symbol: String, fetchedAt: Long) = Fundamentals(
        symbol = symbol,
        fetchedAt = fetchedAt,
        currency = "USD",
        type = "EQUITY",
        stats = Fundamentals.Stats(marketCap = 1.0, volume = 2L),
    )

    private fun provider(block: suspend (String) -> ProviderResult<Fundamentals>) =
        object : FundamentalsProvider<Fundamentals> {
            override suspend fun fundamentals(symbol: String) = block(symbol)
        }

    private fun store() = FileStore(temp.root)

    private fun repository(
        store: FileStore = store(),
        provider: MarketDataProvider = OfflineProvider,
        fundamentals: FundamentalsProvider<Fundamentals>? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    ) = Repository(
        store = store,
        provider = provider,
        scope = scope,
        platform = SilentEffects,
        ioDispatcher = ioDispatcher,
        moversFactory = null,
        fundamentalsProvider = fundamentals,
    )

    private object OfflineProvider : MarketDataProvider {
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)
        override suspend fun quote(symbol: String, name: String?, previous: Quote?) = unavailable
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
