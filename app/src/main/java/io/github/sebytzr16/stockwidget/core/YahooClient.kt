package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.news.NewsRss
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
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

    internal data class Response(
        val code: Int,
        val body: String = "",
        val retryAfter: String? = null,
        /** Raw Set-Cookie headers, as sent by the cookie endpoint. */
        val setCookies: List<String> = emptyList(),
        val location: String? = null,
    )

    internal class RateLimited(val retryAfterMs: Long) : IOException("Yahoo Finance is temporarily rate limiting requests")
    internal class NotFound : IOException("Yahoo Finance could not find this data")

    // An individual caller can cancel its wait without interrupting other waiters.
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val inFlight = HashMap<String, Deferred<String>>()
    private val chartsInFlight = HashMap<String, Deferred<YahooParser.Chart>>()
    private val portfolioChartsInFlight = HashMap<String, Deferred<Pair<Long, YahooParser.Chart>>>()
    private val portfolioHistoryRequests = Semaphore(6)
    private var cooldownUntil = 0L

    /**
     * Transport for requests that carry a Cookie header; it also sees the header, so tests can
     * check the cookie/crumb flow. Null means the real HTTP path.
     */
    internal var cookieTransport: (suspend (String, String?) -> Response)? = null

    suspend fun chart(
        symbol: String,
        range: String,
        interval: String,
        prePost: Boolean,
        /** Yahoo's `events` filter, e.g. "div|split"; null leaves it out. */
        events: String? = null,
    ): YahooParser.Chart {
        val path = "v8/finance/chart/${enc(symbol)}?range=$range&interval=$interval&includePrePost=$prePost" +
            (events?.let { "&events=${enc(it)}" } ?: "")
        return sharedCall(chartsInFlight, path) { YahooParser.parseChart(perform(path).body) }
    }

    internal suspend fun dailyHistory(symbol: String, from: Long, until: Long): YahooParser.Chart {
        val body = get("v8/finance/chart/${enc(symbol)}?period1=${from / 1000}&period2=${until / 1000}&interval=1d&includePrePost=false")
        return withContext(Dispatchers.Default) { YahooParser.parseChart(body) }
    }

    internal suspend fun portfolioDailyHistory(symbol: String): Pair<Long, YahooParser.Chart> {
        // Every symbol uses the same full window. Ledger dates only filter the response locally.
        val path = "v8/finance/chart/${enc(symbol)}?range=max&interval=1d&includePrePost=false&events=split"
        return sharedCall(portfolioChartsInFlight, path) {
            portfolioHistoryRequests.withPermit {
                val sampledAt = now()
                sampledAt to YahooParser.parseChart(perform(path).body)
            }
        }
    }

    suspend fun search(query: String): List<SearchResult> {
        val body = get("v1/finance/search?q=${enc(query)}&quotesCount=12&newsCount=0&listsCount=0")
        return withContext(Dispatchers.Default) { YahooParser.parseSearch(body) }
    }

    suspend fun news(symbol: String): List<NewsItem> {
        val body = get("v1/finance/search?q=${enc(symbol)}&quotesCount=0&newsCount=8&listsCount=0")
        return withContext(Dispatchers.Default) { YahooParser.parseNews(body) }
    }

    /** Yahoo's keyless RSS headline feed for one symbol; a broader second news source. */
    suspend fun newsRss(symbol: String): List<NewsItem> {
        val body = get("rss/2.0/headline?s=${enc(symbol)}&region=US&lang=en-US", RSS_HOSTS)
        return withContext(Dispatchers.Default) { NewsRss.parse(body) }
    }

    /** A predefined screener (gainers, losers, most active); keyless, no crumb. */
    suspend fun screener(id: String, region: String, count: Int = 25): String =
        get("v1/finance/screener/predefined/saved?scrIds=${enc(id)}&count=$count&region=${enc(region)}")

    /** Yahoo's provider-defined trending symbols for a region; keyless, no crumb. */
    suspend fun trending(region: String): String = get("v1/finance/trending/${enc(region)}")

    private suspend fun get(path: String, hosts: List<String> = HOSTS): String {
        return sharedCall(inFlight, hosts.first() + path) {
            // Feed hosts are addressed absolutely.
            perform(if (hosts == HOSTS) path else hosts.first() + path).body
        }
    }

    private suspend fun <T> sharedCall(
        pending: MutableMap<String, Deferred<T>>,
        key: String,
        fetch: suspend () -> T,
    ): T {
        val call = synchronized(lock) {
            pending[key] ?: calls.async(start = CoroutineStart.LAZY) { fetch() }.also { request ->
                pending[key] = request
                request.invokeOnCompletion {
                    synchronized(lock) { pending.remove(key, request) }
                }
            }
        }
        return call.await()
    }

    /**
     * A GET to an absolute URL with an optional Cookie header, for the cookie/crumb flow.
     * It shares the cooldown and backoff budget, and returns any HTTP status to the caller:
     * the cookie endpoint answers 404 on success, and 401/403 mean "fetch a fresh crumb".
     */
    internal suspend fun cookieGet(url: String, cookie: String? = null): Response {
        if (!isCredentialUrl(url)) throw IOException("Invalid Yahoo credential endpoint")
        return perform(url, cookie, returnStatus = true)
    }

    /** The gated v10 quoteSummary payload; the caller supplies a cached cookie and crumb. */
    internal suspend fun quoteSummary(symbol: String, modules: String, cookie: String, crumb: String): Response =
        perform("v10/finance/quoteSummary/${enc(symbol)}?modules=$modules&crumb=${enc(crumb)}", cookie, returnStatus = true)

    private suspend fun perform(path: String, cookie: String? = null, returnStatus: Boolean = false): Response {
        // Cookie endpoints live on other hosts; only the quote paths rotate between query1/query2.
        val absolute = path.startsWith("https://", ignoreCase = true)
        var host = 0
        var retryingLimit = false
        for (attempt in 0 until MAX_ATTEMPTS) {
            var remaining = cooldownRemaining()
            while (remaining > 0L) {
                if (remaining > MAX_INLINE_WAIT_MS) throw RateLimited(remaining)
                sleep(remaining)
                remaining = cooldownRemaining()
            }

            val url = if (absolute) path else HOSTS[host] + path
            val response = try {
                if (returnStatus) sendCredentialed(url, cookie) else send(url, cookie, credentialed = false)
            } catch (e: IOException) {
                if (retryingLimit || returnStatus || absolute || host == HOSTS.lastIndex || attempt == MAX_ATTEMPTS - 1) throw e
                host++
                continue
            }
            when (response.code) {
                in 200..299 -> return response
                404 -> if (returnStatus) return response else throw NotFound()
                429, 503 -> {
                    retryingLimit = true
                    val base = 500L shl attempt
                    val time = now()
                    val wait = maxOf(base + jitter(base), parseRetryAfter(response.retryAfter, time) ?: 0L)
                    synchronized(lock) {
                        cooldownUntil = maxOf(cooldownUntil, time + wait.coerceAtMost(Long.MAX_VALUE - time))
                    }
                    if (attempt == MAX_ATTEMPTS - 1) {
                        if (returnStatus) return response
                        throw RateLimited(cooldownRemaining())
                    }
                }
                else -> {
                    if (returnStatus) return response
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

    private suspend fun sendCredentialed(initial: String, cookie: String?): Response {
        var url = initial
        val cookies = mutableListOf<String>()
        repeat(MAX_CREDENTIAL_REDIRECTS + 1) { hop ->
            if (!isCredentialUrl(url)) throw IOException("Invalid Yahoo credential endpoint")
            val response = send(url, cookie, credentialed = true)
            if (response.code !in REDIRECT_CODES) {
                return if (cookies.isEmpty()) response else response.copy(setCookies = cookies + response.setCookies)
            }
            if (hop == MAX_CREDENTIAL_REDIRECTS) throw IOException("Too many Yahoo credential redirects")
            val location = response.location ?: throw IOException("Missing Yahoo credential redirect")
            url = try {
                URI(url).resolve(location).toString()
            } catch (_: IllegalArgumentException) {
                throw IOException("Invalid Yahoo credential redirect")
            }
            cookies += response.setCookies
        }
        error("Redirect attempts exhausted")
    }

    private suspend fun send(url: String, cookie: String?, credentialed: Boolean): Response {
        if (cookie != null) cookieTransport?.let { return it(url, cookie) }
        return transport?.invoke(url) ?: cookieTransport?.invoke(url, cookie) ?: withContext(Dispatchers.IO) { fetch(url, cookie, credentialed) }
    }

    private fun fetch(url: String, cookie: String?, credentialed: Boolean): Response {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        if (credentialed) {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
        }
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", ACCEPT)
        if (cookie != null) conn.setRequestProperty("Cookie", cookie)
        try {
            val code = conn.responseCode
            val body = if (code in 200..299) conn.inputStream.use {
                it.readBytes().toString(Charsets.UTF_8)
            } else ""
            // The cookie endpoint answers with Set-Cookie on a 404; keep the raw values.
            val cookies = conn.headerFields.entries
                .filter { it.key?.equals("Set-Cookie", ignoreCase = true) == true }
                .flatMap { it.value.orEmpty() }
            return Response(code, body, conn.getHeaderField("Retry-After"), cookies, conn.getHeaderField("Location"))
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val HOSTS = listOf("https://query1.finance.yahoo.com/", "https://query2.finance.yahoo.com/")
        private val CREDENTIAL_HOSTS = setOf("fc.yahoo.com", "query1.finance.yahoo.com", "query2.finance.yahoo.com")

        internal fun isCredentialUrl(url: String): Boolean =
            runCatching { URI(url) }.getOrNull()?.let {
                it.scheme.equals("https", ignoreCase = true) && it.host?.lowercase() in CREDENTIAL_HOSTS &&
                    it.rawUserInfo == null && (it.port == -1 || it.port == 443)
            } == true

        private val RSS_HOSTS = listOf("https://feeds.finance.yahoo.com/")
        private const val MAX_ATTEMPTS = 3
        private const val MAX_CREDENTIAL_REDIRECTS = 2
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        // Long cooldowns outlive the call so a refresh or WorkManager job can finish promptly.
        private const val MAX_INLINE_WAIT_MS = 5_000L
        // The crumb endpoint answers plain text and refuses an Accept header that excludes it
        // (406), so JSON is preferred rather than the only acceptable type.
        private const val ACCEPT = "application/json, */*"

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
