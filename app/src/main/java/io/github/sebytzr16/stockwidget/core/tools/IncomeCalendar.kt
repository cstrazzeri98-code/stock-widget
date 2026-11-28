package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** The trailing twelve months of dividends for one symbol. */
data class DividendHistory(
    val symbol: String,
    /** Yahoo quote currency; "GBp" dividends are converted to pounds. */
    val currency: String,
    val dividends: List<DividendEvent>,
)

/** One holding's estimated income, in the home currency when an FX rate is known. */
data class IncomeLine(
    val symbol: String,
    val shares: BigDecimal,
    val currency: String,
    /** Dividends per share over the trailing twelve months, in the major currency. */
    val perShareTrailing: BigDecimal,
    val annual: BigDecimal?,
    val monthly: BigDecimal?,
    val samples: Int,
    val hasFx: Boolean,
)

data class IncomeProjection(
    val homeCurrency: String,
    val lines: List<IncomeLine>,
    val annualTotal: BigDecimal?,
    val monthlyTotal: BigDecimal?,
    /** Currencies whose FX rate is missing, so their income is not in the totals. */
    val missingFx: List<String>,
    /** Holdings whose dividend history could not be loaded, so their income is not in the totals. */
    val missingHistory: List<String>,
    val complete: Boolean,
)

/** A projected dividend occurrence on the calendar; always an estimate. */
data class UpcomingDividend(
    val symbol: String,
    val date: LocalDate,
    val perShare: BigDecimal,
    val shares: BigDecimal,
    val amount: BigDecimal?,
    val currency: String,
)

/** A recurring-plan date on the calendar; provisional until the plan runs. */
data class PlanEntry(
    val planId: String,
    val symbol: String,
    val date: LocalDate,
    val amount: BigDecimal?,
    val currency: String,
)

/**
 * Estimated dividend income and calendar dates from the trailing twelve months of dividend
 * history. Everything is an estimate: the past cadence is repeated, not predicted, and the
 * amounts use today's share count and today's FX rate.
 */
object IncomeCalendar {

