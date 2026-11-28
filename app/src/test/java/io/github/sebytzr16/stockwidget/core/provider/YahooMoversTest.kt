package io.github.sebytzr16.stockwidget.core.provider

import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.MoverRegion
import io.github.sebytzr16.stockwidget.core.MoversSnapshot
import io.github.sebytzr16.stockwidget.core.YahooClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class YahooMoversTest {
    private val clock = AtomicLong(1_800_000_000_000L)
    private val waits = mutableListOf<Long>()

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/movers/$name.json")).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun provider(
        region: MoverRegion,
        category: MoverCategory,
        transport: suspend (String) -> YahooClient.Response,
    ) = YahooMovers(
        YahooClient(YahooClient.USER_AGENT, clock::get, { waits += it; clock.addAndGet(it) }, { it / 5 }, transport),
        region,
        category,
        clock::get,
    )

    @Test(timeout = 5_000)
    fun screenerUsesTheKeylessEndpointAndParsesTheList() = runBlocking {
        val urls = mutableListOf<String>()
        val provider = provider(MoverRegion.US, MoverCategory.LOSERS) { url ->
            urls += url
            YahooClient.Response(200, fixture("day_losers"))
        }
        val snapshot = (provider.movers() as ProviderResult.Success<MoversSnapshot>).value
        assertEquals(1, urls.size)
        assertTrue(urls[0].startsWith("https://query1.finance.yahoo.com/v1/finance/screener/predefined/saved?"))
        assertTrue("scrIds=day_losers" in urls[0])
        assertTrue("count=25" in urls[0])
        assertTrue("region=US" in urls[0])
        assertEquals(MoverCategory.LOSERS, snapshot.category)
        assertEquals("VRTX", snapshot.items.first().symbol)
    }

    @Test(timeout = 5_000)
    fun trendingUsesTheRegionPathAndKeepsMissingFieldsNull() = runBlocking {
        val urls = mutableListOf<String>()
        val provider = provider(MoverRegion.US, MoverCategory.TRENDING) { url ->
            urls += url
            YahooClient.Response(200, fixture("trending"))
        }
        val snapshot = (provider.movers() as ProviderResult.Success<MoversSnapshot>).value
        assertTrue(urls[0].endsWith("/v1/finance/trending/US"))
        assertEquals(MoverCategory.TRENDING, snapshot.category)
        assertEquals("BTC-USD", snapshot.items.first().symbol)
        assertNull(snapshot.items.first().price)
    }

    @Test(timeout = 5_000)
    fun emptyListIsUnavailableInsteadOfAnEmptyStrip() = runBlocking {
        val provider = provider(MoverRegion.US, MoverCategory.GAINERS) {
            YahooClient.Response(200, """{"finance":{"result":[{"quotes":[]}]}}""")
        }
        assertEquals(ProviderResult.Failure(ProviderError.Unavailable), provider.movers())
    }

    @Test(timeout = 5_000)
    fun aRateLimitCoolsDownEveryProviderSharingTheClient() = runBlocking {
        val calls = AtomicInteger()
        val client = YahooClient(YahooClient.USER_AGENT, clock::get, { waits += it; clock.addAndGet(it) }, { it / 5 }) {
            calls.incrementAndGet()
            YahooClient.Response(429, retryAfter = "20")
        }
        val gainers = YahooMovers(client, MoverRegion.US, MoverCategory.GAINERS, clock::get)
        val trending = YahooMovers(client, MoverRegion.US, MoverCategory.TRENDING, clock::get)

        assertEquals(ProviderResult.Failure(ProviderError.RateLimited(20_000L)), gainers.movers())
        // Same client: the second provider is cooled down before it touches the network.
        assertEquals(ProviderResult.Failure(ProviderError.RateLimited(20_000L)), trending.movers())
        assertEquals(1, calls.get())
    }

    @Test(timeout = 5_000)
    fun rateLimitSurfacesAsRateLimited() = runBlocking {
        val provider = provider(MoverRegion.US, MoverCategory.GAINERS) {
            YahooClient.Response(429)
        }
        assertEquals(ProviderResult.Failure(ProviderError.RateLimited(2_400L)), provider.movers())
        assertEquals(listOf(600L, 1_200L), waits)
    }
}
