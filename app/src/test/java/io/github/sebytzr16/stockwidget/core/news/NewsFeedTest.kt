package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsFeedTest {

    private fun item(title: String, symbols: List<String>, category: NewsCategory = NewsCategory.NEWS) =
        NewsItem(title = title, publisher = "Reuters", link = "https://r.com/$title", time = 1L, category = category, relatedSymbols = symbols)

    private val user = UserData(
        items = listOf(WatchItem("AAPL", "Apple"), WatchItem("msft", "Microsoft")),
        holdings = mapOf("MSFT" to Holding(1.0, 100.0), "BTC-USD" to Holding(0.5, 60_000.0)),
    )

    @Test
    fun feedFollowsWatchedAndHeldSymbolsWithoutDuplicates() {
        assertEquals(listOf("AAPL", "MSFT", "BTC-USD"), NewsFeed.symbols(user))
        assertEquals(listOf("AAPL", "MSFT"), NewsFeed.symbols(user, max = 2))
        assertEquals(listOf("AAPL", "MSFT", "BTC-USD"), NewsFeed.allSymbols(user))
    }

    @Test
    fun allSymbolsKeepsEverythingTheCapHides() {
        val many = UserData(
            items = (1..NewsFeed.MAX_SYMBOLS + 3).map { WatchItem("S$it", "Stock $it") },
        )
        assertEquals(NewsFeed.MAX_SYMBOLS, NewsFeed.symbols(many).size)
        assertEquals(NewsFeed.MAX_SYMBOLS + 3, NewsFeed.allSymbols(many).size)
    }

    @Test
    fun categoryFilterKeepsOnlyChosenKinds() {
        val items = listOf(
            item("Plain", listOf("AAPL")),
            item("Filing", listOf("AAPL"), NewsCategory.INSIDER),
            item("Release", listOf("MSFT"), NewsCategory.OFFICIAL),
        )
        val shown = NewsFeed.filter(items, categories = setOf(NewsCategory.INSIDER, NewsCategory.OFFICIAL))
        assertEquals(listOf("Filing", "Release"), shown.map { it.title })
        assertEquals(3, NewsFeed.filter(items).size)
    }

    @Test
    fun symbolFilterMatchesTagsCaseInsensitivelyAndHidesUntaggedStories() {
        val items = listOf(
            item("Apple", listOf("AAPL")),
            item("Microsoft", listOf("MSFT")),
            item("Market wrap", emptyList()),
        )
        val shown = NewsFeed.filter(items, symbols = setOf("aapl"))
        assertEquals(listOf("Apple"), shown.map { it.title })
        assertTrue(NewsFeed.filter(items, symbols = setOf("NONE")).isEmpty())
    }
}
