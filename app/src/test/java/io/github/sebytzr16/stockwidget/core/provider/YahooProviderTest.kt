package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.YahooClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class YahooProviderTest {
    private val clock = AtomicLong(Instant.parse("2015-10-21T07:28:00Z").toEpochMilli())
    private val waits = mutableListOf<Long>()
    private val ok = YahooClient.Response(200, """{"quotes":[]}""")

    private fun provider(
        sleep: suspend (Long) -> Unit = {
            waits += it
            clock.addAndGet(it)
        },
        transport: suspend (String) -> YahooClient.Response,
    ) = YahooProvider(
        YahooClient(YahooClient.USER_AGENT, clock::get, sleep, { it / 5 }, transport),
        clock::get,
    )

    @Test
    fun parsesRetryAfterSecondsAndHttpDate() {
        assertEquals(2_000L, YahooClient.parseRetryAfter("2", clock.get())!!)
        assertEquals(3_000L, YahooClient.parseRetryAfter("Wed, 21 Oct 2015 07:28:03 GMT", clock.get())!!)
        assertEquals(0L, YahooClient.parseRetryAfter("Wed, 21 Oct 2015 07:27:59 GMT", clock.get())!!)
        assertNull(YahooClient.parseRetryAfter("unknown", clock.get()))
        assertNull(YahooClient.parseRetryAfter("-1", clock.get()))
    }

    @Test(timeout = 5_000)
    fun conflictingRetryAfterWeekdayFallsBackToLocalBackoff() = runBlocking {
        val attempts = AtomicInteger()
        val provider = provider {
            if (attempts.incrementAndGet() == 1) {
                YahooClient.Response(429, retryAfter = "Tue, 21 Oct 2015 07:28:03 GMT")
            } else ok
        }
        assertTrue(provider.search("test") is ProviderResult.Success)
        assertEquals(listOf(600L), waits)
        assertEquals(2, attempts.get())
    }

    @Test(timeout = 5_000)
    fun retriesAtMostThreeTimesWithJitterAndKeepsTheSameHost() = runBlocking {
        val urls = mutableListOf<String>()
        val provider = provider { url ->
            urls += url
            YahooClient.Response(if (urls.size == 2) 503 else 429)
        }
        val failure = provider.search("test") as ProviderResult.Failure
        assertEquals(ProviderError.RateLimited(2_400L), failure.error)
        assertEquals(listOf(600L, 1_200L), waits)
        assertEquals(3, urls.size)
        assertTrue(urls.all { "query1.finance.yahoo.com" in it })
    }

    @Test(timeout = 5_000)
    fun hostFallbackAndRateLimitRetryShareTheSameAttemptBudget() = runBlocking {
        val urls = mutableListOf<String>()
        val provider = provider { url ->
            urls += url
            YahooClient.Response(if (urls.size == 1) 500 else 429)
        }
        assertTrue((provider.search("test") as ProviderResult.Failure).error is ProviderError.RateLimited)
        assertEquals(3, urls.size)
        assertTrue("query1.finance.yahoo.com" in urls[0])
        assertTrue("query2.finance.yahoo.com" in urls[1])
        assertEquals(urls[1], urls[2])
    }

    @Test(timeout = 5_000)
    fun longCooldownBlocksOtherRequestsUntilItExpires() = runBlocking {
        val calls = AtomicInteger()
        val provider = provider {
            if (calls.incrementAndGet() == 1) YahooClient.Response(429, retryAfter = "20") else ok
        }
        assertEquals(ProviderResult.Failure(ProviderError.RateLimited(20_000L)), provider.search("first"))
        clock.addAndGet(3_000L)
        assertEquals(ProviderResult.Failure(ProviderError.RateLimited(17_000L)), provider.news("second"))
        assertEquals(1, calls.get())
        assertTrue(waits.isEmpty())
        clock.addAndGet(17_000L)
        assertTrue(provider.search("third") is ProviderResult.Success)
        assertEquals(2, calls.get())
    }

    @Test(timeout = 5_000)
    fun shortCooldownPausesAllSixSymbolsAndThenLetsThemFetch() = runBlocking {
        val sleeping = Channel<Long>(Channel.UNLIMITED)
        val resume = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val provider = provider(sleep = {
            sleeping.send(it)
            resume.await()
        }) {
            if (calls.incrementAndGet() == 1) {
                YahooClient.Response(503, retryAfter = "2")
            } else {
                YahooClient.Response(200, """{"chart":{"result":[{"meta":{"regularMarketPrice":100,"instrumentType":"MUTUALFUND"}}]}}""")
            }
        }
        try {
            val first = async { provider.quote("first") }
            assertEquals(2_000L, sleeping.receive())
            val others = (1..5).map { n -> async { provider.quote("other$n") } }
            repeat(5) { assertEquals(2_000L, sleeping.receive()) }
            assertEquals(1, calls.get())
            clock.addAndGet(2_000L)
            resume.complete(Unit)
            assertTrue((others + first).awaitAll().all { it is ProviderResult.Success })
            assertEquals(7, calls.get())
        } finally {
            clock.addAndGet(2_000L)
            resume.complete(Unit)
        }
    }

    @Test(timeout = 5_000)
    fun concurrentIdenticalRequestsShareOneFetch() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val provider = provider {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            ok
        }

        val first = async(start = CoroutineStart.UNDISPATCHED) { provider.search("same") }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { provider.search("same") }
        release.complete(Unit)
        assertEquals(first.await(), second.await())
        assertEquals(1, calls.get())
        provider.search("same")
        assertEquals(2, calls.get())
    }

    @Test
    fun credentialEndpointsMustUseAnExpectedHttpsYahooHost() {
        assertTrue(YahooClient.isCredentialUrl("https://fc.yahoo.com"))
        assertTrue(YahooClient.isCredentialUrl("https://query2.finance.yahoo.com/v1/test/getcrumb"))
        assertFalse(YahooClient.isCredentialUrl("http://fc.yahoo.com"))
        assertFalse(YahooClient.isCredentialUrl("https://fc.yahoo.com.invalid"))
        assertFalse(YahooClient.isCredentialUrl("https://fc.yahoo.com@query2.finance.yahoo.com"))
        assertFalse(YahooClient.isCredentialUrl("https://query1.finance.yahoo.com:8443"))
    }

    @Test(timeout = 5_000)
    fun overlappingChartCallersShareTheParsedResponse() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val client = provider {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            YahooClient.Response(200, """{"chart":{"result":[{"meta":{"regularMarketPrice":100}}]}}""")
        }.client
        val first = async(start = CoroutineStart.UNDISPATCHED) { client.chart("AAPL", "1d", "5m", true) }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { client.chart("AAPL", "1d", "5m", true) }
        release.complete(Unit)

        assertSame(first.await(), second.await())
        assertEquals(1, calls.get())
    }
}
