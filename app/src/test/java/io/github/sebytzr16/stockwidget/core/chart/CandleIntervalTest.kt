package io.github.sebytzr16.stockwidget.core.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleIntervalTest {

    /** The only values Yahoo's v8 chart endpoint accepts for `range`. */
    private val validRanges = setOf(
        "1d", "5d", "1mo", "3mo", "6mo", "1y", "2y", "5y", "10y", "ytd", "max",
    )

    @Test
    fun everyPagingRangeIsAValidYahooRange() {
        for (interval in CandleInterval.entries) {
            for (range in interval.ranges) {
                assertTrue("${interval.name} asks for $range", range in validRanges)
            }
        }
    }

    @Test
    fun fiveMinuteIntervalsPagePastAMonthWithinYahoosCap() {
        // 5m, 15m and 30m are capped at 60 days; the third page must still be a valid range that
        // reaches past a month, or the paging never grows and the interval is stuck at ~1mo.
        for (interval in listOf(CandleInterval.M5, CandleInterval.M15, CandleInterval.M30)) {
            assertEquals(listOf("5d", "1mo", "3mo"), interval.ranges)
        }
    }
}