    fun project(
        histories: Map<String, DividendHistory>,
        shares: Map<String, BigDecimal>,
        home: String,
        fx: Map<String, Double>,
        today: LocalDate,
    ): IncomeProjection {
        val lines = ArrayList<IncomeLine>()
        val missing = LinkedHashSet<String>()
        val missingHistory = LinkedHashSet<String>()
        var annualTotal = BigDecimal.ZERO
        var complete = true
        for ((symbol, holdingShares) in shares) {
            if (holdingShares.signum() <= 0) continue
            val history = histories[symbol]
            if (history == null) {
                // A failed or skipped events request must not silently shrink the total.
                complete = false
                missingHistory += symbol
                continue
            }
            val unit = Currencies.unit(history.currency)
            val factor = BigDecimal.valueOf(unit.factor)
            val trailing = history.dividends.filter {
                val date = it.date
                !date.isAfter(today) && date.isAfter(today.minusYears(1))
            }
            if (trailing.isEmpty()) continue
            val perShare = trailing.fold(BigDecimal.ZERO) { sum, event ->
                sum + event.amountPerShare.multiply(factor)
            }.setScale(6, RoundingMode.HALF_UP)
            val rate = Portfolio.rate(fx, unit.major, home)
            val annual = rate?.let {
                perShare.multiply(holdingShares).multiply(BigDecimal.valueOf(it)).setScale(2, RoundingMode.HALF_UP)
            }
            if (annual == null) {
                complete = false
                missing += unit.major
            } else {
                annualTotal = annualTotal.add(annual)
            }
            lines += IncomeLine(
                symbol = symbol,
                shares = holdingShares,
                currency = unit.major,
                perShareTrailing = perShare,
                annual = annual,
                monthly = annual?.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP),
                samples = trailing.size,
                hasFx = annual != null,
            )
        }
        // A total that would only count some currencies shows as unavailable, never as zero.
        val annualKnown = lines.any { it.annual != null }
        return IncomeProjection(
            homeCurrency = home,
            lines = lines.sortedByDescending { it.annual ?: BigDecimal.ZERO },
            annualTotal = annualTotal.setScale(2, RoundingMode.HALF_UP).takeIf { annualKnown },
            monthlyTotal = annualTotal.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP).takeIf { annualKnown },
            missingFx = missing.toList(),
            missingHistory = missingHistory.toList(),
            complete = complete,
        )
    }

    /**
     * Repeats each symbol's dividend months over the next [months] months: the average amount
     * per share of the same month a year earlier, on that month's latest day used before.
     * Months without a dividend in the trailing year produce no occurrence.
     */
    fun upcoming(
        histories: Map<String, DividendHistory>,
        shares: Map<String, BigDecimal>,
        home: String,
        fx: Map<String, Double>,
        from: LocalDate,
        months: Int = 12,
    ): List<UpcomingDividend> {
        val windowEnd = from.plusMonths(months.toLong()).minusDays(1)
        val out = ArrayList<UpcomingDividend>()
        for ((symbol, holdingShares) in shares) {
            if (holdingShares.signum() <= 0) continue
            val history = histories[symbol] ?: continue
            val unit = Currencies.unit(history.currency)
            val factor = BigDecimal.valueOf(unit.factor)
            val rate = Portfolio.rate(fx, unit.major, home)?.let { BigDecimal.valueOf(it) }
            val trailing = history.dividends.filter {
                !it.date.isAfter(from) && it.date.isAfter(from.minusYears(1))
            }
            if (trailing.isEmpty()) continue
            // One occurrence per calendar month, at the latest day the symbol paid that month.
            val byMonth = trailing.groupBy { it.date.month }
            for ((month, events) in byMonth) {
                val average = events.fold(BigDecimal.ZERO) { sum, event ->
                    sum + event.amountPerShare.multiply(factor)
                }.divide(BigDecimal.valueOf(events.size.toLong()), 6, RoundingMode.HALF_UP)
                val day = events.maxOf { it.date.dayOfMonth }
                var date = dateIn(from.year, month, day)
                while (date.isBefore(from)) date = dateIn(date.year + 1, month, day)
                if (date.isAfter(windowEnd)) continue
                val amount = rate?.let {
                    average.multiply(holdingShares).multiply(it).setScale(2, RoundingMode.HALF_UP)
                }
                out += UpcomingDividend(symbol, date, average, holdingShares, amount, home)
            }
        }
        return out.sortedBy { it.date }
    }

    /** Recurring-plan dates in [from]..[through]; a provisional schedule, not executed. */
    fun planEntries(plans: List<RecurringPlan>, from: LocalDate, through: LocalDate): List<PlanEntry> {
        val out = ArrayList<PlanEntry>()
        for (plan in plans) {
            if (plan.paused) continue
            // Jump straight to the requested window instead of walking years of history.
            var date = firstOnOrAfter(plan.startDate, plan.cadence, from)
            var count = 0
            while (date <= through && count < MAX_PLAN_ENTRIES) {
                val end = plan.endDate
                if (end != null && date > end) break
                out += PlanEntry(
                    planId = plan.id,
                    symbol = plan.symbol,
                    date = date,
                    amount = plan.amountCash?.setScale(2, RoundingMode.HALF_UP),
                    currency = plan.fundingCurrency,
                )
                count++
                date = next(date, plan.cadence)
            }
        }
        return out.sortedBy { it.date }
    }

    /** The [month] grid as whole weeks, Sunday first; null cells fall outside the month. */
    fun monthGrid(month: YearMonth): List<LocalDate?> {
        val first = month.atDay(1)
        val leading = first.dayOfWeek.value % 7 // Monday=1..Sunday=7 -> Sunday first
        val cells = ArrayList<LocalDate?>()
        repeat(leading) { cells += null }
        for (day in 1..month.lengthOfMonth()) cells += month.atDay(day)
        while (cells.size % 7 != 0) cells += null
        return cells
    }

    private fun dateIn(year: Int, month: Month, day: Int): LocalDate {
        val length = YearMonth.of(year, month).lengthOfMonth()
        return LocalDate.of(year, month, day.coerceIn(1, length))
    }

    /** The first occurrence of [cadence] on or after [from], jumped to without a long walk. */
    private fun firstOnOrAfter(start: LocalDate, cadence: Cadence, from: LocalDate): LocalDate {
        if (!start.isBefore(from)) return start
        var date = when (cadence) {
            Cadence.Daily -> start.plusDays(ChronoUnit.DAYS.between(start, from))
            Cadence.Weekly -> start.plusWeeks(ChronoUnit.WEEKS.between(start, from))
            Cadence.Biweekly -> start.plusWeeks(ChronoUnit.WEEKS.between(start, from) / 2 * 2)
            Cadence.Monthly -> start.plusMonths(ChronoUnit.MONTHS.between(start, from))
            is Cadence.Custom -> start.plusDays(ChronoUnit.DAYS.between(start, from) / cadence.days * cadence.days)
        }
        // Month clamping (31 Jan -> 28 Feb) can leave the jump one step short.
        while (date.isBefore(from)) date = next(date, cadence)
        return date
    }

    private fun next(date: LocalDate, cadence: Cadence): LocalDate = when (cadence) {
        Cadence.Daily -> date.plusDays(1)
        Cadence.Weekly -> date.plusWeeks(1)
        Cadence.Biweekly -> date.plusWeeks(2)
        Cadence.Monthly -> date.plusMonths(1)
        is Cadence.Custom -> date.plusDays(cadence.days.toLong())
    }

    /** Per plan, so one long-running daily plan cannot truncate the plans after it. */
    private const val MAX_PLAN_ENTRIES = 1_000
}
