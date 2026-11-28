package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.HolidayPolicy
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class IncomeCalendarTest {

    private val today = LocalDate.of(2026, 1, 15)

    private fun utc(date: String): Long =
        LocalDate.parse(date).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

    private fun quarterly(symbol: String, currency: String, amount: String, dates: List<String>) =
        DividendHistory(
            symbol = symbol,
            currency = currency,
            dividends = dates.map { DividendEvent(symbol, utc(it), BigDecimal(amount)) },
        )

    private fun history(symbol: String = "KO", currency: String = "USD") = quarterly(
        symbol,
        currency,
        "0.5",
        listOf("2025-03-14", "2025-06-13", "2025-09-15", "2025-12-01"),
    )

    @Test
    fun projectsTrailingTwelveMonthsOfDividends() {
        val projection = IncomeCalendar.project(
            histories = mapOf("KO" to history()),
            shares = mapOf("KO" to BigDecimal("10")),
            home = "USD",
            fx = emptyMap(),
            today = today,
        )
        assertEquals(1, projection.lines.size)
        val line = projection.lines.first()
        assertEquals(0, line.perShareTrailing.compareTo(BigDecimal("2.0")))
        assertEquals(0, line.annual!!.compareTo(BigDecimal("20.00")))
        assertEquals(0, line.monthly!!.compareTo(BigDecimal("1.67")))
        assertEquals(4, line.samples)
        assertTrue(line.hasFx)
        assertEquals(0, projection.annualTotal!!.compareTo(BigDecimal("20.00")))
        assertEquals(0, projection.monthlyTotal!!.compareTo(BigDecimal("1.67")))
        assertTrue(projection.complete)
        assertTrue(projection.missingFx.isEmpty())
    }

    @Test
    fun minorUnitDividendsAreConvertedToTheMajorCurrency() {
        val projection = IncomeCalendar.project(
            histories = mapOf("HSBA.L" to quarterly("HSBA.L", "GBp", "10", listOf("2025-05-01", "2025-08-01"))),
            shares = mapOf("HSBA.L" to BigDecimal("100")),
            home = "GBP",
            fx = emptyMap(),
            today = today,
        )
        val line = projection.lines.first()
        // 20p per share over the year = £0.20, times 100 shares = £20.
        assertEquals(0, line.perShareTrailing.compareTo(BigDecimal("0.20")))
        assertEquals(0, line.annual!!.compareTo(BigDecimal("20.00")))
        assertEquals("GBP", line.currency)
    }

    @Test
    fun missingFxRateExcludesTheHoldingAndSaysSo() {
        val projection = IncomeCalendar.project(
            histories = mapOf(
                "KO" to history(),
                "MC.PA" to quarterly("MC.PA", "EUR", "2", listOf("2025-04-01", "2025-10-01")),
            ),
            shares = mapOf("KO" to BigDecimal("10"), "MC.PA" to BigDecimal("5")),
            home = "USD",
            fx = emptyMap(),
            today = today,
        )
        assertFalse(projection.complete)
        assertEquals(listOf("EUR"), projection.missingFx)
        assertNull(projection.lines.first { it.symbol == "MC.PA" }.annual)
        // The known-currency holding still counts.
        assertEquals(0, projection.annualTotal!!.compareTo(BigDecimal("20.00")))
    }

    @Test
    fun allUnknownFxMakesTheTotalUnavailableRatherThanZero() {
        val projection = IncomeCalendar.project(
            histories = mapOf("MC.PA" to quarterly("MC.PA", "EUR", "2", listOf("2025-04-01", "2025-10-01"))),
            shares = mapOf("MC.PA" to BigDecimal("5")),
            home = "USD",
            fx = emptyMap(),
            today = today,
        )
        assertEquals(1, projection.lines.size)
        assertNull(projection.annualTotal)
        assertNull(projection.monthlyTotal)
        assertFalse(projection.complete)
        assertEquals(listOf("EUR"), projection.missingFx)
    }

    @Test
    fun holdingsWithoutHistoryOrSharesAreSkipped() {
        val projection = IncomeCalendar.project(
            histories = mapOf("KO" to history()),
            shares = mapOf("KO" to BigDecimal.ZERO, "MSFT" to BigDecimal("3")),
            home = "USD",
            fx = emptyMap(),
            today = today,
        )
        assertTrue(projection.lines.isEmpty())
        assertNull(projection.annualTotal)
        assertNull(projection.monthlyTotal)
    }

    @Test
    fun upcomingRepeatsThePastCadenceOverTheWindow() {
        val upcoming = IncomeCalendar.upcoming(
            histories = mapOf("KO" to history()),
            shares = mapOf("KO" to BigDecimal("10")),
            home = "USD",
            fx = emptyMap(),
            from = LocalDate.of(2026, 1, 16),
            months = 12,
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 3, 14),
                LocalDate.of(2026, 6, 13),
                LocalDate.of(2026, 9, 15),
                LocalDate.of(2026, 12, 1),
            ),
            upcoming.map { it.date },
        )
        assertTrue(upcoming.all { it.amount!!.compareTo(BigDecimal("5.00")) == 0 })
        assertTrue(upcoming.all { it.currency == "USD" })
    }

    @Test
    fun planEntriesFollowTheIceScheduleAndSkipPausedPlans() {
        val plan = RecurringPlan(
            id = "p1",
            symbol = "KO",
            cadence = Cadence.Monthly,
            startDate = LocalDate.of(2026, 1, 15),
            zone = ZoneId.of("UTC"),
            expectedTime = LocalTime.of(10, 0),
            amountCash = BigDecimal("100"),
            fundingCurrency = "USD",
            fractionalScale = 4,
            holidayPolicy = HolidayPolicy.NEXT,
        )
        val paused = plan.copy(id = "p2", paused = true)
        val entries = IncomeCalendar.planEntries(
            listOf(plan, paused),
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 3, 31),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 15)),
            entries.map { it.date },
        )
        assertTrue(entries.all { it.planId == "p1" })
        assertEquals(0, entries.first().amount!!.compareTo(BigDecimal("100.00")))
    }

    @Test
    fun fxRateConvertsTheIncomeIntoTheHomeCurrency() {
        val projection = IncomeCalendar.project(
            histories = mapOf("KO" to history()),
            shares = mapOf("KO" to BigDecimal("10")),
            home = "EUR",
            fx = mapOf("USDEUR" to 0.9),
            today = today,
        )
        val line = projection.lines.first()
        // $2.00 per share × 10 shares × 0.9 EUR per USD = €18.00.
        assertEquals(0, line.annual!!.compareTo(BigDecimal("18.00")))
        assertEquals(0, line.monthly!!.compareTo(BigDecimal("1.50")))
        assertTrue(line.hasFx)
        assertTrue(projection.complete)
        assertTrue(projection.missingHistory.isEmpty())
    }

    @Test
    fun missingHistoryIsReportedAndMakesTheTotalIncomplete() {
        val projection = IncomeCalendar.project(
            histories = mapOf("KO" to history()),
            shares = mapOf("KO" to BigDecimal("10"), "MSFT" to BigDecimal("3")),
            home = "USD",
            fx = emptyMap(),
            today = today,
        )
        assertFalse(projection.complete)
        assertEquals(listOf("MSFT"), projection.missingHistory)
        // The holding whose history did load still counts.
        assertEquals(0, projection.annualTotal!!.compareTo(BigDecimal("20.00")))
    }

    @Test
    fun longRunningDailyPlansFastForwardIntoTheWindow() {
        val daily = recurringPlan("daily", Cadence.Daily, LocalDate.of(2020, 1, 1))
        val monthly = recurringPlan("monthly", Cadence.Monthly, LocalDate.of(2026, 1, 15))
        val entries = IncomeCalendar.planEntries(
            listOf(daily, monthly),
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30),
        )
        val dailyEntries = entries.filter { it.planId == "daily" }
        assertEquals(30, dailyEntries.size)
        assertEquals(LocalDate.of(2026, 11, 1), dailyEntries.first().date)
        assertEquals(LocalDate.of(2026, 11, 30), dailyEntries.last().date)
        // The later plan is not truncated by the long daily one.
        assertEquals(listOf(LocalDate.of(2026, 11, 15)), entries.filter { it.planId == "monthly" }.map { it.date })
    }

    private fun recurringPlan(id: String, cadence: Cadence, start: LocalDate) = RecurringPlan(
        id = id,
        symbol = "KO",
        cadence = cadence,
        startDate = start,
        zone = ZoneId.of("UTC"),
        expectedTime = LocalTime.of(10, 0),
        amountCash = BigDecimal("100"),
        fundingCurrency = "USD",
        fractionalScale = 4,
        holidayPolicy = HolidayPolicy.NEXT,
    )

    @Test
    fun monthGridStartsOnSundayAndCoversTheMonth() {
        val grid = IncomeCalendar.monthGrid(java.time.YearMonth.of(2026, 2))
        assertEquals(0, grid.size % 7)
        // 1 Feb 2026 is a Sunday, so the first cell is the first of the month.
        assertEquals(LocalDate.of(2026, 2, 1), grid[0])
        assertEquals(28, grid.count { it != null })
    }
}
