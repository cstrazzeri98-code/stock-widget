package io.github.sebytzr16.stockwidget.core.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ChartViewportTest {
    @Test
    fun logarithmicPriceAxisUsesRatiosAndPreservesTheZoomAnchor() {
        val prices = ChartPriceRange(1.0, 1000.0, logarithmic = true)
        assertEquals(10.0, prices.priceAtFraction(2.0 / 3), 1e-9)
        assertEquals(100.0, prices.priceAtY(50f, 0f, 150f), 1e-9)
        assertEquals(100f, prices.yAtPrice(10.0, 0f, 150f), 1e-5f)
        assertEquals(100.0, prices.zoom(2.0, 2.0 / 3).priceAtY(50f, 0f, 150f), 1e-9)
        assertEquals(prices, prices.include(0.0))
        assertTrue(prices.yAtPrice(-1.0, 0f, 150f).isNaN())
        assertTrue(ChartPriceRange.fit(listOf(ChartBar(0, null, null, null, 0.01)), logarithmic = true).low > 0)
    }

    @Test
    fun adjustmentScalesOhlcAndKeepsBarsWithoutAnAdjustedClose() {
        val raw = ChartBar(1, 80.0, 120.0, 60.0, 100.0, 500, adjClose = 25.0)
        assertEquals(
            raw.copy(open = 20.0, high = 30.0, low = 15.0, close = 25.0),
            raw.withAdjustedPrices(),
        )
        val missing = raw.copy(adjClose = null)
        assertEquals(missing, missing.withAdjustedPrices())
        val bad = raw.copy(adjClose = 0.0)
        assertEquals(bad, bad.withAdjustedPrices())
    }

    @Test
    fun priceMappingUsesThePriceBandAndInvertsTheVerticalAxis() {
        val prices = ChartPriceRange(80.0, 120.0)
        val top = 16f
        val bottom = 176f
        assertEquals(top, prices.yAtPrice(120.0, top, bottom), 0f)
        assertEquals(bottom, prices.yAtPrice(80.0, top, bottom), 0f)
        assertEquals(110.0, prices.priceAtY(56f, top, bottom), 0.0)
        val zoomed = prices.zoom(2.0, 0.5)
        assertEquals(95.25, zoomed.priceAtY(zoomed.yAtPrice(95.25, top, bottom), top, bottom), 1e-6)
        assertTrue(zoomed.yAtPrice(80.0, top, bottom) > bottom)
    }

    @Test
    fun panAndZoomClampToLoadedBars() {
        val latest = ChartViewport.auto(100)
        assertEquals(0.0, latest.pan(-500.0, 100).start, 0.0)
        assertEquals(30.0, latest.pan(500.0, 100).start, 0.0)
        assertEquals(5.0, latest.zoom(100.0, 0.5, 100).span, 0.0)
        assertEquals(ChartViewport(0.0, 100.0), latest.zoom(0.01, 0.5, 100))
        assertEquals(ChartViewport(0.0, 2.0), ChartViewport.auto(2).zoom(100.0, 0.5, 2))
        assertEquals(0, ChartViewport.auto(0).endIndex(0))
    }

    @Test
    fun zoomRetainsFocalBarAndPrependingKeepsTheWindow() {
        val initial = ChartViewport(20.0, 40.0)
        val zoomed = initial.zoom(2.0, 0.25, 100)
        assertEquals(30.0, zoomed.start + 0.25 * zoomed.span, 0.0)
        val expanded = List(150) { ChartBar(it.toLong(), null, null, null, 10.0) }
        val rebased = zoomed.rebase(expanded.drop(50), expanded)
        assertEquals(zoomed.start + 50, rebased.start, 0.0)
        assertEquals(zoomed.span, rebased.span, 0.0)
    }

    @Test
    fun autoFitsLatestWindowAndIncludesVisibleWicks() {
        val viewport = ChartViewport.auto(90)
        assertEquals(20, viewport.firstIndex(90))
        assertEquals(90, viewport.endIndex(90))
        assertNull(viewport.price)
        val bar = ChartBar(0L, 12.0, 16.0, 10.0, 14.0)
        val fitted = ChartPriceRange.fit(listOf(bar))
        assertTrue(fitted.low < 10.0)
        assertTrue(fitted.high > 16.0)
        val stretched = fitted.zoom(2.0, 0.25)
        assertEquals(fitted.span / 2, stretched.span, 1e-9)
        assertEquals(fitted.low + fitted.span / 4, stretched.low + stretched.span / 4, 1e-9)
        assertTrue(ChartPriceRange.fit(listOf(bar.copy(open = 0.0, high = 0.0, low = 0.0, close = 0.0))).span > 0)
    }

    @Test
    fun hourlyGroupsUseExchangeDaysAndRetainOhlcv() {
        val start = Instant.parse("2026-11-18T18:30:00Z").toEpochMilli()
        val bars = (0..7).map { i ->
            ChartBar(start + i * 3_600_000L, 10.0 + i, 15.0 + i, 8.0 - i, 12.0 + i, if (i == 1) null else 10L)
        }
        val exchange = ZoneId.of("America/New_York")
        val fourHours = ChartMath.groupHourlyBars(bars, 4, exchange)
        assertEquals(listOf(bars[0].time, bars[4].time), fourHours.map { it.time })
        assertEquals(ChartBar(start, 10.0, 18.0, 5.0, 15.0, 30L, endTime = bars[3].time), fourHours[0])
        val eightHours = ChartMath.groupHourlyBars(bars, 8, exchange)
        assertEquals(ChartBar(start, 10.0, 22.0, 1.0, 19.0, 70L, endTime = bars.last().time), eightHours.single())
        val nextDay = bars.last().copy(time = Instant.parse("2026-11-19T05:30:00Z").toEpochMilli(), volume = null)
        assertEquals(listOf(eightHours.single(), nextDay), ChartMath.groupHourlyBars(bars + nextDay, 8, exchange))
        // Even a one-hour step must start a new candle at midnight in the exchange zone.
        val midnight = nextDay.copy(time = nextDay.time - 3_600_000)
        assertEquals(listOf(midnight, nextDay), ChartMath.groupHourlyBars(listOf(midnight, nextDay), 4, exchange))
        val afterGap = bars[2]
        assertEquals(listOf(bars.first(), afterGap), ChartMath.groupHourlyBars(listOf(bars.first(), afterGap), 4, exchange))
    }
}
