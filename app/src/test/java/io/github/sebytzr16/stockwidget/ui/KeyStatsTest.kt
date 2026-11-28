package io.github.sebytzr16.stockwidget.ui

import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The merged "Key statistics" card: the quote's Today group stays first, and the rows the
 * fundamentals card already shows (volume, the 52-week highs and lows) are not listed twice.
 */
class KeyStatsTest {

    private val today = StatGroup("Today", listOf(row(StatKind.OPEN, "Open", "100.00")))
    private val year = StatGroup(
        "52 weeks",
        listOf(
            row(StatKind.YEAR_HIGH, "52-week high", "120.00"),
            row(StatKind.YEAR_LOW, "52-week low", "80.00"),
            row(StatKind.FROM_HIGH, "% from high", "−0.42%"),
        ),
    )
    private val trading = StatGroup(
        "Trading",
        listOf(
            row(StatKind.VOLUME, "Volume", "1.2M"),
            row(StatKind.VALUE_TRADED, "Value traded", "≈$120M"),
        ),
    )
    private val listing = StatGroup("Listing", listOf(row(StatKind.EXCHANGE, "Exchange", "NMS")))
    private val groups = listOf(today, year, trading, listing)

    @Test
    fun theFundamentalsRowsAreNotRepeatedAndTodayStaysFirst() {
        val stats = Fundamentals.Stats(volume = 1_200_000L, week52High = 120.0, week52Low = 80.0)
        val merged = Ui.keyStats(groups, stats)

        assertEquals(listOf("Today", "52 weeks", "Trading", "Listing"), merged.map { it.title })
        assertEquals(listOf(StatKind.OPEN), merged[0].rows.map { it.kind })
        assertEquals(listOf(StatKind.FROM_HIGH), merged[1].rows.map { it.kind })
        assertEquals(listOf(StatKind.VALUE_TRADED), merged[2].rows.map { it.kind })
        assertEquals(listOf(StatKind.EXCHANGE), merged[3].rows.map { it.kind })
    }

    @Test
    fun aRowSurvivesWhenTheFundamentalsHaveNoValueForIt() {
        // Yahoo often omits part of the statistics: an unknown volume must not hide the quote's own.
        val merged = Ui.keyStats(groups, Fundamentals.Stats(volume = null, week52High = null, week52Low = null))
        assertEquals(groups, merged)
    }

    @Test
    fun withoutFundamentalsEveryQuoteRowShows() {
        assertEquals(groups, Ui.keyStats(groups, null))
    }

    private fun row(kind: StatKind, label: String, value: String) = StatUi(label, value, kind)
}
