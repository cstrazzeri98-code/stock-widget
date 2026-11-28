package io.github.sebytzr16.stockwidget.data

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.YahooClient
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.provider.YahooProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshResultTest {
    @Test(timeout = 5_000)
    fun rateLimitedOptionalHistoryDoesNotMarkFreshQuotesAsFailed() = runBlocking {
        val now = 10_000L
        val succeeded = """{"chart":{"result":[{"meta":{"regularMarketPrice":100}}]}}"""
        val provider = YahooProvider(
            YahooClient(YahooClient.USER_AGENT, { now }, { error("Unexpected inline retry") }, { 0L }) { url ->
                if ("range=5d" in url) YahooClient.Response(429, retryAfter = "20")
                else YahooClient.Response(200, succeeded)
            },
            now = { now },
        )

        val quote = provider.quote("TEST")
        val refresh = RefreshResult.from(listOf(quote))
        assertEquals(1, refresh.ok)
        assertEquals(0, refresh.failed)
        assertNull(refresh.failureMessage())
        val market = MarketData(
            quotes = mapOf("TEST" to (quote as ProviderResult.Success).value),
            lastSuccess = now,
            lastError = refresh.marketError(previous = "Previous refresh failed", targeted = false),
        )
        val persisted = Codec.decodeMarket(Codec.encodeMarket(market))
        assertEquals(now, persisted.lastSuccess)
        assertNull(persisted.lastError)
    }

    @Test
    fun manualRefreshReportsTheProviderForAPureRateLimitFailure() {
        val failure = ProviderResult.Failure(ProviderError.RateLimited())
        val refresh = RefreshResult.from(List(6) { failure })
        assertEquals("The market data provider is limiting requests. Try again later.", refresh.failureMessage())
        assertEquals(refresh.failureMessage(), refresh.marketError(previous = null, targeted = false))
    }

    @Test
    fun mixedFailuresArePrioritizedRegardlessOfSymbolOrder() {
        val missing = ProviderResult.Failure(ProviderError.NotFound)
        val network = ProviderResult.Failure(ProviderError.Network)
        val limited = ProviderResult.Failure(ProviderError.RateLimited())
        val mixedNetwork = List(5) { network } + missing
        val mixedLimited = List(4) { network } + limited + missing

        for (failures in listOf(mixedNetwork, mixedNetwork.reversed())) {
            val refresh = RefreshResult.from(failures)
            assertEquals(ProviderError.Network, refresh.error)
            assertEquals("Network error.", refresh.marketError(previous = null, targeted = false))
        }

        for (failures in listOf(mixedLimited, mixedLimited.reversed())) {
            assertEquals(limited.error, RefreshResult.from(failures).error)
        }
    }
}
