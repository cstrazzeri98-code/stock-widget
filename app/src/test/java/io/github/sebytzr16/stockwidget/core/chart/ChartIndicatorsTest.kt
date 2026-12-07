package io.github.sebytzr16.stockwidget.core.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartIndicatorsTest {
    @Test
    fun rsiUsesWilderSmoothingAfterFourteenChanges() {
        val closes = listOf(
            44.34, 44.09, 44.15, 43.61, 44.33, 44.83, 45.10, 45.42,
            45.84, 46.08, 45.89, 46.03, 45.61, 46.28, 46.28, 46.00,
        )
        val rsi = ChartIndicators.rsi(closes)
        assertTrue(rsi.take(14).all { it == null })
        assertEquals(70.464135, rsi[14]!!, 1e-6)
        assertEquals(66.249619, rsi[15]!!, 1e-6)
        assertEquals(50.0, ChartIndicators.rsi(List(15) { 12.0 }).last()!!, 0.0)
        assertEquals(100.0, ChartIndicators.rsi((1..15).map(Int::toDouble)).last()!!, 0.0)
        assertEquals(0.0, ChartIndicators.rsi((15 downTo 1).map(Int::toDouble)).last()!!, 0.0)
    }

    @Test
    fun macdWarmsUpTheLineAndSignalSeparatelyThenTracksAStep() {
        // On a unit ramp the SMA-seeded EMAs trail by (period - 1) / 2.
        val macd = ChartIndicators.macd((1..34).map(Int::toDouble) + 45.0)
        assertTrue(macd.take(25).all { it == null })
        assertEquals(7.0, macd[25]!!.line, 1e-10)
        assertTrue(macd.subList(25, 33).all { it != null && it.signal == null && it.histogram == null })
        assertEquals(7.0, macd[33]!!.signal!!, 1e-10)
        assertEquals(0.0, macd[33]!!.histogram!!, 1e-10)
        val step = macd.last()!!
        val response = 10.0 * (2.0 / 13 - 2.0 / 27)
        assertEquals(7.0 + response, step.line, 1e-10)
        assertEquals(7.0 + response / 5, step.signal!!, 1e-10)
        assertEquals(response * 4 / 5, step.histogram!!, 1e-10)
    }

    @Test
    fun bollingerUsesTwentyClosesAndPopulationDeviation() {
        val bands = ChartIndicators.bollinger((1..21).map(Int::toDouble))
        assertTrue(bands.take(19).all { it == null })
        val first = bands[19]!!
        assertEquals(10.5, first.middle, 0.0)
        assertEquals(22.0325625947, first.upper, 1e-10)
        assertEquals(-1.0325625947, first.lower, 1e-10)
        assertEquals(first.upper + 1.0, bands[20]!!.upper, 1e-10)
        assertEquals(BollingerBands(20.0, 20.0, 20.0), ChartIndicators.bollinger(List(20) { 20.0 }).last())
    }

    @Test
    fun missingPricesRestartWarmup() {
        val closes = List(34) { 42.0 } + Double.NaN + List(34) { 42.0 }
        assertTrue(ChartIndicators.rsi(closes).subList(34, 49).all { it == null })
        assertTrue(ChartIndicators.bollinger(closes).subList(34, 54).all { it == null })
        val macd = ChartIndicators.macd(closes)
        assertTrue(macd.subList(34, 60).all { it == null })
        assertNull(macd[67]!!.signal)
        assertEquals(0.0, macd[68]!!.signal!!, 1e-10)
    }
}
