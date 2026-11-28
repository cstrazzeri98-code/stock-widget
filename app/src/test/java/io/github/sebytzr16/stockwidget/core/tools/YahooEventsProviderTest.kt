package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class YahooEventsProviderTest {

    private fun fixture(): String =
        requireNotNull(javaClass.getResourceAsStream("/events/ko-dividends.json"))
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private fun provider(
        transport: suspend (String) -> YahooClient.Response,
    ): YahooEventsProvider {
        val clock = java.util.concurrent.atomic.AtomicLong(NOW)
        return YahooEventsProvider(
            YahooClient(YahooClient.USER_AGENT, clock::get, { ms -> clock.addAndGet(ms) }, { it / 5 }, transport),
            clock::get,
        )
    }

    @Test(timeout = 5_000)
    fun requestsDividendsAndSplitsAndReturnsOneSnapshot() = runBlocking {
        val urls = mutableListOf<String>()
        val provider = provider { url ->
            urls += url
            YahooClient.Response(200, fixture())
        }
        val result = provider.events("KO")
        assertEquals(1, urls.size)
        assertTrue(urls[0].startsWith("https://query1.finance.yahoo.com/v8/finance/chart/KO?"))
        assertTrue("events=div%7Csplit" in urls[0])
        val snapshots = (result as ProviderResult.Success<List<EventsSnapshot>>).value
        assertEquals(1, snapshots.size)
        val snapshot = snapshots.first()
        assertEquals("KO", snapshot.symbol)
        assertEquals("USD", snapshot.currency)
        assertEquals(8, snapshot.dividends.size)
        assertEquals(LocalDate.of(2024, 11, 29), snapshot.dividends.first().date)
        assertEquals(NOW, snapshot.fetchedAt)
    }

    @Test(timeout = 5_000)
    fun notFoundMapsToTheSharedError() = runBlocking {
        val provider = provider { YahooClient.Response(404) }
        assertEquals(ProviderResult.Failure(ProviderError.NotFound), provider.events("NOPE"))
    }

    @Test(timeout = 5_000)
    fun rateLimitMapsToRateLimited() = runBlocking {
        val provider = provider { YahooClient.Response(429) }
        val failure = provider.events("KO") as ProviderResult.Failure
        assertTrue(failure.error is ProviderError.RateLimited)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
