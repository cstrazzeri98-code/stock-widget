package io.github.sebytzr16.stockwidget.core.dividends

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.tools.DividendEvent
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Dividend growth derived from the cash dividend history: the five-year compound annual growth
 * rate, the current streak of yearly increases and how many cuts happened in the last ten years.
 * Amounts are per share in the quote's major currency; a year without a payment counts as zero,
 * so a suspended dividend reads as a cut instead of quietly disappearing.
 */
data class DividendGrowth(
    /** Percent per year, or null when there is no full five-year base to compare with. */
    val cagrPercent: Double?,
    /** Consecutive completed years, ending at the latest one, whose total rose. */
    val streakYears: Int,
    /** Year-over-year declines across the last ten completed years. */
    val cuts10y: Int,
    /** Completed years that paid a dividend. */
    val years: Int,
    val firstYear: Int,
    val lastYear: Int,
)

object DividendMetrics {

    /** Minimum number of yearly totals before any growth figure is meaningful. */
    const val MIN_YEARS = 2

    private val HUNDRED = BigDecimal.valueOf(100)
    private const val CAGR_YEARS = 5
    /** Completed years of year-over-year changes counted for [DividendGrowth.cuts10y]. */
    private const val CUT_YEARS = 10

    /** Cash paid per share over the trailing twelve months, in the currency of [dividends]. */
    fun trailingPerShare(dividends: List<DividendEvent>, today: LocalDate): BigDecimal? {
        val trailing = dividends.filter { !it.date.isAfter(today) && it.date.isAfter(today.minusYears(1)) }
        if (trailing.isEmpty()) return null
        return trailing.fold(BigDecimal.ZERO) { sum, event -> sum + event.amountPerShare }
            .takeIf { it.signum() > 0 }
    }

    /** Cash paid per share over the trailing twelve months, converted to the major currency. */
    fun trailingPerShareMajor(dividends: List<DividendEvent>, currency: String, today: LocalDate): BigDecimal? {
        val factor = BigDecimal.valueOf(Currencies.unit(currency).factor)
        return trailingPerShare(dividends, today)?.multiply(factor)?.takeIf { it.signum() > 0 }
    }

    /**
     * Annual dividend per share divided by the average cost per share, as a percentage. Both
     * figures must use the same currency units. Null when the cost is unknown or zero.
     */
    fun yieldOnCostPercent(annualPerShare: BigDecimal?, averageCostPerShare: BigDecimal?): BigDecimal? {
        val annual = annualPerShare?.takeIf { it.signum() > 0 } ?: return null
        val cost = averageCostPerShare?.takeIf { it.signum() > 0 } ?: return null
        return annual.multiply(HUNDRED).divide(cost, 2, RoundingMode.HALF_UP)
    }

    /**
     * Yearly totals from completed years only, because the current year is still being paid and
     * would read as a cut every January. Null when fewer than [MIN_YEARS] years carry a payment.
     */
    fun growth(dividends: List<DividendEvent>, today: LocalDate): DividendGrowth? {
        val completedYear = today.year - 1
        val paid = dividends.filter { it.date.year <= completedYear }
        if (paid.isEmpty()) return null
        val byYear = paid.groupBy { it.date.year }
            .mapValues { (_, events) -> events.fold(BigDecimal.ZERO) { sum, event -> sum + event.amountPerShare } }
        val firstYear = byYear.keys.min()
        if (byYear.size < MIN_YEARS) return null
        // The series runs through the latest completed year even after payments stop, so a
        // suspended dividend shows as a cut instead of the streak ending on an old payment.
        val lastYear = completedYear
        // A year without a payment inside the range is a suspended dividend, i.e. a total of zero.
        val totals = (firstYear..lastYear).map { byYear[it] ?: BigDecimal.ZERO }

        var streak = 0
        var index = totals.lastIndex
        while (index > 0 && totals[index].compareTo(totals[index - 1]) > 0) {
            streak++
            index--
        }

        // Ten completed years of year-over-year changes: lastYear-9 .. lastYear inclusive.
        var cuts = 0
        val earliestCutYear = lastYear - (CUT_YEARS - 1)
        for (i in 1 until totals.size) {
            val year = firstYear + i
            if (year >= earliestCutYear && totals[i].compareTo(totals[i - 1]) < 0) cuts++
        }

        val baseYear = lastYear - CAGR_YEARS
        val latest = totals.last()
        val base = byYear[baseYear]
        val cagr = if (base != null && base.signum() > 0 && latest.signum() > 0) {
            val ratio = latest.divide(base, 10, RoundingMode.HALF_UP).toDouble()
            (Math.pow(ratio, 1.0 / CAGR_YEARS) - 1.0) * 100.0
        } else null

        return DividendGrowth(
            cagrPercent = cagr,
            streakYears = streak,
            cuts10y = cuts,
            years = byYear.size,
            firstYear = firstYear,
            lastYear = lastYear,
        )
    }
}
