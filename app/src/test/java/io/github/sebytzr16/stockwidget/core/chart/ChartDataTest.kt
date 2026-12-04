package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.RangeSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartDataTest {
    @Test
    fun adjustedHistoryLeavesGapsAndIndicatorsRestartAfterThem() {
        val bars = List(45) { i ->
            ChartBar(i.toLong(), 100.0, 120.0, 80.0, 100.0, 500, adjClose = 25.0.takeUnless { i == 20 })
        }
        val prices = RangeSeries(emptyList(), 80.0, bars = bars).chartPrices(adjusted = true)
        val gap = prices.bars[20]
        assertEquals(20L, gap.closeTime)
        assertEquals(500L, gap.volume!!)
        assertTrue(gap.close.isNaN())
        assertNull(gap.open)
        assertNull(gap.high)
        assertNull(gap.low)
        assertEquals(25.0, prices.bars[21].close, 0.0)
        val bands = ChartIndicators.bollinger(prices.bars.map { it.close })
        assertEquals(25.0, bands[19]!!.middle, 0.0)
        assertTrue(bands.subList(20, 40).all { it == null })
        assertEquals(25.0, bands[40]!!.middle, 0.0)
    }

    @Test
    fun adjustedModeFallsBackToRawWhenNoAdjustmentIsUsable() {
        val bars = listOf(
            ChartBar(1L, null, null, null, 100.0),
            ChartBar(2L, null, null, null, 110.0, adjClose = 0.0),
        )
        val prices = RangeSeries(emptyList(), 80.0, bars = bars).chartPrices(adjusted = true)
        assertSame(bars, prices.bars)
        assertEquals(80.0, prices.reference!!, 0.0)
        assertEquals(110.0, prices.livePrice(110.0)!!, 0.0)
    }

    @Test
    fun adjustedReferenceUsesPreviousCloseAndKeepsTheReturnAtAConstantFactor() {
        for (factor in listOf(1.0, 0.25)) {
            val bar = ChartBar(1L, null, null, null, 100.0, adjClose = 100.0 * factor)
            val series = RangeSeries(emptyList(), 80.0, bars = listOf(bar))
            val prices = series.chartPrices(adjusted = true)
            val reference = prices.reference!!
            assertEquals(80.0 * factor, reference, 0.0)
            assertEquals(0.25, (prices.bars.first().close - reference) / reference, 0.0)
            assertEquals(110.0 * factor, prices.livePrice(110.0)!!, 0.0)
        }
    }

    @Test
    fun missingFirstOrLastAdjustmentLeavesDependentPricesUnknown() {
        val raw = ChartBar(1L, null, null, null, 100.0)
        val adjusted = ChartBar(2L, null, null, null, 100.0, adjClose = 25.0)
        val last = ChartBar(3L, null, null, null, 100.0)
        val prices = RangeSeries(emptyList(), 80.0, bars = listOf(raw, adjusted, last)).chartPrices(adjusted = true)
        assertNull(prices.reference)
        assertNull(prices.livePrice(100.0))
    }
}
