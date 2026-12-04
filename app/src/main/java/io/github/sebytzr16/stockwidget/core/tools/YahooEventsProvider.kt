package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.EventsProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import org.json.JSONException
import java.io.IOException

/**
 * Dividends and splits from Yahoo's v8 chart endpoint (`events=div|split`). The chart is
 * requested over ten years — the longest fixed range Yahoo accepts — so the ten-year cut count
 * and five-year growth are not truncated to two years; the response carries no personal data.
 * Failures map onto the shared [ProviderError] set.
 */
class YahooEventsProvider(
    private val client: YahooClient = YahooClient(),
    private val now: () -> Long = System::currentTimeMillis,
) : EventsProvider<EventsSnapshot> {

    override suspend fun events(symbol: String): ProviderResult<List<EventsSnapshot>> = try {
        val chart = client.chart(symbol, RANGE, INTERVAL, prePost = false, events = "div|split")
        when {
            chart.errorCode.equals("Not Found", ignoreCase = true) -> ProviderResult.Failure(ProviderError.NotFound)
            chart.error != null -> ProviderResult.Failure(ProviderError.Unavailable)
            else -> ProviderResult.Success(
                listOf(
                    EventsSnapshot(
                        symbol = chart.symbol.ifBlank { symbol },
                        currency = chart.currency,
                        dividends = chart.events.dividends,
                        splits = chart.events.splits,
                        fetchedAt = now(),
                    ),
                ),
            )
        }
    } catch (e: YahooClient.RateLimited) {
        ProviderResult.Failure(ProviderError.RateLimited(e.retryAfterMs))
    } catch (_: YahooClient.NotFound) {
        ProviderResult.Failure(ProviderError.NotFound)
    } catch (_: JSONException) {
        ProviderResult.Failure(ProviderError.Parse)
    } catch (_: IOException) {
        ProviderResult.Failure(ProviderError.Network)
    }

    private companion object {
        const val RANGE = "10y"
        const val INTERVAL = "1d"
    }
}
