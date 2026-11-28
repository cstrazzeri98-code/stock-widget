package io.github.sebytzr16.stockwidget.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TickerMathTest {

    @Test
    fun stepUsesSpeedDensityAndElapsedSeconds() {
        assertEquals(20f, TickerMath.stepPx(speedDpPerSec = 20f, density = 2f, dtSeconds = 0.5f), 0.001f)
        assertEquals(0.24f, TickerMath.stepPx(speedDpPerSec = 12f, density = 2f, dtSeconds = 0.01f), 0.001f)
    }

    @Test
    fun stepIgnoresInvalidTimingAndScales() {
        assertEquals(0f, TickerMath.stepPx(20f, 2f, 0f), 0f)
        assertEquals(0f, TickerMath.stepPx(20f, 2f, -1f), 0f)
        assertEquals(0f, TickerMath.stepPx(20f, 2f, Float.NaN), 0f)
        assertEquals(0f, TickerMath.stepPx(0f, 2f, 1f), 0f)
        assertEquals(0f, TickerMath.stepPx(20f, 0f, 1f), 0f)
    }

    @Test
    fun indexWrapsBackByExactlyOneCycle() {
        assertEquals(0, TickerMath.normalizeIndex(3, 3))
        assertEquals(2, TickerMath.normalizeIndex(5, 3))
        assertEquals(1, TickerMath.normalizeIndex(1, 3))
        assertEquals(0, TickerMath.normalizeIndex(4, 0))
    }

    @Test
    fun copiesOnlyRepeatWhenContentIsWiderThanTheViewport() {
        assertEquals(1, TickerMath.copies(3, contentFits = true))
        assertEquals(3, TickerMath.copies(3, contentFits = false))
        assertEquals(1, TickerMath.copies(0, contentFits = false))
        assertEquals(1, TickerMath.copies(1, contentFits = true))
        // A single item can never loop, even if its card were wider than the row.
        assertEquals(1, TickerMath.copies(1, contentFits = false))
    }

    @Test
    fun aStaticTickerNeverRepeatsItsItems() {
        assertEquals(1, TickerMath.copies(3, contentFits = false, animate = false))
        assertEquals(1, TickerMath.copies(60, contentFits = false, animate = false))
    }

    @Test
    fun displayCopiesWaitsForAFreshMeasurement() {
        // A changed item list is rendered once until it has been measured again.
        assertEquals(1, TickerMath.displayCopies(3, contentFits = false, animate = true, measured = false))
        assertEquals(3, TickerMath.displayCopies(3, contentFits = false, animate = true, measured = true))
        assertEquals(1, TickerMath.displayCopies(3, contentFits = true, animate = true, measured = true))
        // Disabled or reduced motion stays static even when the content would overflow.
        assertEquals(1, TickerMath.displayCopies(3, contentFits = false, animate = false, measured = true))
        assertEquals(1, TickerMath.displayCopies(0, contentFits = false, animate = true, measured = true))
    }

    @Test
    fun scrollsOnlyWhenMeasuredEnabledAndOverflowing() {
        assertTrue(TickerMath.shouldScroll(measured = true, contentFits = false, enabled = true, reducedMotion = false, itemCount = 3))
        assertFalse(TickerMath.shouldScroll(measured = false, contentFits = false, enabled = true, reducedMotion = false, itemCount = 3))
        assertFalse(TickerMath.shouldScroll(measured = true, contentFits = true, enabled = true, reducedMotion = false, itemCount = 3))
        assertFalse(TickerMath.shouldScroll(measured = true, contentFits = false, enabled = false, reducedMotion = false, itemCount = 3))
        assertFalse(TickerMath.shouldScroll(measured = true, contentFits = false, enabled = true, reducedMotion = true, itemCount = 3))
        assertFalse(TickerMath.shouldScroll(measured = true, contentFits = false, enabled = true, reducedMotion = false, itemCount = 1))
        assertFalse(TickerMath.shouldScroll(measured = true, contentFits = false, enabled = true, reducedMotion = false, itemCount = 0))
    }

    @Test
    fun entryIndexesMapToTheRightCopyAndItem() {
        val input = listOf("a", "b", "c")
        val repeated = TickerMath.repeat(input, 3)
        assertEquals(listOf("a", "b", "c", "a", "b", "c", "a", "b", "c"), repeated)
        assertEquals(repeated.indices.map { TickerMath.itemIndexOf(it, input.size) }, listOf(0, 1, 2, 0, 1, 2, 0, 1, 2))
        assertEquals(repeated.indices.map { TickerMath.copyIndexOf(it, input.size) }, listOf(0, 0, 0, 1, 1, 1, 2, 2, 2))
        assertEquals(repeated, repeated.indices.map { input[TickerMath.itemIndexOf(it, input.size)] })
        assertEquals(0, TickerMath.itemIndexOf(4, 0))
        assertEquals(0, TickerMath.copyIndexOf(4, 0))
    }

    @Test
    fun repeatKeepsOrder() {
        val input = listOf("a", "b", "c")
        assertEquals(listOf("a", "b", "c", "a", "b", "c"), TickerMath.repeat(input, 2))
        // One copy is still the same list, so assert the content rather than identity.
        assertEquals(listOf("a", "b", "c"), TickerMath.repeat(input, 1).toList())
        assertEquals(emptyList<String>(), TickerMath.repeat(emptyList<String>(), 3))
    }

    @Test
    fun reducedMotionIsTheZeroDurationScale() {
        assertTrue(TickerMath.isReducedMotion(0f))
        assertFalse(TickerMath.isReducedMotion(0.5f))
        assertFalse(TickerMath.isReducedMotion(1f))
    }
}
