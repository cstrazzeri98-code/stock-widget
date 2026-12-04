package io.github.sebytzr16.stockwidget.core.news

import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveExplanationTest {

    private val now = 1_700_000_000_000L
    private val amd = Quote("AMD.TO", name = "Advanced Micro Devices, Inc.")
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
        val picked = MoveExplanation.headlines(items.map { it.copy(summary = "AMD") }, now, amd)
        assertEquals(listOf("a", "b", "c"), picked.map { it.title })
    }

    @Test
    fun fewerThanThreeIsFineAndFutureItemsAreIgnored() {
        val items = listOf(story(now - 1_000, "a"), story(now + 60_000, "future"))
            .map { it.copy(summary = "AMD") }
        assertEquals(listOf("a"), MoveExplanation.headlines(items, now, amd).map { it.title })
        assertTrue(MoveExplanation.headlines(emptyList(), now, amd).isEmpty())
    }

    @Test
    fun filtersUnrelatedStoriesBeforeApplyingLimit() {
        val unrelated = listOf(
            story(now - 1, "Nvidia rallies").copy(relatedSymbols = listOf("AMD.TO")),
            story(now - 2, "AMDX reports earnings"),
            story(now - 3, "Semiconductor stocks fall"),
        )
        val relevant = listOf(
            story(now - 4, "AMD.TO rises after earnings"),
            story(now - 5, "Chip stocks in focus").copy(summary = "Advanced Micro Devices raised its outlook."),
        )
        assertEquals(relevant, MoveExplanation.headlines(unrelated + relevant, now, amd))
        assertTrue(MoveExplanation.headlines(unrelated, now, amd).isEmpty())
    }

    @Test
    fun matchesProviderShortNameWithoutTheTickerOrLongName() {
        val quote = Quote("XYZ", name = "Example Industrial Holdings Inc.", shortName = "Example Engines")
        val headline = story(now - 1, "example engines raises its outlook")
        assertEquals(listOf(headline), MoveExplanation.headlines(listOf(headline), now, quote))
    }

    @Test
    fun ambiguousTickerRequiresUppercaseOrExplicitNotation() {
        val quote = Quote("CAT", name = "Caterpillar Inc.")
        val unrelated = story(now - 1, "A cat rescued from a tree")
        val related = listOf("CAT rallies", "NYSE:cat rises", "\$cat dips", "caterpillar raises its outlook")
            .mapIndexed { index, title -> story(now - 2L - index, title) }
        for (headline in related) {
            assertEquals(listOf(headline), MoveExplanation.headlines(listOf(unrelated, headline), now, quote))
        }
    }
}
