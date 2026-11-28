package io.github.sebytzr16.stockwidget.core.fundamentals

import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.provider.YahooCrumb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class YahooFundamentalsTest {

    private val clock = AtomicLong(1_800_000_000_000L)
    private val requests = mutableListOf<Pair<String, String?>>()

    private fun fixture(): String =
        requireNotNull(javaClass.getResourceAsStream("/fundamentals/aapl.json")).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun clientFor(handler: (String, String?) -> YahooClient.Response) =
        YahooClient(YahooClient.USER_AGENT, clock::get, { clock.addAndGet(it) }, { it / 5 }, transport = null).apply {
            cookieTransport = { url, cookie ->
                requests += url to cookie
                handler(url, cookie)
            }
        }

    private fun provider(client: YahooClient) = YahooFundamentals(client, YahooCrumb(client, clock::get), clock::get)

    @Test(timeout = 5_000)
    fun unauthorizedRefreshesTheCrumbOnceAndRetriesWithIt() = runBlocking {
        var quoteCalls = 0
        var cookieFetches = 0
        val client = clientFor { url, _ ->
            when {
                url.startsWith(YahooCrumb.COOKIE_URL) -> {
                    cookieFetches++
                    YahooClient.Response(404, setCookies = listOf("A1=c$cookieFetches; Path=/"))
                }
                url.contains("/v1/test/getcrumb") -> YahooClient.Response(200, "crumb$cookieFetches")
                url.contains("quoteSummary") -> {
                    quoteCalls++
                    if (quoteCalls == 1) YahooClient.Response(401) else YahooClient.Response(200, fixture())
                }
                else -> error("unexpected request $url")
            }
        }

        val result = provider(client).fundamentals("AAPL")

        assertTrue(result is ProviderResult.Success)
        val value = (result as ProviderResult.Success).value
        assertEquals("AAPL", value.symbol)
        assertEquals(clock.get(), value.fetchedAt)
        assertEquals("USD", value.currency)
        assertTrue(value.stats != null)
        assertEquals("a refused crumb is refreshed exactly once", 2, quoteCalls)
        assertEquals(2, cookieFetches)
        val quote = requests.filter { it.first.contains("quoteSummary") }
        assertEquals(2, quote.size)
        assertTrue("the first attempt used the cached crumb", "crumb=crumb1" in quote[0].first)
        assertTrue("the retry used the fresh crumb", "crumb=crumb2" in quote[1].first)
        assertTrue(quote[0].second!!.contains("A1=c1"))
        assertTrue(quote[1].second!!.contains("A1=c2"))
    }

    @Test(timeout = 5_000)
    fun aSecondRejectionStopsAfterOneRetryInsteadOfLooping() = runBlocking {
        var quoteCalls = 0
        val client = clientFor { url, _ ->
            when {
                url.startsWith(YahooCrumb.COOKIE_URL) -> YahooClient.Response(404, setCookies = listOf("A1=c; Path=/"))
                url.contains("/v1/test/getcrumb") -> YahooClient.Response(200, "crumb")
                else -> {
                    quoteCalls++
                    YahooClient.Response(403)
                }
            }
        }

        assertEquals(ProviderResult.Failure(ProviderError.Unavailable), provider(client).fundamentals("AAPL"))
        assertEquals(2, quoteCalls)
    }

    @Test(timeout = 5_000)
    fun aMissingCookieLeavesTheFeatureUnavailable() = runBlocking {
        val client = clientFor { _, _ -> YahooClient.Response(404) }
        assertEquals(ProviderResult.Failure(ProviderError.Unavailable), provider(client).fundamentals("AAPL"))
        assertTrue("no quoteSummary request without credentials", requests.none { it.first.contains("quoteSummary") })
    }

    @Test(timeout = 5_000)
    fun unknownSymbolsAndRateLimitsSurfaceAsFailures() = runBlocking {
        val notFound = provider(clientFor { url, _ ->
                when {
                    url.startsWith(YahooCrumb.COOKIE_URL) -> YahooClient.Response(404, setCookies = listOf("A1=c; Path=/"))
                    url.contains("/v1/test/getcrumb") -> YahooClient.Response(200, "crumb")
                    else -> YahooClient.Response(404)
                }
            },
        )
        assertEquals(ProviderResult.Failure(ProviderError.NotFound), notFound.fundamentals("NOPE"))

        val limited = provider(clientFor { url, _ ->
                when {
                    url.startsWith(YahooCrumb.COOKIE_URL) -> YahooClient.Response(404, setCookies = listOf("A1=c; Path=/"))
                    url.contains("/v1/test/getcrumb") -> YahooClient.Response(200, "crumb")
                    else -> YahooClient.Response(429)
                }
            },
        )
        assertEquals(ProviderResult.Failure(ProviderError.RateLimited()), limited.fundamentals("AAPL"))
    }

    @Test(timeout = 5_000)
    fun aRefusedPayloadWithAnErrorBlockIsAParseFailure() = runBlocking {
        val client = clientFor { url, _ ->
            when {
                url.startsWith(YahooCrumb.COOKIE_URL) -> YahooClient.Response(404, setCookies = listOf("A1=c; Path=/"))
                url.contains("/v1/test/getcrumb") -> YahooClient.Response(200, "crumb")
                else -> YahooClient.Response(200, """{"quoteSummary":{"result":null,"error":{"code":"Unauthorized"}}}""")
            }
        }
        assertEquals(ProviderResult.Failure(ProviderError.Parse), provider(client).fundamentals("AAPL"))
    }
}
