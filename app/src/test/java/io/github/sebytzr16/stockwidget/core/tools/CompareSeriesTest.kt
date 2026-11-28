package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.PricePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompareSeriesTest {

    @Test
    fun normalizesFromTheFirstCloseAndKeepsEachTimestamp() {
        val series = CompareSeries.normalize(
            listOf(
                PricePoint(200L, 11.0),
                PricePoint(100L, 10.0),
                PricePoint(300L, 12.0),
            ),
        )!!
        assertEquals(listOf(100L, 200L, 300L), series.times)
        assertEquals(0.0, series.percent[0], 1e-9)
        assertEquals(10.0, series.percent[1], 1e-9)
        assertEquals(20.0, series.percent[2], 1e-9)
    }

    @Test
    fun differentStartDatesKeepTheirOwnTimestamps() {
        val early = CompareSeries.normalize(listOf(PricePoint(100L, 10.0), PricePoint(300L, 11.0)))!!
        val late = CompareSeries.normalize(listOf(PricePoint(200L, 20.0), PricePoint(300L, 21.0)))!!
        assertEquals(listOf(100L, 300L), early.times)
        assertEquals(listOf(200L, 300L), late.times)
        // The last point is the same date but each line is normalized from its own start.
        assertEquals(10.0, early.percent.last(), 1e-9)
        assertEquals(5.0, late.percent.last(), 1e-9)
    }

    @Test
    fun aSingleOrInvalidSeriesHasNothingToPlot() {
        assertNull(CompareSeries.normalize(emptyList()))
        assertNull(CompareSeries.normalize(listOf(PricePoint(100L, 10.0))))
        assertNull(CompareSeries.normalize(listOf(PricePoint(100L, 0.0), PricePoint(200L, 10.0))))
    }
}
