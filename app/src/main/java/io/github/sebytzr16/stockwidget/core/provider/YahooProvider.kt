package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.recurring.RecurringHistoryProvider

import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Series
import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.YahooParser
import io.github.sebytzr16.stockwidget.core.chart.CandleInterval
import io.github.sebytzr16.stockwidget.core.chart.ChartMath
import io.github.sebytzr16.stockwidget.core.news.NewsDedupe
import io.github.sebytzr16.stockwidget.core.news.taggedWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.DateTimeException
import java.time.ZoneId
import java.time.ZoneOffset

class YahooProvider(
    internal val client: YahooClient = YahooClient(),
    private val now: () -> Long = System::currentTimeMillis,
) : MarketDataProvider, RecurringHistoryProvider {

    override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> = request {
        val chart = client.chart(symbol, "1d", "5m", prePost = true)
        chart.failure()?.let { return@request it }
        val quote = withContext(Dispatchers.Default) {
            YahooParser.toQuote(chart, symbol, name, now(), previous)
                ?.copy(dayChart = YahooParser.toRangeSeries(chart, intraday = true))
        } ?: return@request ProviderResult.Failure(ProviderError.Unavailable)
        // The previous session supplies chart points before the open on a fresh install.
        if (quote.intraday.size >= 2 || quote.type == "MUTUALFUND" || quote.isCurrency || symbol.endsWith("=X")) {
            return@request ProviderResult.Success(quote)
        }
        when (val session = request {
            val last = client.chart(symbol, "5d", "5m", prePost = false)
            ProviderResult.Success(YahooParser.lastSession(last))
        }) {
            is ProviderResult.Success -> ProviderResult.Success(
                if (session.value.size >= 2) quote.copy(intraday = Series.downsample(session.value, 120)) else quote
            )
            // Keep the primary quote and let the shared cooldown handle later requests.
            is ProviderResult.Failure -> ProviderResult.Success(quote)
        }
    }

    override suspend fun recurringIntraday(symbol: String, range: ChartRange) = request {
        val chart = client.chart(symbol, range.range, range.interval, prePost = false)
        chart.failure()?.let { return@request it }
        ProviderResult.Success(chart.bars.map { PricePoint(it.time, it.close) })
    }

    override suspend fun recurringDaily(symbol: String, from: Long, until: Long) = request {
        val chart = client.dailyHistory(symbol, from, until)
        chart.failure()?.let { return@request it }
        ProviderResult.Success(chart.bars.map { PricePoint(it.time, it.close) })
    }

    suspend fun dailySeries(symbol: String) = request {
        val (sampledAt, chart) = client.portfolioDailyHistory(symbol)
        chart.failure()?.let { return@request it }
        val series = YahooParser.toRangeSeries(chart, maxPoints = Int.MAX_VALUE, minBars = 1)
            ?: return@request ProviderResult.Failure(ProviderError.Unavailable)
        val last = series.points.last().time
        val provisional = chart.regular?.let { last in it && sampledAt < it.end }
            ?: (Math.floorDiv(last, 86_400_000L) == Math.floorDiv(sampledAt, 86_400_000L))
        ProviderResult.Success(series.copy(
            splits = chart.events.splits,
            provisionalLastBarAt = sampledAt.takeIf { provisional },
        ))
    }

    override suspend fun history(symbol: String, range: ChartRange) = request {
        // Only a one-day chart carries pre- and post-market bars worth drawing.
        val intraday = range == ChartRange.D1
        val chart = client.chart(symbol, range.range, range.interval, prePost = intraday)
        chart.failure()?.let { return@request it }
        val series = withContext(Dispatchers.Default) { YahooParser.toRangeSeries(chart, intraday = intraday) }
            ?: return@request ProviderResult.Failure(ProviderError.Unavailable)
        ProviderResult.Success(series)
    }

    suspend fun candles(symbol: String, size: CandleInterval, range: String) = request {
        val chart = client.chart(symbol, range, size.interval, prePost = false)
        chart.failure()?.let { return@request it }
        val series = withContext(Dispatchers.Default) {
            val parsed = YahooParser.toRangeSeries(chart, minBars = 1) ?: return@withContext null
            if (size.group == 1) return@withContext parsed
            val offset = ZoneOffset.ofTotalSeconds(chart.gmtOffsetSec.coerceIn(-64_800, 64_800))
            val zone = try {
                chart.exchangeZone?.let { ZoneId.of(it) } ?: offset
            } catch (_: DateTimeException) {
                offset
            }
            val bars = ChartMath.groupHourlyBars(parsed.bars, size.group, zone)
            parsed.copy(bars = bars, points = bars.map { PricePoint(it.time, it.close) })
        } ?: return@request ProviderResult.Failure(ProviderError.Unavailable)
        ProviderResult.Success(series)
    }

    override suspend fun search(query: String) = request { ProviderResult.Success(client.search(query)) }

    /**
     * Search news first (it carries thumbnails and ticker tags), then Yahoo's RSS headlines.
     * Duplicate stories are merged, and every item is tagged with the symbol being viewed.
     * The personal feed passes [includeRss] false: one request per symbol instead of two.
     */
    override suspend fun news(symbol: String, includeRss: Boolean) = request {
        val items = ArrayList<NewsItem>()
        var failure: Exception? = null
        try {
            items += client.news(symbol)
        } catch (e: CancellationException) {
            throw e
        } catch (e: YahooClient.RateLimited) {
            throw e
        } catch (e: YahooClient.NotFound) {
            throw e
        } catch (e: Exception) {
            failure = e
        }
        if (includeRss) {
            try {
                items += client.newsRss(symbol)
            } catch (e: CancellationException) {
                throw e
            } catch (e: YahooClient.RateLimited) {
                // The search results are already in hand; the shared cooldown handles later calls.
                if (items.isEmpty()) throw e
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        if (items.isEmpty()) failure?.let { throw it }
        withContext(Dispatchers.Default) {
            ProviderResult.Success(NewsDedupe.merge(items).map { it.taggedWith(symbol) })
        }
    }

    private fun YahooParser.Chart.failure(): ProviderResult.Failure? = when {
        errorCode.equals("Not Found", ignoreCase = true) -> ProviderResult.Failure(ProviderError.NotFound)
        error != null -> ProviderResult.Failure(ProviderError.Unavailable)
        else -> null
    }

    private suspend fun <T> request(block: suspend () -> ProviderResult<T>): ProviderResult<T> = try {
        block()
    } catch (e: YahooClient.RateLimited) {
        ProviderResult.Failure(ProviderError.RateLimited(e.retryAfterMs))
    } catch (_: YahooClient.NotFound) {
        ProviderResult.Failure(ProviderError.NotFound)
    } catch (_: JSONException) {
        ProviderResult.Failure(ProviderError.Parse)
    } catch (_: IOException) {
        ProviderResult.Failure(ProviderError.Network)
    }
}
