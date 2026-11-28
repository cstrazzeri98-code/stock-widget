package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.YahooClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.io.IOException
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class YahooCrumbTest {

    private val clock = AtomicLong(1_800_000_000_000L)
    private val requests = mutableListOf<Pair<String, String?>>()

    private fun client(handler: (String, String?) -> YahooClient.Response) =
        YahooClient(YahooClient.USER_AGENT, clock::get, { clock.addAndGet(it) }, { it / 5 }, transport = null).apply {
            cookieTransport = { url, cookie ->
                requests += url to cookie
                handler(url, cookie)
            }
        }

    private val cookieResponse = YahooClient.Response(
        404,
        retryAfter = null,
        setCookies = listOf("A1=abc123; Path=/; Domain=.yahoo.com; Secure", "A3=def456; Path=/"),
    )

    private fun crumbFor(client: YahooClient) = YahooCrumb(client, clock::get)

    @Test(timeout = 5_000)
    fun collectsTheCookieAndSendsItForTheCrumb() = runBlocking {
        val crumb = crumbFor(
            client { url, _ ->
                if (url.startsWith(YahooCrumb.COOKIE_URL)) cookieResponse else YahooClient.Response(200, "aBcD1234xyz")
            },
        )

        val credentials = crumb.credentials()!!

        assertEquals("A1=abc123; A3=def456", credentials.cookie)
        assertEquals("aBcD1234xyz", credentials.crumb)
        assertEquals(clock.get(), credentials.fetchedAt)
        assertEquals(listOf(YahooCrumb.COOKIE_URL, YahooCrumb.CRUMB_URL), requests.map { it.first })
        assertEquals(listOf(null, "A1=abc123; A3=def456"), requests.map { it.second })
    }

    @Test(timeout = 5_000)
    fun thePairIsCachedUntilItExpires() = runBlocking {
        val crumb = crumbFor(
            client { url, _ ->
                if (url.startsWith(YahooCrumb.COOKIE_URL)) cookieResponse else YahooClient.Response(200, "aBcD1234xyz")
            },
        )

        crumb.credentials()
        crumb.credentials()
        assertEquals("one cookie fetch and one crumb fetch", 2, requests.size)

        clock.addAndGet(YahooCrumb.TTL_MS)
        crumb.credentials()
        assertEquals(4, requests.size)
    }

    @Test(timeout = 5_000)
    fun missingCookieLeavesFundamentalsUnavailable() = runBlocking {
        val crumb = crumbFor(client { _, _ -> YahooClient.Response(404) })
        assertNull(crumb.credentials())
        assertEquals(listOf(YahooCrumb.COOKIE_URL), requests.map { it.first })
    }

    @Test(timeout = 5_000)
    fun aRefusedCrumbLeavesFundamentalsUnavailable() = runBlocking {
        val crumb = crumbFor(
            client { url, _ ->
                if (url.startsWith(YahooCrumb.COOKIE_URL)) cookieResponse else YahooClient.Response(401)
            },
        )
        assertNull(crumb.credentials())
        assertNull("the failure is not cached", crumb.credentials())
    }

    @Test(timeout = 5_000)
    fun refreshDropsTheOldPairAndFetchesAFreshOne() = runBlocking {
        var cookies = 0
        val crumb = crumbFor(
            client { url, _ ->
                if (url.startsWith(YahooCrumb.COOKIE_URL)) {
                    cookies++
                    YahooClient.Response(404, setCookies = listOf("A1=c$cookies; Path=/"))
                } else {
                    YahooClient.Response(200, "crumb$cookies")
                }
            },
        )

        assertEquals("crumb1", crumb.credentials()!!.crumb)
        assertEquals("crumb2", crumb.refresh()!!.crumb)
        assertEquals("A1=c2", crumb.credentials()!!.cookie)
    }

    @Test
    fun credentialRedirectFollowsRelativeAndAllowedCrossHostLocations() = runBlocking {
        val client = client { url, _ ->
            when (url) {
                YahooCrumb.CRUMB_URL -> YahooClient.Response(302, location = "/moved")
                "https://query2.finance.yahoo.com/moved" -> YahooClient.Response(307, location = "https://query1.finance.yahoo.com/new")
                else -> YahooClient.Response(200, "crumb")
            }
        }
        assertEquals("crumb", client.cookieGet(YahooCrumb.CRUMB_URL, "A1=abc").body)
        assertEquals(listOf(YahooCrumb.CRUMB_URL, "https://query2.finance.yahoo.com/moved", "https://query1.finance.yahoo.com/new"),
            requests.map { it.first })
        assertTrue(requests.all { it.second == "A1=abc" })
    }

    @Test
    fun credentialRedirectRejectsDowngradesUnapprovedHostsAndThirdHop() = runBlocking {
        for (location in listOf("http://query2.finance.yahoo.com/new", "https://consent.yahoo.com/")) {
            requests.clear()
            val client = client { _, _ -> YahooClient.Response(302, location = location) }
            assertTrue(runCatching { client.cookieGet(YahooCrumb.CRUMB_URL, "A1=abc") }.exceptionOrNull() is IOException)
            assertEquals(1, requests.size)
        }
        requests.clear()
        val loop = client { _, _ -> YahooClient.Response(302, location = "/loop") }
        assertTrue(runCatching { loop.cookieGet(YahooCrumb.CRUMB_URL, "A1=abc") }.exceptionOrNull() is IOException)
        assertEquals(3, requests.size)
    }
}
