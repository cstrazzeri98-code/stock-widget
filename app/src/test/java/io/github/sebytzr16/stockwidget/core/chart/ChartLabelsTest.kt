package io.github.sebytzr16.stockwidget.core.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shaded segment labels of a one-day chart: the pre-market label stays at the top-left of
 * its segment, the after-hours label is right-aligned inside its own, and a collision between
 * the two moves the after-hours label to the bottom of the plot so a segment never shows a
 * second line.
 */
class ChartLabelsTest {

    private val plotLeft = 16f
    private val plotRight = 344f
    private val plotBottom = 200f

    @Test
    fun thePreMarketLabelSitsAtTheLeftAndTheAfterHoursLabelAtTheRight() {
        val pre = ChartLabels.segmentLabel(
            segmentLeft = 16f,
            segmentRight = 120f,
            preMarket = true,
            labelWidth = 90f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = plotRight,
            plotBottom = plotBottom,
            inset = 3f,
        )
        assertEquals(19f, pre.left, 0.01f)
        assertEquals(10f, pre.top, 0.01f)

        val after = ChartLabels.segmentLabel(
            segmentLeft = 240f,
            segmentRight = 344f,
            preMarket = false,
            labelWidth = 90f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = plotRight,
            plotBottom = plotBottom,
            placed = listOf(pre),
            inset = 3f,
        )
        // Right-aligned at the segment's right edge, still a line above the price plot.
        assertEquals(341f - 90f, after.left, 0.01f)
        assertEquals(10f, after.top, 0.01f)
    }

    @Test
    fun theLabelsStayInsideTheChartWhenASegmentIsNarrow() {
        // A five-minute after-hours segment cannot hold the label: it is clamped to the plot.
        val after = ChartLabels.segmentLabel(
            segmentLeft = 340f,
            segmentRight = 344f,
            preMarket = false,
            labelWidth = 90f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = plotRight,
            plotBottom = plotBottom,
            inset = 3f,
        )
        assertTrue(after.left >= plotLeft)
        assertTrue(after.right <= plotRight)

        val pre = ChartLabels.segmentLabel(
            segmentLeft = 16f,
            segmentRight = 20f,
            preMarket = true,
            labelWidth = 200f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = plotRight,
            plotBottom = plotBottom,
        )
        assertTrue(pre.left >= plotLeft)
        assertTrue(pre.right <= plotRight)
    }

    @Test
    fun aCollidingAfterHoursLabelDropsToTheBottomOfThePlot() {
        // A half-day session puts the after-hours label over the pre-market one: instead of a
        // second line under it (which used to cover the price line and run past the segment),
        // the single label moves just above the baseline.
        val narrowRight = 120f
        val pre = ChartLabels.segmentLabel(
            segmentLeft = 16f,
            segmentRight = 60f,
            preMarket = true,
            labelWidth = 100f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = narrowRight,
            plotBottom = plotBottom,
        )
        val after = ChartLabels.segmentLabel(
            segmentLeft = 70f,
            segmentRight = 120f,
            preMarket = false,
            labelWidth = 100f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = narrowRight,
            plotBottom = plotBottom,
            placed = listOf(pre),
            bottomInset = 2f,
        )
        assertEquals(plotBottom - 2f - 12f, after.top, 0.01f)
        assertEquals(plotBottom - 2f, after.bottom, 0.01f)
        // One label per segment: no second text line was added under the pre-market one.
        assertFalse(after.intersects(pre))
        assertTrue(after.left >= plotLeft)
        assertTrue(after.right <= narrowRight)
    }

    @Test
    fun theBottomLabelStaysInsideThePlotOnATinyChart() {
        // The plot is shorter than the label plus its insets: the bottom place never goes above
        // the plot's top, so the label stays inside the chart instead of being clipped away.
        val after = ChartLabels.segmentLabel(
            segmentLeft = 16f,
            segmentRight = 120f,
            preMarket = false,
            labelWidth = 100f,
            labelHeight = 12f,
            top = 10f,
            plotLeft = plotLeft,
            plotRight = 120f,
            plotBottom = 15f,
            placed = listOf(ChartLabels.Box(16f, 10f, 100f, 12f)),
            bottomInset = 2f,
        )
        assertEquals(10f, after.top, 0.01f)
    }
}
