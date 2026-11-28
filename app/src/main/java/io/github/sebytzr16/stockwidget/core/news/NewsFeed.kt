package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsCategory
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.UserData
import java.util.Locale

/** The personal feed: which symbols it follows, and which of their stories the reader chose. */
object NewsFeed {

    /** A feed merges one request per symbol, so it stays short of Yahoo's rate limits. */
    const val MAX_SYMBOLS = 12

    /** Every stock the user watches or holds, in list order, without duplicates. */
    fun allSymbols(user: UserData): List<String> =
        (user.items.map { it.symbol } + user.holdings.keys)
            .map { it.uppercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .distinct()

    /** The first [max] stocks the user watches or holds; see [MAX_SYMBOLS] for the cap. */
    fun symbols(user: UserData, max: Int = MAX_SYMBOLS): List<String> =
        allSymbols(user).take(max)

    /**
     * Items matching the chosen categories and symbols. Empty filters mean "everything";
     * an item with no ticker tags cannot match a symbol filter and is hidden there.
     */
    fun filter(
        items: List<NewsItem>,
        categories: Set<NewsCategory> = emptySet(),
        symbols: Set<String> = emptySet(),
    ): List<NewsItem> {
        val wanted = symbols.map { it.uppercase(Locale.ROOT) }.toSet()
        return items.filter { item ->
            (categories.isEmpty() || item.category in categories) &&
                (wanted.isEmpty() || item.relatedSymbols.any { it.uppercase(Locale.ROOT) in wanted })
        }
    }
}
