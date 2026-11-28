package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Series
import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.YahooParser
import org.json.JSONException
import java.io.IOException

class YahooProvider(
    internal val client: YahooClient = YahooClient(),
    private val now: () -> Long = System::currentTimeMillis,
) : MarketDataProvider {

    override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> = request {
        val chart = client.chart(symbol, "1d", "5m", prePost = true)
        chart.failure()?.let { return@request it }
        val quote = YahooParser.toQuote(chart, symbol, name, now(), previous)
            ?: return@request ProviderResult.Failure(ProviderError.Unavailable)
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

    override suspend fun history(symbol: String, range: ChartRange) = request {
        val chart = client.chart(symbol, range.range, range.interval, prePost = false)
        chart.failure()?.let { return@request it }
        val series = YahooParser.toRangeSeries(chart)
            ?: return@request ProviderResult.Failure(ProviderError.Unavailable)
        ProviderResult.Success(series)
    }

    override suspend fun search(query: String) = request { ProviderResult.Success(client.search(query)) }

    override suspend fun news(symbol: String) = request { ProviderResult.Success(client.news(symbol)) }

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
