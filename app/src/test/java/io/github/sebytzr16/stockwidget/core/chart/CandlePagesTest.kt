package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.RangeSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandlePagesTest {

    private fun series(vararg times: Long) = RangeSeries(
        points = times.map { PricePoint(it, 10.0) },
        reference = null,
        bars = times.map { ChartBar(it, 10.0, 11.0, 9.0, 10.5) },
    )

    @Test
    fun aPageIsOlderOnlyWhenItReachesFurtherBack() {
        val current = series(300, 400, 500)
        assertTrue(CandlePages.isOlder(series(100, 200, 300), current))
        // The same range back, or a page with nothing before the current oldest, adds nothing.
        assertFalse(CandlePages.isOlder(series(300, 400, 500), current))
        assertFalse(CandlePages.isOlder(series(500), current))
        assertFalse(CandlePages.isOlder(series(), current))
    }

    @Test
    fun mergingPrependsTheOlderBarsAndDropsTheRepeatedTail() {
        // Yahoo repeats the newer page's bars inside the older one; keep one copy of each.
        val older = series(100, 200, 300)
        val newer = series(300, 400, 500)
        val merged = CandlePages.merge(older, newer)
        assertEquals(listOf(100L, 200L, 300L, 400L, 500L), merged.bars.map { it.time })
        assertEquals(merged.bars.map { it.time }, merged.points.map { it.time })
    }

    @Test
    fun mergingAnEmptyPageLeavesTheCurrentSeries() {
        val current = series(300, 400)
        assertEquals(current, CandlePages.merge(series(), current))
    }
}
