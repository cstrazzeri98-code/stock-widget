package io.github.sebytzr16.stockwidget.core.portfolio

import io.github.sebytzr16.stockwidget.core.PricePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PortfolioReturnsTest {
    private val start = LocalDate.parse("2025-01-01")

    private fun day(days: Long, value: String?, contributions: String = "0") =
        PortfolioHistoryPoint(start.plusDays(days), value?.toBigDecimal(), contributions.toBigDecimal(), value != null)

    @Test
    fun twrCompoundsDailyGainsAfterRemovingDepositsAndAddingWithdrawals() {
        val result = PortfolioReturns.calculate(listOf(
            day(0, "100", "100"),
            day(1, "160", "150"),  // 50 invested at the open
            day(2, "124", "110"),  // 40 withdrawn at the close
        ))
        assertEquals(164.0 / 150.0 - 1.0, result.twr!!.toDouble(), 1e-12)
    }

    @Test
    fun noExternalFlowsAndOneYearLoss() {
        val result = PortfolioReturns.calculate(listOf(day(0, "100"), day(365, "80")))
        assertEquals(0, "-0.20".toBigDecimal().compareTo(result.twr))
        assertEquals(-0.20, result.xirr!!, 1e-10)
    }

    @Test
    fun openingAndClosingPositionsWithoutAChangeInPriceProduceZeroReturn() {
        val result = PortfolioReturns.calculate(listOf(
            day(0, "0"), day(1, "100", "100"), day(2, "0"), day(3, "0"),
        ))
        assertEquals(0, result.twr?.signum())
        assertEquals(0.0, result.xirr!!, 1e-10)
    }

    @Test
    fun oneDayAndNegativeValuesAreUnavailable() {
        for (history in listOf(
            listOf(day(0, "100")),
            listOf(day(0, "100"), day(1, "-5")),
        )) assertEquals(PortfolioPerformance(), PortfolioReturns.calculate(history))
    }

    @Test
    fun aMissingMiddlePriceDoesNotBlankTwrOrXirr() {
        // A since-sold holding or a missing FX rate on one past day must not hide both
        // returns; XIRR only needs the endpoints and flows, and TWR links across the gap.
        val result = PortfolioReturns.calculate(listOf(day(0, "100"), day(1, null), day(2, "120")))
        assertEquals(0, "0.20".toBigDecimal().compareTo(result.twr))
        assertNotNull(result.xirr)
    }

    @Test
    fun aLargeBuyAtALossStillProducesBothReturns() {
        val result = PortfolioReturns.calculate(listOf(
            day(0, "100"), day(365, "900", "1000"), day(455, "900", "1000"),
        ))
        assertEquals(900.0 / 1100.0 - 1, result.twr!!.toDouble(), 1e-12)
        assertNotNull(result.xirr)
    }

    @Test
    fun largeInflowsUseTheSameTimingOnBothSidesOfTheCashAmount() {
        for (closing in listOf("999.99", "1000.00", "1000.01")) {
            val result = PortfolioReturns.calculate(listOf(day(0, "100"), day(1, closing, "1000")))
            assertEquals(closing.toDouble() / 1100.0 - 1.0, result.twr!!.toDouble(), 1e-12)
        }
    }

    @Test
    fun missingCashFlowHasAReasonForBothReturns() {
        val result = PortfolioReturns.calculate(listOf(
            day(0, "100"), day(360, null).copy(netInvestmentCash = null), day(365, "200"),
        ))
        assertNull(result.twr)
        assertNull(result.xirr)
        assertEquals(PortfolioReturnIssue.MISSING_CASH_FLOWS, result.twrIssue)
        assertEquals(PortfolioReturnIssue.MISSING_CASH_FLOWS, result.xirrIssue)
    }

    @Test
    fun matchesMicrosoftExcelXirrExample() {
        // https://support.microsoft.com/en-us/excel/functions/xirr-function
        val flows = listOf(
            "2008-01-01" to "-10000",
            "2008-03-01" to "2750",
            "2008-10-30" to "4250",
            "2009-02-15" to "3250",
            "2009-04-01" to "2750",
        ).map { (date, amount) -> LocalDate.parse(date) to amount.toBigDecimal() }
        assertEquals(0.373362535, PortfolioReturns.xirr(flows)!!, 1e-8)
    }

    @Test
    fun xirrNeedsDistinctDatesAndASolution() {
        fun flow(days: Long, amount: Int) = start.plusDays(days) to amount.toBigDecimal()
        assertNull(PortfolioReturns.xirr(listOf(flow(0, -100), flow(0, 120))))
        assertNull(PortfolioReturns.xirr(listOf(flow(0, 100), flow(365, 120))))
        // -100 + 50 / (1 + r) - 100 / (1 + r)^2 has no real root.
        assertNull(PortfolioReturns.xirr(listOf(flow(0, -100), flow(365, 50), flow(730, -100))))
    }

    @Test
    fun comparisonUsesTheSameStartAndCarriesTheBenchmarkOverAWeekend() {
        fun bar(days: Long, price: Double) = PricePoint(start.plusDays(days).toEpochDay() * 86_400_000, price)
        val comparison = PortfolioComparison.normalize(
            listOf(day(0, "0"), day(1, "200", "200"), day(2, null, "200"), day(3, "240", "200")),
            listOf(bar(3, 110.0), bar(-1, 90.0), bar(1, 100.0), bar(2, Double.NaN)),
        )!!
        assertEquals(listOf(null, 0.0, null, 20.0), comparison.portfolio)
        assertEquals(listOf(null, 0.0, 0.0), comparison.benchmark.take(3))
        assertEquals(10.0, comparison.benchmark.last()!!, 1e-10)
    }

    @Test
    fun comparisonExcludesDepositsFromThePortfolioLine() {
        fun bar(days: Long, price: Double) = PricePoint(start.plusDays(days).toEpochDay() * 86_400_000, price)
        // A 100 deposit on day 1 must not look like a gain; only the day-2 5% move counts.
        val comparison = PortfolioComparison.normalize(
            listOf(day(0, "100", "100"), day(1, "200", "200"), day(2, "210", "200")),
            listOf(bar(0, 100.0), bar(1, 100.0), bar(2, 100.0)),
        )!!
        assertEquals(listOf(0.0, 0.0, 5.0), comparison.portfolio)
    }

    @Test
    fun comparisonRestartsBothLinesAfterAnUnknownShareAdjustment() {
        fun bar(days: Long, price: Double) = PricePoint(start.plusDays(days).toEpochDay() * 86_400_000, price)
        val points = listOf(
            day(0, "100"), day(1, "150").copy(netInvestmentCash = null),
            day(2, "165"), day(3, null),
        )
        val comparison = PortfolioComparison.normalize(points, listOf(bar(0, 80.0), bar(1, 100.0), bar(2, 120.0)))!!

        assertEquals(start.plusDays(1), PortfolioReturns.calculate(points).from)
        assertEquals(listOf(null, 0.0, 10.0, null), comparison.portfolio)
        assertEquals(listOf(null, 0.0), comparison.benchmark.take(2))
        assertEquals(20.0, comparison.benchmark[2]!!, 1e-12)
        assertNull(comparison.benchmark[3])
    }
}
