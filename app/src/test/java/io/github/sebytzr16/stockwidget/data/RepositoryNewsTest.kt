package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.UserData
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class RepositoryNewsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun tearDown() = scope.cancel()

    private fun item(title: String, link: String, publisher: String = "Reuters", time: Long = 1_000L) =
        NewsItem(title = title, publisher = publisher, link = link, time = time)

    private class NewsProvider(private val newsFor: (String) -> List<NewsItem>?) : MarketDataProvider {
        val calls = ConcurrentHashMap<String, AtomicInteger>()
        val rssFlags: MutableList<Boolean> = Collections.synchronizedList(ArrayList())
        private val unavailable = ProviderResult.Failure(ProviderError.Unavailable)

        override suspend fun quote(symbol: String, name: String?, previous: Quote?) = unavailable
        override suspend fun history(symbol: String, range: ChartRange) = unavailable
        override suspend fun search(query: String) = unavailable
        override suspend fun news(symbol: String, includeRss: Boolean): ProviderResult<List<NewsItem>> {
            calls.computeIfAbsent(symbol) { AtomicInteger() }.incrementAndGet()
            rssFlags.add(includeRss)
            val items = newsFor(symbol) ?: return unavailable
            return ProviderResult.Success(items)
        }

        fun calls(symbol: String): Int = calls[symbol]?.get() ?: 0
    }

    private fun repository(
        provider: MarketDataProvider,
        cacheFile: File = File(temp.root, "news-feed.json"),
    ) = Repository(
        FileStore(temp.root),
        provider,
        scope,
        SilentEffects,
        Dispatchers.Unconfined,
        newsCacheFile = cacheFile,
    )

    @Test(timeout = 5_000)
    fun feedMergesSymbolsDeduplicatesAndCaches() = runBlocking {
        val provider = NewsProvider { symbol ->
            when (symbol) {
                "AAPL" -> listOf(item("Apple shares climb", "https://a.com/apple", "Reuters", 1_000L))
                "MSFT" -> listOf(
                    item("Microsoft shares climb", "https://b.com/msft", "AP", 2_000L),
                    item("Apple shares climb", "https://a.com/apple?utm_source=feed", "Yahoo Finance", 1_500L),
                )
                else -> null
            }
        }
        val repo = repository(provider)

        val feed = repo.feedNews(listOf("AAPL", "MSFT"))
        assertEquals(listOf("Microsoft shares climb", "Apple shares climb"), feed.items.map { it.title })
        assertEquals("Yahoo Finance", feed.items[1].publisher)
        assertEquals(listOf("Reuters"), feed.items[1].alsoReportedBy)
        assertEquals(listOf("MSFT", "AAPL"), feed.items[1].relatedSymbols)
        assertTrue(feed.failedSymbols.isEmpty())
        assertEquals(1, provider.calls("AAPL"))
        assertEquals(1, provider.calls("MSFT"))

        repo.feedNews(listOf("AAPL", "MSFT"))
        assertEquals(1, provider.calls("AAPL"))
    }

    @Test(timeout = 5_000)
    fun feedUsesSearchOnlyNewsAndNeverTheRssFeed() = runBlocking {
        val provider = NewsProvider { symbol -> listOf(item("$symbol news", "https://a.com/$symbol")) }
        repository(provider).feedNews(listOf("AAPL", "MSFT"))
        assertEquals(listOf(false, false), provider.rssFlags)
    }

    @Test(timeout = 5_000)
    fun forceBypassesTheFeedCache() = runBlocking {
        val provider = NewsProvider { symbol -> listOf(item("$symbol news", "https://a.com/$symbol")) }
        val repo = repository(provider)

        repo.feedNews(listOf("AAPL"))
        repo.feedNews(listOf("AAPL"), force = true)
        assertEquals(2, provider.calls("AAPL"))
    }

    @Test(timeout = 5_000)
    fun partialFailureKeepsTheStoriesAndNamesTheFailedSymbols() = runBlocking {
        val provider = NewsProvider { symbol ->
            if (symbol == "AAPL") listOf(item("Apple news", "https://a.com/apple")) else null
        }
        val feed = repository(provider).feedNews(listOf("AAPL", "BAD"))
        assertEquals(listOf("Apple news"), feed.items.map { it.title })
        assertEquals("AAPL", feed.items.single().relatedSymbols.single())
        assertEquals(listOf("BAD"), feed.failedSymbols)
        assertFalse(feed.totalFailure)
    }

    @Test(timeout = 5_000)
    fun everySymbolFailingIsReportedAsATotalFailure() = runBlocking {
        val provider = NewsProvider { null }
        val feed = repository(provider).feedNews(listOf("BAD", "NOPE"))
        assertTrue(feed.items.isEmpty())
        assertEquals(listOf("BAD", "NOPE"), feed.failedSymbols)
        assertTrue(feed.totalFailure)
    }

    @Test(timeout = 5_000)
    fun feedCacheOnDiskOpensOfflineInAFreshRepository() = runBlocking {
        val cacheFile = File(temp.root, "news-feed.json")
        val online = NewsProvider { listOf(item("Apple news", "https://a.com/apple")) }
        assertEquals(1, repository(online, cacheFile).feedNews(listOf("AAPL")).items.size)
        assertTrue(cacheFile.isFile)

        val offline = NewsProvider { null }
        val cached = repository(offline, cacheFile).feedNews(listOf("AAPL"))
        assertEquals(listOf("Apple news"), cached.items.map { it.title })
        assertEquals(0, offline.calls("AAPL"))
    }

    @Test(timeout = 5_000)
    fun unreadableFeedCacheIsRefetchedInsteadOfBreakingTheFeed() = runBlocking {
        val cacheFile = File(temp.root, "news-feed.json").apply { writeText("{not json") }
        val provider = NewsProvider { listOf(item("Apple news", "https://a.com/apple")) }
        val feed = repository(provider, cacheFile).feedNews(listOf("AAPL"))
        assertEquals(listOf("Apple news"), feed.items.map { it.title })
        assertTrue(cacheFile.readText(Charsets.UTF_8).contains("Apple news"))
    }

    private object SilentEffects : RepositoryEffects {
        override fun updateWidgets() = Unit
        override fun updateShortcuts(user: UserData) = Unit
        override fun scheduleRefresh(minutes: Int) = Unit
        override fun notifyAlert(hit: AlertHit) = Unit
    }
}
