package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import java.time.LocalDate

sealed interface ProviderResult<out T> {
    data class Success<T>(val value: T) : ProviderResult<T>
    data class Failure(val error: ProviderError) : ProviderResult<Nothing>
}

sealed interface ProviderError {
    data class RateLimited(val retryAfterMs: Long? = null) : ProviderError
    data object Network : ProviderError
    data object NotFound : ProviderError
    data object Parse : ProviderError
    data object Unavailable : ProviderError
}

interface QuoteProvider {
    suspend fun quote(symbol: String, name: String? = null, previous: Quote? = null): ProviderResult<Quote>
}

interface HistoryProvider {
    suspend fun history(symbol: String, range: ChartRange): ProviderResult<RangeSeries>
}

interface SearchProvider {
    suspend fun search(query: String): ProviderResult<List<SearchResult>>
}

interface NewsProvider {
    /**
     * Stories for one symbol. [includeRss] false fetches only the search-based source, which is
     * cheaper: the personal feed merges many symbols and must stay well inside rate limits.
     */
    suspend fun news(symbol: String, includeRss: Boolean = true): ProviderResult<List<NewsItem>>
}

interface MarketDataProvider : QuoteProvider, HistoryProvider, SearchProvider, NewsProvider

interface FundamentalsProvider<out T> {
    suspend fun fundamentals(symbol: String): ProviderResult<T>
}

interface MoversProvider<out T> {
    suspend fun movers(): ProviderResult<T>
}

interface EventsProvider<out T> {
    suspend fun events(symbol: String): ProviderResult<List<T>>
}

interface CalendarProvider<out T> {
    suspend fun calendar(from: LocalDate, through: LocalDate): ProviderResult<List<T>>
}
