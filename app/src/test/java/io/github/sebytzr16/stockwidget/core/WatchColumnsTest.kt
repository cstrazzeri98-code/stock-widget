package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.fundamentals.DividendFrequency
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchColumnsTest {

    private val quote = Quote(
        symbol = "AAPL", name = "Apple", price = 200.0, previousClose = 190.0,
        yearHigh = 240.0, yearLow = 140.0, volume = 48_000_000L, currency = "USD",
        marketCap = 3_000_000_000_000.0,
    )

    private fun fundamentals(
        marketCap: Double? = null,
        pe: Double? = null,
        yield: Double? = null,
        etfYield: Double? = null,
        high: Double? = null,
        low: Double? = null,
    ) = Fundamentals(
        symbol = "AAPL",
        fetchedAt = 1L,
        currency = "USD",
        stats = Fundamentals.Stats(marketCap = marketCap, week52High = high, week52Low = low),
        financials = pe?.let { Fundamentals.Financials(peTrailing = it) },
        dividends = yield?.let { Fundamentals.Dividends(yield = it, frequency = DividendFrequency.QUARTERLY) },
        etf = etfYield?.let { Fundamentals.Etf(yield = it) },
    )

    @Test
    fun dayChangeIsTheOriginalBehaviourAndKeepsItsDirection() {
        val sec = WatchColumns.secondary(WatchColumn.DAY_CHANGE, quote, null)!!
        assertEquals(true, sec.up)
        assertTrue(sec.text.contains("5.26%") || sec.text.contains("5,26%"))
        assertNull(sec.range)
    }

    @Test
    fun marketCapFallsBackToTheQuoteWhenFundamentalsAreMissing() {
        val withFundamentals = WatchColumns.secondary(WatchColumn.MARKET_CAP, quote, fundamentals(marketCap = 2.0e12))!!
        val fromQuote = WatchColumns.secondary(WatchColumn.MARKET_CAP, quote, null)!!
        assertTrue(withFundamentals.text.isNotBlank())
        assertTrue(fromQuote.text.isNotBlank())
        assertNull(WatchColumns.secondary(WatchColumn.MARKET_CAP, quote.copy(marketCap = null), null))
    }

    @Test
    fun peYieldAndVolumeComeFromTheRightSections() {
        assertTrue(WatchColumns.secondary(WatchColumn.PE, quote, fundamentals(pe = 28.5))!!.text.contains("28"))
        assertTrue(WatchColumns.secondary(WatchColumn.DIVIDEND_YIELD, quote, fundamentals(yield = 0.0052))!!.text.contains("%"))
        // A fund publishes its yield in the ETF section.
        assertTrue(WatchColumns.secondary(WatchColumn.DIVIDEND_YIELD, quote, fundamentals(etfYield = 0.0129))!!.text.contains("%"))
        assertTrue(WatchColumns.secondary(WatchColumn.VOLUME, quote, null)!!.text.contains("M"))
        // Missing data is null so the row can render "—", never a fake zero.
        assertNull(WatchColumns.secondary(WatchColumn.PE, quote, fundamentals()))
        assertNull(WatchColumns.secondary(WatchColumn.DIVIDEND_YIELD, quote, null))
        assertNull(WatchColumns.secondary(WatchColumn.VOLUME, quote.copy(volume = null), null))
    }

    @Test
    fun volumeFallsBackToCachedFundamentalsAndKeepsAKnownZero() {
        val cached = fundamentals().copy(stats = Fundamentals.Stats(volume = 12_000_000L))
        assertTrue(WatchColumns.secondary(WatchColumn.VOLUME, quote.copy(volume = null), cached)!!.text.contains("M"))
        // Zero shares traded is real data, not an unavailable figure.
        assertEquals("0", WatchColumns.secondary(WatchColumn.VOLUME, quote.copy(volume = 0L), null)!!.text)
    }

    @Test
    fun aNegativePeKeepsItsSign() {
        val text = WatchColumns.secondary(WatchColumn.PE, quote, fundamentals(pe = -12.5))!!.text
        assertTrue(text.contains(Fmt.MINUS))
    }

    @Test
    fun rangePositionUsesFundamentalsFirstThenTheQuoteAndClamps() {
        assertEquals(0.5, WatchColumns.rangePosition(190.0, 140.0, 240.0)!!, 1e-9)
        assertEquals(0.0, WatchColumns.rangePosition(100.0, 140.0, 240.0)!!, 1e-9)
        assertEquals(1.0, WatchColumns.rangePosition(300.0, 140.0, 240.0)!!, 1e-9)
        // A high at or below the low, or a missing side, yields no position.
        assertNull(WatchColumns.rangePosition(200.0, 240.0, 140.0))
        assertNull(WatchColumns.rangePosition(200.0, 140.0, 140.0))
        assertNull(WatchColumns.rangePosition(null, 140.0, 240.0))

        val fromQuote = WatchColumns.secondary(WatchColumn.RANGE_52W, quote, null)!!
        assertTrue(fromQuote.range != null)
        val fromFundamentals = WatchColumns.secondary(WatchColumn.RANGE_52W, quote, fundamentals(high = 220.0, low = 180.0))!!
        assertEquals(0.5f, fromFundamentals.range!!, 1e-6f)
    }

    @Test
    fun aQuoteWithoutAPriceHasNoSecondaryMetric() {
        WatchColumn.entries.forEach { column ->
            assertNull(WatchColumns.secondary(column, quote.copy(price = 0.0), fundamentals(pe = 1.0)))
            assertNull(WatchColumns.secondary(column, null, null))
        }
    }
}
