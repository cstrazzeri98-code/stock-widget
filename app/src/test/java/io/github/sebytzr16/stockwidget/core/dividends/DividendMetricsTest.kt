package io.github.sebytzr16.stockwidget.core.dividends

import io.github.sebytzr16.stockwidget.core.tools.DividendEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

class DividendMetricsTest {

    private fun event(date: String, amount: String, symbol: String = "KO") = DividendEvent(
        symbol,
        LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        BigDecimal(amount),
    )

    /** One payment per year for [years], at [amount]. */
    private fun yearly(vararg pairs: Pair<Int, String>) =
        pairs.map { (year, amount) -> event("$year-06-01", amount) }

    private val today = LocalDate.of(2026, 1, 15)

    @Test
    fun cagrUsesFiveYearBaseAndIgnoresTheCurrentYear() {
        // 2020 paid 1.00, 2025 paid 2.00: five years of 14.87% CAGR. 2026 is not completed.
        val growth = DividendMetrics.growth(
            yearly(2020 to "1.00", 2021 to "1.10", 2022 to "1.20", 2023 to "1.30", 2024 to "1.40", 2025 to "2.00"),
            today,
        )!!
        // (2.00 / 1.00)^(1/5) - 1 = 0.1487
        assertEquals(14.87, growth.cagrPercent!!, 0.01)
        assertEquals(2020, growth.firstYear)
        assertEquals(2025, growth.lastYear)
        assertEquals(6, growth.years)
        assertEquals(5, growth.streakYears)
        assertEquals(0, growth.cuts10y)
    }

    @Test
    fun streakCountsConsecutiveYearsOfIncreases() {
        val growth = DividendMetrics.growth(
            yearly(2021 to "1.00", 2022 to "1.10", 2023 to "1.20", 2024 to "1.30", 2025 to "1.40"),
            today,
        )!!
        assertEquals(4, growth.streakYears)
        assertEquals(0, growth.cuts10y)
    }

    @Test
    fun aCutBreaksTheStreakAndIsCounted() {
        val growth = DividendMetrics.growth(
            yearly(2021 to "1.00", 2022 to "1.10", 2023 to "0.90", 2024 to "0.95", 2025 to "1.00"),
            today,
        )!!
        // 2023 was a cut, then 2024 and 2025 rises: a streak of two.
        assertEquals(2, growth.streakYears)
        assertEquals(1, growth.cuts10y)
    }

    @Test
    fun cutsAreLimitedToTheLastTenYears() {
        val cuts = listOf(2010 to "1.00", 2011 to "0.90", 2012 to "0.80", 2013 to "0.70") +
            (2014..2025).flatMap { year -> listOf(year to "0.70", year to "0.70") }
        val growth = DividendMetrics.growth(cuts.map { (y, a) -> event("$y-06-01", a) }, today)!!
        // The three cuts in 2011-2013 are older than the last ten completed years (2015-2025).
        assertEquals(0, growth.cuts10y)
    }

    @Test
    fun aSuspendedDividendEndsTheSeriesAtTheLatestCompletedYear() {
        // The last payment was 2024, so 2025 (the latest completed year) paid nothing: a cut that
        // also ends the streak instead of leaving the old 2024 rise looking current.
        val growth = DividendMetrics.growth(
            listOf(event("2021-06-01", "1.00"), event("2023-06-01", "1.20"), event("2024-06-01", "1.30")),
            today,
        )!!
        assertEquals(0, growth.streakYears) // the 2025 suspension ends any current streak
        assertEquals(2, growth.cuts10y) // 2022 and the 2025 suspension
        assertEquals(2025, growth.lastYear)
        assertNull(growth.cagrPercent) // the latest completed year paid nothing
    }

    @Test
    fun cutsWindowCoversExactlyTheLastTenYears() {
        // lastYear is 2025, so the window is 2016..2025: the 2015 cut is out, the 2016 cut is in.
        val events = listOf(
            event("2014-06-01", "3.00"),
            event("2015-06-01", "2.50"), // a cut before the window
            event("2016-06-01", "2.00"), // a cut inside the window
        ) + (2017..2025).map { event("$it-06-01", "2.00") }
        val growth = DividendMetrics.growth(events, today)!!
        assertEquals(1, growth.cuts10y)
    }

    @Test
    fun fewerThanTwoYearsHasNoGrowth() {
        assertNull(DividendMetrics.growth(listOf(event("2025-06-01", "1.00")), today))
        assertNull(DividendMetrics.growth(emptyList(), today))
    }

    @Test
    fun trailingPerShareSumsOnlyTheLastTwelveMonths() {
        val dividends = listOf(
            event("2024-12-01", "0.50"), // inside the trailing twelve months of 2026-01-15? yes: after 2025-01-15? no
            event("2025-03-01", "0.50"),
            event("2025-09-01", "0.55"),
            event("2026-02-01", "0.60"), // future payments are excluded
        )
        val trailing = DividendMetrics.trailingPerShare(dividends, today)!!
        assertEquals(0, trailing.compareTo(BigDecimal("1.05")))
    }

    @Test
    fun trailingConvertsMinorUnitsToMajor() {
        val dividends = listOf(event("2025-05-01", "10"), event("2025-11-01", "10"))
        // GBp dividends become pounds: 20p = £0.20.
        val trailing = DividendMetrics.trailingPerShareMajor(dividends, "GBp", today)!!
        assertEquals(0, trailing.compareTo(BigDecimal("0.20")))
    }

    @Test
    fun yieldOnCostIsAnnualDividendOverAverageCost() {
        // $2.00 a year on a $50 cost = 4.00%.
        val yield = DividendMetrics.yieldOnCostPercent(BigDecimal("2.00"), BigDecimal("50"))!!
        assertEquals(0, yield.compareTo(BigDecimal("4.00")))
    }

    @Test
    fun yieldOnCostIsUnknownWithoutCostOrDividend() {
        assertNull(DividendMetrics.yieldOnCostPercent(null, BigDecimal("50")))
        assertNull(DividendMetrics.yieldOnCostPercent(BigDecimal("2"), null))
        assertNull(DividendMetrics.yieldOnCostPercent(BigDecimal("2"), BigDecimal.ZERO))
        assertNull(DividendMetrics.yieldOnCostPercent(BigDecimal.ZERO, BigDecimal("50")))
    }
}
