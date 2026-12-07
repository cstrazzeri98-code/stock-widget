package io.github.sebytzr16.stockwidget.core.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertTagLayoutTest {
    private val plotTop = 0f
    private val priceBottom = 200f
    private val gap = 2f
    private val height = 20f

    @Test
    fun aTagSitsCentredOnItsLineWhenNothingCoversIt() {
        val top = AlertTagLayout.tagTop(
            priceY = 100f, height = height, plotTop = plotTop, priceBottom = priceBottom,
            gap = gap, placed = emptyList(), ladder = false, ladderTagged = false,
        )
        assertEquals(90f, top!!, 0f)
    }

    @Test
    fun aTagAtTheEdgeIsPulledInsideTheScale() {
        val topBottom = AlertTagLayout.tagTop(
            priceY = 199f, height = height, plotTop = plotTop, priceBottom = priceBottom,
            gap = gap, placed = emptyList(), ladder = false, ladderTagged = false,
        )
        assertEquals(180f, topBottom!!, 0f)
        val topTop = AlertTagLayout.tagTop(
            priceY = 1f, height = height, plotTop = plotTop, priceBottom = priceBottom,
            gap = gap, placed = emptyList(), ladder = false, ladderTagged = false,
        )
        assertEquals(0f, topTop!!, 0f)
    }

    @Test
    fun aSingleIsShiftedClearOfTheTagAlreadyPlaced() {
        val occupied = listOf(AlertTagLayout.Box(90f, 110f))
        val top = AlertTagLayout.tagTop(
            priceY = 92f, height = height, plotTop = plotTop, priceBottom = priceBottom,
            gap = gap, placed = occupied, ladder = false, ladderTagged = false,
        )
        // The free slot above the existing tag is nearer than the one below it, and it clears it.
        assertEquals(68f, top!!, 0f)
        assertTrue(top + height + gap <= occupied.first().top)
    }

    @Test
    fun anInlineTagsLeaderDropsFromItsOwnRightEdge() {
        // An inline tag hangs at the plot's left over its line, so a tag pushed off its line is
        // tied back by a short vertical line at the tag's right edge, never across the plot.
        val (lineX, tagX) = AlertTagLayout.connector(
            inside = true, scaleRight = 600f, tagLeft = 18f, tagRight = 88f,
        )
        assertEquals(88f, lineX, 0f)
        assertEquals(88f, tagX, 0f)
    }

    @Test
    fun aGutterTagIsReachedFromTheScaleEdgeToItsLeftSide() {
        val (lineX, tagX) = AlertTagLayout.connector(
            inside = false, scaleRight = 600f, tagLeft = 606f, tagRight = 676f,
        )
        assertEquals(600f, lineX, 0f)
        assertEquals(606f, tagX, 0f)
    }

    @Test
    fun aDenseLadderKeepsOneTagButASpreadLadderTagsEachLine() {
        val dense = mutableListOf<AlertTagLayout.Box>()
        val first = AlertTagLayout.tagTop(
            priceY = 10f, height = height, plotTop = plotTop, priceBottom = priceBottom,
            gap = gap, placed = dense, ladder = true, ladderTagged = false,
        )
        dense += AlertTagLayout.Box(first!!, first + height)
        // A second rung one pixel away has no room: the ladder already shows a tag.
        assertNull(
            AlertTagLayout.tagTop(
                priceY = 11f, height = height, plotTop = plotTop, priceBottom = priceBottom,
                gap = gap, placed = dense, ladder = true, ladderTagged = true,
            ),
        )
        // A rung far down the scale still gets its own tag.
        val far = AlertTagLayout.tagTop(
            priceY = 150f, height = height, plotTop = plotTop, priceBottom = priceBottom,
            gap = gap, placed = dense, ladder = true, ladderTagged = true,
        )
        assertEquals(140f, far!!, 0f)
    }
}
