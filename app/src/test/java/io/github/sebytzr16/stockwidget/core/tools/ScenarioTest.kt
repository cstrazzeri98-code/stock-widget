package io.github.sebytzr16.stockwidget.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScenarioTest {

    private fun plan(
        start: Double = 1_000.0,
        monthly: Double = 0.0,
        years: Int = 1,
        growth: Double = 0.0,
        dividend: Double = 0.0,
        reinvest: Boolean = true,
        inflation: Double = 0.0,
    ) = ScenarioInput(
        startBalance = start,
        monthlyContribution = monthly,
        years = years,
        annualGrowthPercent = growth,
        dividendYieldPercent = dividend,
        reinvestDividends = reinvest,
        annualInflationPercent = inflation,
    )

    @Test
    fun annualGrowthCompoundsToTheAnnualFigure() {
        val result = Scenario.run(plan(growth = 12.0))
        assertEquals(1_120.0, result.finalNominal, 1e-9)
        assertEquals(1_000.0, result.totalContributions, 1e-9)
        assertEquals(1_120.0, result.finalReal, 1e-9)
        assertEquals(0.0, result.totalDividends, 1e-9)
        assertEquals(1_000.0, result.points.first().nominal, 1e-9)
        assertEquals(13, result.points.size) // start plus twelve months
        assertEquals(120.0, result.totalGrowth, 1e-9)
    }

    @Test
    fun contributionsAreAddedEveryMonth() {
        val result = Scenario.run(plan(start = 0.0, monthly = 100.0))
        assertEquals(1_200.0, result.finalNominal, 1e-9)
        assertEquals(1_200.0, result.totalContributions, 1e-9)
        assertEquals(0.0, result.totalGrowth, 1e-9)
    }

    @Test
    fun inflationDeflatesTheRealSeries() {
        val result = Scenario.run(plan(inflation = 2.0))
        assertEquals(1_000.0, result.finalNominal, 1e-9)
        assertEquals(980.39, result.finalReal, 1e-9)
        assertTrue(result.points.all { it.real <= it.nominal })
    }

    @Test
    fun reinvestedDividendsCompoundWithTheBalance() {
        val result = Scenario.run(plan(dividend = 12.0, reinvest = true))
        assertEquals(1_120.0, result.finalNominal, 1e-9)
        assertEquals(120.0, result.totalDividends, 1e-9)
    }

    @Test
    fun paidOutDividendsDoNotCompound() {
        val result = Scenario.run(plan(dividend = 12.0, reinvest = false))
        assertEquals(1_113.87, result.finalNominal, 1e-9)
        assertEquals(113.87, result.totalDividends, 1e-9)
    }

    @Test
    fun totalGrowthExcludesDividendsSoThePartsAddUpToTheValue() {
        val result = Scenario.run(
            plan(
                start = 10_000.0,
                monthly = 200.0,
                years = 20,
                growth = 5.0,
                dividend = 2.0,
                reinvest = true,
                inflation = 2.0,
            ),
        )
        val parts = result.totalContributions + result.totalDividends + result.totalGrowth
        assertEquals(result.finalNominal, parts, 0.02)
    }

    @Test
    fun totalGrowthExcludesPaidOutDividendsToo() {
        val result = Scenario.run(plan(dividend = 12.0, reinvest = false))
        val parts = result.totalContributions + result.totalDividends + result.totalGrowth
        assertEquals(result.finalNominal, parts, 0.02)
        assertEquals(0.0, result.totalGrowth, 0.02)
    }

    @Test
    fun normalizesUnsafeInputs() {
        val result = Scenario.run(
            ScenarioInput(
                startBalance = Double.NaN,
                monthlyContribution = -5.0,
                years = 1_000,
                annualGrowthPercent = Double.POSITIVE_INFINITY,
                dividendYieldPercent = 500.0,
                annualInflationPercent = -80.0,
            ),
        )
        assertEquals(0.0, result.input.startBalance, 1e-9)
        assertEquals(0.0, result.input.monthlyContribution, 1e-9)
        assertEquals(Scenario.MAX_YEARS, result.input.years)
        assertEquals(Scenario.MIN_PERCENT, result.input.annualGrowthPercent, 1e-9)
        assertEquals(Scenario.MAX_PERCENT, result.input.dividendYieldPercent, 1e-9)
        assertEquals(0.0, result.input.annualInflationPercent, 1e-9)
        assertTrue(result.finalNominal >= 0.0)
    }

    @Test
    fun spreadsScaleGrowthForLowAndHigh() {
        val spread = Scenario.spreads(ScenarioInput(annualGrowthPercent = 6.0))
        assertEquals(3, spread.size)
        assertEquals(3.0, spread[0].annualGrowthPercent, 1e-9)
        assertEquals(6.0, spread[1].annualGrowthPercent, 1e-9)
        assertEquals(9.0, spread[2].annualGrowthPercent, 1e-9)
    }

    @Test
    fun zeroHorizonHasOnlyTheStartPoint() {
        val result = Scenario.run(plan(years = 0))
        assertEquals(1, result.points.size)
        assertEquals(1_000.0, result.finalNominal, 1e-9)
        assertEquals(1_000.0, result.finalReal, 1e-9)
    }
}
