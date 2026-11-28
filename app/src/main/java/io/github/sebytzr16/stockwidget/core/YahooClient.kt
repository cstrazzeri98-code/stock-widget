package io.github.sebytzr16.stockwidget.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/** Keyless Yahoo Finance endpoints over HttpURLConnection. */
class YahooClient internal constructor(
    private val userAgent: String,
    private val now: () -> Long,
    private val sleep: suspend (Long) -> Unit,
    private val jitter: (Long) -> Long,
    private val transport: (suspend (String) -> Response)?,
) {
    constructor(userAgent: String = USER_AGENT) : this(
        userAgent, System::currentTimeMillis, { delay(it) }, { Random.nextLong(it / 2 + 1) }, null,
    )

    internal data class Response(val code: Int, val body: String = "", val retryAfter: String? = null)

    internal class RateLimited(val retryAfterMs: Long) : IOException("Yahoo Finance is temporarily rate limiting requests")
    internal class NotFound : IOException("Yahoo Finance could not find this data")

    // An individual caller can cancel its wait without interrupting other waiters.
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val inFlight = HashMap<String, Deferred<String>>()
    private var cooldownUntil = 0L

    suspend fun chart(symbol: String, range: String, interval: String, prePost: Boolean): YahooParser.Chart =
        YahooParser.parseChart(
            get("v8/finance/chart/${enc(symbol)}?range=$range&interval=$interval&includePrePost=$prePost")
        )

    suspend fun search(query: String): List<SearchResult> =
        YahooParser.parseSearch(get("v1/finance/search?q=${enc(query)}&quotesCount=12&newsCount=0&listsCount=0"))

    suspend fun news(symbol: String): List<NewsItem> =
        YahooParser.parseNews(get("v1/finance/search?q=${enc(symbol)}&quotesCount=0&newsCount=8&listsCount=0"))

    /** A predefined screener (gainers, losers, most active); keyless, no crumb. */
    suspend fun screener(id: String, region: String, count: Int = 25): String =
        get("v1/finance/screener/predefined/saved?scrIds=${enc(id)}&count=$count&region=${enc(region)}")

    /** Yahoo's provider-defined trending symbols for a region; keyless, no crumb. */
    suspend fun trending(region: String): String = get("v1/finance/trending/${enc(region)}")

    private suspend fun get(path: String): String {
        val key = HOSTS.first() + path
        val call = synchronized(lock) {
            inFlight[key] ?: calls.async(start = CoroutineStart.LAZY) { request(path) }.also { pending ->
                inFlight[key] = pending
                pending.invokeOnCompletion {
                    synchronized(lock) { inFlight.remove(key, pending) }
                }
            }
        }
        return call.await()
    }

    private suspend fun request(path: String): String {
        var host = 0
        var retryingLimit = false
        for (attempt in 0 until MAX_ATTEMPTS) {
            var remaining = cooldownRemaining()
            while (remaining > 0L) {
                if (remaining > MAX_INLINE_WAIT_MS) throw RateLimited(remaining)
                sleep(remaining)
                remaining = cooldownRemaining()
            }

            val response = try {
                val url = HOSTS[host] + path
                transport?.invoke(url) ?: fetch(url)
            } catch (e: IOException) {
                if (retryingLimit || host == HOSTS.lastIndex || attempt == MAX_ATTEMPTS - 1) throw e
                host++
                continue
            }
            when (response.code) {
                in 200..299 -> return response.body
                404 -> throw NotFound()
                429, 503 -> {
                    retryingLimit = true
                    val base = 500L shl attempt
                    val time = now()
                    val wait = maxOf(base + jitter(base), parseRetryAfter(response.retryAfter, time) ?: 0L)
                    synchronized(lock) {
                        cooldownUntil = maxOf(cooldownUntil, time + wait.coerceAtMost(Long.MAX_VALUE - time))
                    }
                    if (attempt == MAX_ATTEMPTS - 1) throw RateLimited(cooldownRemaining())
                }
                else -> {
                    if (retryingLimit || host == HOSTS.lastIndex || attempt == MAX_ATTEMPTS - 1) {
                        throw IOException("HTTP ${response.code}")
                    }
                    host++
                }
            }
        }
        error("Request attempts exhausted")
    }

    private fun cooldownRemaining(): Long = synchronized(lock) { (cooldownUntil - now()).coerceAtLeast(0L) }

    private fun fetch(url: String): Response {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            val body = if (code in 200..299) conn.inputStream.use {
                it.readBytes().toString(Charsets.UTF_8)
            } else ""
            return Response(code, body, conn.getHeaderField("Retry-After"))
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val HOSTS = listOf("https://query1.finance.yahoo.com/", "https://query2.finance.yahoo.com/")
        private const val MAX_ATTEMPTS = 3
        // Long cooldowns outlive the call so a refresh or WorkManager job can finish promptly.
        private const val MAX_INLINE_WAIT_MS = 5_000L

        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"

        internal fun parseRetryAfter(header: String?, now: Long): Long? {
            val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            value.toLongOrNull()?.let { seconds ->
                return seconds.takeIf { it >= 0L }?.coerceAtMost(Long.MAX_VALUE / 1000L)?.times(1000L)
            }
            return try {
                val until = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                (until - now).coerceAtLeast(0L)
            } catch (_: DateTimeException) {
                null
            }
        }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}
