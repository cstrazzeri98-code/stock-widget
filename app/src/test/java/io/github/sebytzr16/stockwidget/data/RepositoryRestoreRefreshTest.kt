package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** After a restore or import, the tracked symbols must be refetched so their charts fill in. */
class RepositoryRestoreRefreshTest {

    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After fun stopScope() = scope.cancel()

    @Test(timeout = 10_000)
    fun refreshAfterImportFetchesEveryTrackedSymbolAgain() {
        val store = FileStore(temp.root)
        store.saveUser(UserData(items = listOf(WatchItem("AAPL", "Apple"), WatchItem("MSFT", "Microsoft"))))
        val provider = CountingProvider()
        val repository = Repository(store, provider, scope, Silent, Dispatchers.Unconfined)

        repository.refreshAfterImport()

        // Both restored symbols are refetched even though a cached quote could have been reused.
        assertTrue("expected both symbols, got ${provider.quotes}", provider.quotes.containsAll(listOf("AAPL", "MSFT")))
    }

    private class CountingProvider : MarketDataProvider {
        val quotes = mutableListOf<String>()
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)

        override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> {
            quotes += symbol
            val now = System.currentTimeMillis()
            return ProviderResult.Success(
                Quote(symbol, name ?: symbol, price = 100.0, previousClose = 99.0, fetchedAt = now, marketTime = now),
            )
        }

        override suspend fun history(symbol: String, range: ChartRange): ProviderResult<RangeSeries> = unavailable
        override suspend fun search(query: String): ProviderResult<List<SearchResult>> = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean): ProviderResult<List<NewsItem>> = unavailable
    }

    private object Silent : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
