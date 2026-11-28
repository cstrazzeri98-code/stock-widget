package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.YahooClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Yahoo's cookie + crumb pair, required by the cookie-gated endpoints (v10 quoteSummary).
 * A plain GET to [COOKIE_URL] collects the cookies (its 404 is the normal answer) and the
 * crumb comes from [CRUMB_URL] with those cookies. Both requests share [YahooClient]'s
 * cooldown and backoff. The pair is cached in memory and re-fetched once when Yahoo rejects
 * it with 401/403; any failure returns null and the feature renders as unavailable.
 */
class YahooCrumb internal constructor(
    private val client: YahooClient,
    private val now: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = TTL_MS,
) {
    data class Credentials(val cookie: String, val crumb: String, val fetchedAt: Long)

    private val mutex = Mutex()
    private var cached: Credentials? = null

    /** The cached pair, fetching one when missing or older than [ttlMs]; null when Yahoo refuses. */
    suspend fun credentials(): Credentials? = mutex.withLock {
        cached?.takeIf { now() - it.fetchedAt < ttlMs } ?: fetch()
    }

    /** Drops the cache and fetches a fresh pair after a 401/403, at most once per rejected request. */
    suspend fun refresh(): Credentials? = mutex.withLock {
        cached = null
        fetch()
    }

    private suspend fun fetch(): Credentials? {
        val cookie = cookie() ?: return null
        val crumb = try {
            val response = client.cookieGet(CRUMB_URL, cookie)
            if (response.code in 200..299) response.body.trim().takeIf { it.isNotEmpty() && it.length <= 64 } else null
        } catch (e: YahooClient.RateLimited) {
            throw e
        } catch (_: IOException) {
            // A refused or garbled crumb leaves fundamentals unavailable; nothing else is affected.
            null
        } ?: return null
        return Credentials(cookie, crumb, now()).also { cached = it }
    }

    private suspend fun cookie(): String? = try {
        val response = client.cookieGet(COOKIE_URL)
        // Each Set-Cookie header starts with "name=value"; the attributes are not ours to keep.
        response.setCookies
            .map { it.substringBefore(';').trim() }
            .filter { it.contains('=') }
            .joinToString("; ")
            .takeIf { it.isNotBlank() }
    } catch (e: YahooClient.RateLimited) {
        throw e
    } catch (_: IOException) {
        null
    }

    companion object {
        internal const val COOKIE_URL = "https://fc.yahoo.com"
        internal const val CRUMB_URL = "https://query2.finance.yahoo.com/v1/test/getcrumb"

        /** Yahoo's pair is good for hours; refreshing hourly keeps it valid without extra traffic. */
        internal const val TTL_MS = 60 * 60_000L
    }
}
