package io.github.sebytzr16.stockwidget.core.fundamentals

import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.FundamentalsProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.provider.YahooCrumb
import org.json.JSONException
import java.io.IOException

/**
 * Fundamentals from Yahoo's v10 quoteSummary, over the shared [YahooClient] so the rate-limit
 * cooldown covers the whole app. The request needs a cookie + crumb pair; one 401/403 refreshes
 * the pair and retries once, and any later failure leaves the feature unavailable.
 */
class YahooFundamentals internal constructor(
    private val client: YahooClient = YahooClient(),
    private val crumb: YahooCrumb = YahooCrumb(client),
    private val now: () -> Long = System::currentTimeMillis,
) : FundamentalsProvider<Fundamentals> {

    override suspend fun fundamentals(symbol: String): ProviderResult<Fundamentals> = try {
        val credentials = crumb.credentials()
            ?: return ProviderResult.Failure(ProviderError.Unavailable)
        var response = client.quoteSummary(symbol, QuoteSummaryParser.MODULES, credentials.cookie, credentials.crumb)
        if (response.code == 401 || response.code == 403) {
            val fresh = crumb.refresh() ?: return ProviderResult.Failure(ProviderError.Unavailable)
            response = client.quoteSummary(symbol, QuoteSummaryParser.MODULES, fresh.cookie, fresh.crumb)
        }
        when {
            response.code == 404 -> ProviderResult.Failure(ProviderError.NotFound)
            response.code == 429 || response.code == 503 -> ProviderResult.Failure(ProviderError.RateLimited())
            response.code == 401 || response.code == 403 -> ProviderResult.Failure(ProviderError.Unavailable)
            response.code !in 200..299 -> ProviderResult.Failure(ProviderError.Unavailable)
            else -> {
                val parsed = QuoteSummaryParser.parse(response.body, symbol, now())
                    ?: return ProviderResult.Failure(ProviderError.Parse)
                ProviderResult.Success(parsed)
            }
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
}
