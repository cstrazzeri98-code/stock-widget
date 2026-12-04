package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {

    private val hour = 3_600_000L
    private val day = 86_400_000L

    @Test
    fun movingAverageStaysNullUntilItsWindowIsFull() {
        val values = listOf<Double?>(1.0, 2.0, 3.0, 4.0, 5.0)
        assertEquals(listOf(null, null, 2.0, 3.0, 4.0), ChartMath.movingAverage(values, 3))
        assertEquals(listOf<Double?>(null, null, null, null, null), ChartMath.movingAverage(values, 20))
        assertEquals(values, ChartMath.movingAverage(values, 1))
        assertEquals(listOf<Double?>(null, null, null, null, null), ChartMath.movingAverage(values, 0))
    }

    @Test
    fun movingAverageBreaksWhereItsWindowHoldsAGap() {
        val values = listOf<Double?>(1.0, 2.0, null, 4.0, 5.0, 6.0)
        assertEquals(listOf(null, 1.5, null, null, 4.5, 5.5), ChartMath.movingAverage(values, 2))
        val gaps = listOf<Double?>(null, null, null, 4.0)
        assertEquals(listOf<Double?>(null, null, null, 4.0), ChartMath.movingAverage(gaps, 1))
    }

    @Test
    fun compareLinesStartAtTheFirstTimestampEverySeriesShares() {
        val base = listOf(
            PricePoint(100, 10.0),
            PricePoint(200, 11.0),
            PricePoint(300, 12.0),
            PricePoint(400, 13.0),
            PricePoint(500, 14.0),
        )
        val other = listOf(PricePoint(200, 20.0), PricePoint(300, 22.0), PricePoint(500, 25.0))
        val lines = ChartMath.normalizeComparison(base, listOf("AAA" to base, "BBB" to other))
        assertEquals(listOf("AAA", "BBB"), lines.map { it.symbol })
        assertEquals(5, lines[0].values.size)
        // Both series start where the later one does.
        assertNull(lines[0].values[0])
        assertEquals(0.0, lines[0].values[1]!!, 1e-9)
        assertEquals(100.0 / 11.0, lines[0].values[2]!!, 1e-9)
        assertEquals(0.0, lines[1].values[1]!!, 1e-9)
        assertEquals(10.0, lines[1].values[2]!!, 1e-9)
        // A bar the other series does not have yet keeps its last price: flat, not a gap.
        assertEquals(10.0, lines[1].values[3]!!, 1e-9)
        assertEquals(25.0, lines[1].values[4]!!, 1e-9)
        assertEquals(25.0, lines[1].latest!!, 1e-9)
    }

    @Test
    fun compareLineWithoutOverlapHasNoValues() {
        val base = listOf(PricePoint(1_000, 10.0), PricePoint(2_000, 11.0))
        val later = listOf(PricePoint(3_000, 30.0))
        val lines = ChartMath.normalizeComparison(base, listOf("CCC" to later))
        assertTrue(lines[0].values.all { it == null })
        assertNull(lines[0].latest)
        assertTrue(ChartMath.normalizeComparison(emptyList(), listOf("CCC" to later)).isEmpty())
    }

    @Test
    fun compareIgnoresUsablePricesThatAreNotPositive() {
        val base = listOf(PricePoint(100, 10.0), PricePoint(200, 12.0))
        val other = listOf(PricePoint(100, 0.0), PricePoint(200, 20.0))
        val line = ChartMath.normalizeComparison(base, listOf("DDD" to other))[0]
        assertNull(line.values[0])
        assertEquals(0.0, line.values[1]!!, 1e-9)
    }

    @Test
    fun downsamplingKeepsExtremesAndSumsVolume() {
        val bars = listOf(
            bar(1_000, 10.0, 12.0, 9.0, 11.0, 100),
            bar(2_000, 11.0, 13.0, 10.0, 12.0, 200),
            bar(3_000, 12.0, 99.0, 11.0, 13.0, 300),
            bar(4_000, 13.0, 14.0, 2.0, 13.5, 400),
            bar(5_000, 13.5, 15.0, 3.0, 14.0, 500),
            bar(6_000, 14.0, 16.0, 4.0, 15.0, 600),
        )
        val out = ChartMath.downsampleBars(bars, 3)
        assertEquals(3, out.size)
        assertEquals(99.0, out.mapNotNull { it.high }.maxOrNull()!!, 1e-9)
        assertEquals(2.0, out.mapNotNull { it.low }.minOrNull()!!, 1e-9)
        // Each candle opens on the first bar of its bucket and closes on the last.
        assertEquals(10.0, out[0].open!!, 1e-9)
        assertEquals(12.0, out[0].close, 1e-9)
        assertEquals(300L, out[0].volume!!)
        assertEquals(1_000L, out[0].time)
        assertEquals(2_100L, out.sumOf { it.volume ?: 0L })
    }

    @Test
    fun mergingNeverGrowsAWickBeyondTheReportedHighAndLow() {
        // The second bar has no high or low of its own; its close must not stretch the wick.
        val bars = listOf(
            bar(1_000, 10.0, 11.0, 9.0, 10.5, 1),
            ChartBar(2_000, 10.5, null, null, 50.0, 1),
            ChartBar(3_000, null, null, null, 12.0, 1),
            ChartBar(4_000, null, null, null, 13.0, 1),
        )
        val merged = ChartMath.downsampleBars(bars, 2)
        assertEquals(11.0, merged[0].high!!, 1e-9)
        assertEquals(9.0, merged[0].low!!, 1e-9)
        // A bucket with no reported high or low at all keeps both null.
        assertNull(merged[1].high)
        assertNull(merged[1].low)
    }

    @Test
    fun downsamplingLeavesFittingBarsAndUnknownValuesAlone() {
        val bars = listOf(
            ChartBar(1_000, null, null, null, 10.0, null),
            ChartBar(2_000, null, null, null, 11.0, null),
            ChartBar(3_000, null, null, null, 12.0, null),
        )
        assertEquals(bars, ChartMath.downsampleBars(bars, 10))
        val merged = ChartMath.downsampleBars(bars, 2)
        assertEquals(2, merged.size)
        assertNull(merged[0].volume)
        assertNull(merged[0].open)
        assertNull(merged[0].high)
        assertEquals(11.0, merged[0].close, 1e-9)
    }

    @Test
    fun downsamplingKeepsSourceRangesAndClosingPointsWithUnorderedDuplicateTimes() {
        val bars = listOf(30L, 10L, 30L, 20L, 10L).mapIndexed { i, time ->
            ChartBar(time, 10.0, 20.0, 5.0, 11.0 + i)
        }
        val buckets = ChartMath.downsampleBarBuckets(bars, 2)
        assertEquals(listOf(0..2, 3..4), buckets.map { it.source })
        assertEquals(listOf(30L, 20L), buckets.map { it.bar.time })
        assertEquals(listOf(bars[2].closingPoint, bars[4].closingPoint), buckets.map { it.bar.closingPoint })
        assertEquals(bars.indices.map { it..it }, ChartMath.downsampleBarBuckets(bars, 5).map { it.source })
    }

    @Test
    fun downsamplingDoesNotMergePricesAcrossAGap() {
        val bars = listOf(10.0, Double.NaN, 12.0, 13.0).mapIndexed { i, close ->
            ChartBar(i.toLong(), null, null, null, close)
        }
        val buckets = ChartMath.downsampleBarBuckets(bars, 2)
        assertEquals(listOf(0..0, 1..1, 2..3), buckets.map { it.source })
        assertTrue(buckets[1].bar.close.isNaN())
        assertEquals(13.0, buckets[2].bar.close, 0.0)
        assertEquals(ChartPriceRange.fit(listOf(bars[0], bars[2])), ChartPriceRange.fit(bars.take(3)))
    }

    @Test
    fun aOneDayWindowFollowsItsBarsBackToTheSessionTheyBelongTo() {
        val t0 = 10 * day
        val regular = Session(t0 + 9 * hour, t0 + 17 * hour)
        val pre = Session(t0 + 4 * hour, regular.start)
        val post = Session(regular.end, t0 + 20 * hour)
        // Before today's open the bars are the last session's, on the same trading hours.
        val bars = listOf(
            ChartBar(regular.start - day - hour, null, null, null, 10.0, extended = true),
            ChartBar(regular.start - day + 3 * hour, null, null, null, 11.0),
            ChartBar(regular.end - day + hour, null, null, null, 12.0, extended = true),
        )
        val window = ChartMath.dayWindow(bars, regular, pre, post)!!
        assertEquals(regular.start - day, window.regularStart)
        assertEquals(pre.start - day, window.start)
        assertEquals(post.end - day, window.end)
        // Every bar sits inside the shifted window instead of piling up at the left edge.
        assertEquals(listOf(0.25f, 0.5f, 0.875f), window.positions!!)

        val plain = listOf(
            ChartBar(regular.start + hour, null, null, null, 10.0),
            ChartBar(regular.end - hour, null, null, null, 11.0),
        )
        val regularOnly = ChartMath.dayWindow(plain, regular, pre, post)!!
        assertEquals(regular.start, regularOnly.start)
        assertEquals(regular.end, regularOnly.end)
        assertEquals(listOf(0.125f, 0.875f), regularOnly.positions!!)
        assertNull(ChartMath.dayWindow(plain, null, pre, post))

        // Today's pre-market bars end before the open, which is still today's window.
        val early = listOf(
            ChartBar(pre.start + 4 * hour, null, null, null, 10.0, extended = true),
            ChartBar(pre.start + 4 * hour + 30 * 60_000L, null, null, null, 10.1, extended = true),
        )
        val beforeTheOpen = ChartMath.dayWindow(early, regular, pre, post)!!
        assertEquals(regular.start, beforeTheOpen.regularStart)
        assertEquals(pre.start, beforeTheOpen.start)
        assertEquals(listOf(0.25f, 0.28125f), beforeTheOpen.positions!!)
    }

    @Test
    fun aComparisonFollowsTheBarsTheChartActuallyDraws() {
        // The chart merges bars to its width, while the comparison is measured on the points.
        val points = (0 until 400).map { PricePoint(it * 1_000L, 10.0 + it) }
        val values = points.indices.map { it.toDouble() }
        val shown = ChartMath.downsampleBars((0 until 500).map { ChartBar(it * 800L, null, null, null, 10.0 + it) }, 250)
        assertEquals(250, shown.size)
        val aligned = ChartMath.alignCompare(points, listOf(CompareLine("AAA", values)), shown).single()
        assertEquals(shown.size, aligned.values.size)
        // The overlay reaches the last drawn bar instead of stopping where the points end.
        assertEquals(398.0, aligned.values.last()!!, 1e-9)
        for (i in shown.indices) {
            assertEquals(values[points.indexOfLast { it.time <= shown[i].time }], aligned.values[i]!!, 1e-9)
        }
    }

    @Test
    fun aComparisonStaysEmptyUntilItsOwnSymbolHasAPrice() {
        val points = (0 until 400).map { PricePoint(it * 1_000L, 10.0 + it) }
        val values = listOf<Double?>(null, null) + points.indices.drop(2).map { it.toDouble() }
        val shown = ChartMath.downsampleBars((0 until 500).map { ChartBar(it * 800L, null, null, null, 10.0 + it) }, 250)
        val aligned = ChartMath.alignCompare(points, listOf(CompareLine("BBB", values)), shown).single()
        assertNull(aligned.values[0])
        assertNull(aligned.values[1])
        assertEquals(3.0, aligned.values[2]!!, 1e-9)
    }

    @Test
    fun candlesNeedARealOpenHighAndLow() {
        assertTrue(ChartMath.hasOhlc(listOf(ChartBar(1_000, 10.0, 11.0, 9.0, 10.5))))
        // A close-only fallback (offline series, older cache) has nothing to draw a candle from.
        assertFalse(ChartMath.hasOhlc(listOf(ChartBar(1_000, null, null, null, 10.5), ChartBar(2_000, null, null, null, 11.0))))
        assertFalse(ChartMath.hasOhlc(listOf(ChartBar(1_000, 10.0, null, 9.0, 10.5))))
        assertFalse(ChartMath.hasOhlc(emptyList()))
    }

    @Test
    fun regularOnlyDropsThePreAndPostMarketBars() {
        val bars = listOf(
            ChartBar(1_000, null, null, null, 9.0, extended = true),
            ChartBar(2_000, null, null, null, 10.0),
            ChartBar(3_000, null, null, null, 11.0),
            ChartBar(4_000, null, null, null, 11.5, extended = true),
        )
        val regular = ChartMath.regularOnly(bars)
        assertEquals(listOf(2_000L, 3_000L), regular.map { it.time })
        assertFalse(regular.any { it.extended })
        // A regular-session series comes back whole, and an empty one stays empty.
        assertEquals(bars.subList(1, 3), ChartMath.regularOnly(bars.subList(1, 3)))
        assertEquals(emptyList<ChartBar>(), ChartMath.regularOnly(emptyList()))
    }

    @Test
    fun anInlineWindowEndsOnTheLastBarSoAnOpenSessionFillsTheWidth() {
        val t0 = 10 * day
        val regular = Session(t0 + 9 * hour, t0 + 17 * hour)
        // Two bars traded so far, well before the scheduled close: the inline chart must draw the
        // last bar at the right edge instead of leaving an empty afternoon.
        val bars = listOf(
            ChartBar(regular.start, null, null, null, 10.0),
            ChartBar(regular.start + 2 * hour, null, null, null, 11.0),
        )
        val inline = ChartMath.dayWindow(bars, regular, null, null, endAtLastBar = true)!!
        assertEquals(regular.start + 2 * hour, inline.end)
        assertEquals(listOf(0f, 1f), inline.positions!!)
        // The full-screen chart keeps the whole scheduled session, so the first bar stays at its
        // time of day instead of stretching to the right edge.
        val full = ChartMath.dayWindow(bars, regular, null, null)!!
        assertEquals(regular.end, full.end)
        assertEquals(listOf(0f, 0.25f), full.positions!!)
    }

    private fun bar(time: Long, open: Double, high: Double, low: Double, close: Double, volume: Long) =
        ChartBar(time, open, high, low, close, volume)
}
