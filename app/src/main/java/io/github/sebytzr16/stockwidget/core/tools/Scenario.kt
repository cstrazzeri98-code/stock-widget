package io.github.sebytzr16.stockwidget.core.tools

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.pow

/**
 * A hypothetical investment plan. Money is a plain Double for charting convenience and is
 * rounded to whole cents ([Scenario.cents]) before it is shown; it is not a ledger amount.
 *
 * Compounding is monthly: the annual growth and dividend rates are converted to geometric
 * monthly rates ((1 + r)^(1/12) - 1), so twelve months of growth match the annual figure
 * exactly. Contributions are added at the end of each month. With reinvested dividends the
 * dividend is compounded with the price growth; otherwise it is collected as cash and only
 * adds to the total, it never earns growth.
 */
data class ScenarioInput(
    val label: String = "",
    val startBalance: Double = 10_000.0,
    val monthlyContribution: Double = 200.0,
    val years: Int = 20,
    val annualGrowthPercent: Double = 5.0,
    val dividendYieldPercent: Double = 2.0,
    val reinvestDividends: Boolean = true,
    val annualInflationPercent: Double = 2.0,
)

/** One month of a projection: [month] 0 is the start, [contributed] is cumulative. */
data class ScenarioPoint(
    val month: Int,
    val nominal: Double,
    val real: Double,
    val contributed: Double,
)

data class ScenarioResult(
    val input: ScenarioInput,
    val points: List<ScenarioPoint>,
    val finalNominal: Double,
    val finalReal: Double,
    /** The start balance plus every contribution. */
    val totalContributions: Double,
    /** Dividends generated over the horizon, whether taken as cash or reinvested. */
    val totalDividends: Double,
    /** Price growth only: the value left after contributions and dividends are removed. */
    val totalGrowth: Double,
)

object Scenario {

    const val MAX_YEARS = 60
    const val MAX_MONTHLY = 1_000_000_000.0
    const val MAX_BALANCE = 1_000_000_000_000.0
    const val MAX_PERCENT = 100.0
    const val MIN_PERCENT = -50.0

    /** A plan with every value pulled into a sane range; the UI edits through this. */
    fun normalize(input: ScenarioInput): ScenarioInput = ScenarioInput(
        label = input.label,
        startBalance = input.startBalance.finiteIn(0.0, MAX_BALANCE),
        monthlyContribution = input.monthlyContribution.finiteIn(0.0, MAX_MONTHLY),
        years = input.years.coerceIn(0, MAX_YEARS),
        annualGrowthPercent = input.annualGrowthPercent.finiteIn(MIN_PERCENT, MAX_PERCENT),
        dividendYieldPercent = input.dividendYieldPercent.finiteIn(0.0, MAX_PERCENT),
        reinvestDividends = input.reinvestDividends,
        annualInflationPercent = input.annualInflationPercent.finiteIn(0.0, MAX_PERCENT),
    )

    /** Projects [input] month by month. Never throws; bad numbers are normalized first. */
    fun run(input: ScenarioInput): ScenarioResult {
        val plan = normalize(input)
        val months = plan.years * 12
        val growth = plan.annualGrowthPercent / 100.0
        val dividend = plan.dividendYieldPercent / 100.0
        val inflation = plan.annualInflationPercent / 100.0
        val monthlyGrowth = monthlyRate(growth)
        val monthlyDividend = monthlyRate(dividend)
        val monthlyInflation = monthlyRate(inflation)

        var balance = plan.startBalance
        var cash = 0.0
        var dividends = 0.0
        var contributed = plan.startBalance
        val points = ArrayList<ScenarioPoint>(months + 1)
        points += ScenarioPoint(0, cents(balance), cents(balance), cents(contributed))

        repeat(months) { index ->
            val month = index + 1
            val dividendNow = balance * monthlyDividend
            dividends += dividendNow
            if (plan.reinvestDividends) {
                balance = (balance + dividendNow) * (1.0 + monthlyGrowth)
            } else {
                balance *= 1.0 + monthlyGrowth
                cash += dividendNow
            }
            balance += plan.monthlyContribution
            contributed += plan.monthlyContribution
            val total = balance + cash
            points += ScenarioPoint(
                month = month,
                nominal = cents(total),
                real = cents(deflate(total, monthlyInflation, month)),
                contributed = cents(contributed),
            )
        }

        val finalNominal = cents(balance + cash)
        return ScenarioResult(
            input = plan,
            points = points,
            finalNominal = finalNominal,
            finalReal = points.last().real,
            totalContributions = cents(contributed),
            totalDividends = cents(dividends),
            // Dividends are already counted, so they must not be counted again as growth.
            totalGrowth = cents(finalNominal - contributed - dividends),
        )
    }

    /** Low, base and high variants of [base]: half, same and 1.5× the annual growth. */
    fun spreads(base: ScenarioInput): List<ScenarioInput> = listOf(
        normalize(base.copy(annualGrowthPercent = base.annualGrowthPercent * 0.5)),
        normalize(base),
        normalize(base.copy(annualGrowthPercent = base.annualGrowthPercent * 1.5)),
    )

    /** Money rounded half-up to cents, the precision the UI shows. */
    fun cents(value: Double): Double = try {
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()
    } catch (_: NumberFormatException) {
        0.0
    }

    private fun monthlyRate(annual: Double): Double {
        if (annual <= -1.0) return 0.0
        return (1.0 + annual).pow(1.0 / 12.0) - 1.0
    }

    private fun deflate(value: Double, monthlyInflation: Double, month: Int): Double =
        value / (1.0 + monthlyInflation).pow(month)

    private fun Double.finiteIn(min: Double, max: Double): Double =
        if (isFinite()) coerceIn(min, max) else min
}
