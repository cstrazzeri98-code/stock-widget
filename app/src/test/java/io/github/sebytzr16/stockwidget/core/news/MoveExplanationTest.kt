package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveExplanationTest {

    private val now = 1_700_000_000_000L
    private fun story(time: Long, title: String = "t") =
        NewsItem(title = title, publisher = "p", link = "https://example.com/$title", time = time)
    private fun quote(price: Double, previousClose: Double?) =
        Quote("TEST", price = price, previousClose = previousClose)

    @Test
    fun thresholdIsInclusiveInEitherDirection() {
        assertTrue(MoveExplanation.isLargeMovePercent(3.0))
        assertTrue(MoveExplanation.isLargeMovePercent(-3.0))
        assertTrue(MoveExplanation.isLargeMovePercent(5.5))
        assertFalse(MoveExplanation.isLargeMovePercent(2.99))
        assertFalse(MoveExplanation.isLargeMovePercent(-2.99))
        assertFalse(MoveExplanation.isLargeMovePercent(null))
        assertFalse(MoveExplanation.isLargeMovePercent(Double.NaN))
    }

    @Test
    fun exactThreePercentMoveIsLargeDespiteFloatingPoint() {
        // 113.30 vs 110.00 is exactly 3%, but the double division lands a hair under 3.0.
        assertTrue((113.30 - 110.0) / 110.0 * 100.0 < MoveExplanation.THRESHOLD)
        assertTrue(MoveExplanation.isLargeMove(quote(113.30, 110.0)))
        assertTrue(MoveExplanation.isLargeMove(quote(106.70, 110.0)))
        assertFalse(MoveExplanation.isLargeMove(quote(113.29, 110.0)))
    }

    @Test
    fun quoteWithoutPricesHasNoLargeMove() {
        assertFalse(MoveExplanation.isLargeMove(null))
        assertFalse(MoveExplanation.isLargeMove(quote(0.0, 110.0)))
        assertFalse(MoveExplanation.isLargeMove(quote(113.30, null)))
        assertFalse(MoveExplanation.isLargeMove(quote(113.30, 0.0)))
    }

    @Test
    fun picksNewestThreeWithinTheLastDay() {
        val items = listOf(
            story(now - 1_000, "a"),
            story(now - 60_000, "b"),
            story(now - 120_000, "c"),
            story(now - 200_000, "d"),
            story(now - MoveExplanation.WINDOW_MS - 1, "old"),
            story(0L, "unknown"),
        )
        val picked = MoveExplanation.headlines(items, now)
        assertEquals(listOf("a", "b", "c"), picked.map { it.title })
    }

    @Test
    fun fewerThanThreeIsFineAndFutureItemsAreIgnored() {
        val items = listOf(story(now - 1_000, "a"), story(now + 60_000, "future"))
        assertEquals(listOf("a"), MoveExplanation.headlines(items, now).map { it.title })
        assertTrue(MoveExplanation.headlines(emptyList(), now).isEmpty())
    }
}
