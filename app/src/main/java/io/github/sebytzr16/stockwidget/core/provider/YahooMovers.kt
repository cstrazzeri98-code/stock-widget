package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.MoversParser
import io.github.sebytzr16.stockwidget.core.MoversSnapshot
import io.github.sebytzr16.stockwidget.core.YahooClient
import org.json.JSONException
import java.io.IOException

/**
 * Movers from Yahoo's keyless endpoints, over the shared [YahooClient] so rate limits and the
 * client's cooldown apply to app refreshes as a whole. One instance fetches one region and
 * category; the repository keeps a snapshot per pair. The client is required because a private
 * one would have a private cooldown: a screener 429 must back off chart requests too.
 */
class YahooMovers(
    private val client: YahooClient,
    private val region: MoverRegion = MoverRegion.US,
    private val category: MoverCategory = MoverCategory.GAINERS,
    private val now: () -> Long = System::currentTimeMillis,
) : MoversProvider<MoversSnapshot> {

    override suspend fun movers(): ProviderResult<MoversSnapshot> = try {
        val snapshot = when (val id = category.screenerId) {
            null -> MoversParser.parseTrending(client.trending(region.code), region, now())
            else -> MoversParser.parseScreener(client.screener(id, region.code), region, category, now())
        }
        if (snapshot.items.isEmpty()) ProviderResult.Failure(ProviderError.Unavailable)
        else ProviderResult.Success(snapshot)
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
