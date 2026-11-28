package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class DataStatusTest {
    private val now = Instant.parse("2026-10-26T15:00:00Z").toEpochMilli()
    private val minute = 60_000L
    private val quote = Quote(
        "AAPL", price = 100.0, marketTime = now - minute, fetchedAt = now,
        regular = Session(now - 90 * minute, now + 300 * minute),
    )

    @Test
    fun evaluatesTradeAndFetchAgeIndependentlyDuringOpenHours() {
        assertEquals(DataStatus.CURRENT, quoteDataStatus(quote, now, refreshMinutes = 30))
        assertEquals(DataStatus.CURRENT, quoteDataStatus(quote.copy(marketTime = now - 15 * minute), now, refreshMinutes = 30))
        assertEquals(DataStatus.STALE, quoteDataStatus(quote.copy(marketTime = now - 31 * minute), now, refreshMinutes = 30))
        assertEquals(DataStatus.STALE, quoteDataStatus(quote.copy(fetchedAt = now - 31 * minute), now, refreshMinutes = 30))
        assertEquals(DataStatus.CURRENT, quoteDataStatus(quote.copy(marketTime = 0L), now, refreshMinutes = 30))
    }

    @Test
    fun openMarketStalenessFollowsTheConfiguredRefreshInterval() {
        val scheduled = quote.copy(marketTime = now - 46 * minute, fetchedAt = now - 45 * minute)
        assertEquals(DataStatus.CURRENT, quoteDataStatus(scheduled, now, refreshMinutes = 60))
        assertEquals(DataStatus.STALE, quoteDataStatus(scheduled, now, refreshMinutes = 30))
    }

    @Test
    fun recentClosingQuoteRemainsAvailableOnWeekend() {
        val day = 86_400_000L
        val saturday = now + 5 * day
        val friday = now + 4 * day
        val closingQuote = quote.copy(marketTime = friday, fetchedAt = friday)
        assertEquals(DataStatus.CURRENT, quoteDataStatus(closingQuote, saturday, refreshMinutes = 30))
        assertEquals(DataStatus.STALE, quoteDataStatus(quote, saturday, refreshMinutes = 30))
    }

    @Test
    fun handlesAlwaysOpenMarketsAndMissingPrices() {
        val crypto = quote.copy(type = "CRYPTOCURRENCY", regular = null)
        assertEquals(DataStatus.CURRENT, quoteDataStatus(crypto, now, refreshMinutes = 30))
        assertEquals(DataStatus.UNAVAILABLE, quoteDataStatus(quote.copy(price = 0.0), now, refreshMinutes = 30))
        assertEquals(DataStatus.UNAVAILABLE, quoteDataStatus(null, now, refreshMinutes = 30))
    }
}
