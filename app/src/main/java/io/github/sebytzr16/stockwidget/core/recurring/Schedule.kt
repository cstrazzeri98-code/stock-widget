package io.github.sebytzr16.stockwidget.core.recurring

import io.github.sebytzr16.stockwidget.core.ExchangeCalendar
import io.github.sebytzr16.stockwidget.core.Session
import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.HolidayPolicy
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.OccurrenceKey
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class ScheduledOccurrence(
    val key: OccurrenceKey,
    val expectedAt: Long,
    val sessionDate: LocalDate,
    val session: Session,
    val exchangeZone: ZoneId,
)

val OccurrenceKey.id: String get() = "$planId@$scheduledLocalDateTime"

/** Preserve overdue slots from the old schedule while applying changes prospectively. */
fun Ledger.updateRecurringPlan(
    plan: RecurringPlan,
    previous: RecurringPlan?,
    now: Long,
    revisionId: () -> String,
): Ledger {
    if (isReadOnly || plan == previous) return this
    val existing = plans.firstOrNull { it.id == plan.id }
    if (existing != previous || existing?.cancelledAt != null) return this
    if (existing == null) return copy(plans = plans + plan)
    val sameSchedule = existing.copy(
        paused = plan.paused, resumeAt = plan.resumeAt, cancelledAt = plan.cancelledAt,
        mode = plan.mode, estimatedFees = plan.estimatedFees, allowCloseFallback = plan.allowCloseFallback,
        fractionalScale = plan.fractionalScale, fundingCurrency = plan.fundingCurrency, market = plan.market,
    ) == plan
    val startsPause = !existing.paused && plan.paused
    if (sameSchedule && !startsPause) {
        val updated = if (existing.paused && !plan.paused) plan.copy(resumeAt = maxOf(now, plan.resumeAt ?: now))
            else plan
        return copy(plans = plans.map { if (it == existing) updated else it })
    }
    val archived = existing.copy(cancelledAt = now - 1, superseded = true)
    val id = revisionId()
    if (id.isBlank() || plans.any { it.id == id }) return this
    val instant = Instant.ofEpochMilli(now)
    val today = instant.atZone(existing.zone).toLocalDate()
    val alreadyDueToday = !sameSchedule && occurrences(existing, today, today, existing.market?.calendar())
        .any { it.expectedAt < now }
    val nextStart = if (alreadyDueToday) {
        maxOf(tomorrowStartsAt(instant, existing.zone), tomorrowStartsAt(instant, plan.zone))
    } else now
    val next = plan.copy(id = id, resumeAt = nextStart)
    return copy(plans = plans.flatMap { if (it == existing) listOf(archived, next) else listOf(it) })
        .pruneArchivedPlans(now)
}

private fun tomorrowStartsAt(now: Instant, zone: ZoneId): Long =
    now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

/** Inclusive bounds are local to the plan. A null calendar denotes a 24-hour instrument. */
fun occurrences(
    plan: RecurringPlan,
    from: LocalDate,
    through: LocalDate,
    calendar: ExchangeCalendar?,
): List<ScheduledOccurrence> {
    if (plan.paused || from > through) return emptyList()
    val first = maxOf(from, plan.startDate)
    val last = minOf(through, plan.endDate ?: through)
    if (first > last) return emptyList()

    val exchangeZone = calendar?.zone ?: plan.market?.zone ?: plan.zone
    fun expectedAt(date: LocalDate) = date.atTime(plan.expectedTime).atZone(plan.zone).toInstant()
    fun exchangeDate(at: Instant): LocalDate {
        val day = at.atZone(exchangeZone).toLocalDate()
        if (calendar == null || calendar.open < calendar.close) return day
        val previous = day.minusDays(1)
        val overnight = calendar.regularSession(previous)
        return if (overnight != null && at.toEpochMilli() in overnight) previous else day
    }
    fun tradingDay(date: LocalDate) = calendar?.isTradingDay(exchangeDate(expectedAt(date))) ?: true

    // A slot just outside the query can move into it. Look as far as the next trading day.
    var earliestSlot = first
    var latestSlot = last
    if (plan.cadence != Cadence.Daily && plan.holidayPolicy == HolidayPolicy.NEXT) {
        while (earliestSlot > plan.startDate && !tradingDay(earliestSlot.minusDays(1))) {
            earliestSlot = earliestSlot.minusDays(1)
        }
    }
    if (plan.cadence != Cadence.Daily && plan.holidayPolicy == HolidayPolicy.PREVIOUS) {
        while (latestSlot < (plan.endDate ?: LocalDate.MAX) && !tradingDay(latestSlot.plusDays(1))) {
            latestSlot = latestSlot.plusDays(1)
        }
    }

    val result = linkedMapOf<OccurrenceKey, ScheduledOccurrence>()
    var date = earliestSlot
    while (date <= latestSlot) {
        if (plan.isCadenceDate(date)) {
            var scheduledDate = date
            if (!tradingDay(date) && plan.cadence != Cadence.Daily) {
                val step = when (plan.holidayPolicy) {
                    HolidayPolicy.NEXT -> 1L
                    HolidayPolicy.PREVIOUS -> -1L
                    HolidayPolicy.SKIP -> 0L
                }
                if (step != 0L) {
                    while (scheduledDate in earliestSlot..latestSlot) {
                        if (tradingDay(scheduledDate)) break
                        scheduledDate = scheduledDate.plusDays(step)
                    }
                }
            }
            if (scheduledDate in first..last && tradingDay(scheduledDate)) {
                val instant = expectedAt(scheduledDate)
                val sessionDate = exchangeDate(instant)
                val session = calendar?.regularSession(sessionDate) ?: Session(
                    sessionDate.atStartOfDay(exchangeZone).toInstant().toEpochMilli(),
                    sessionDate.plusDays(1).atStartOfDay(exchangeZone).toInstant().toEpochMilli(),
                )
                val epochMillis = instant.toEpochMilli()
                if ((plan.resumeAt == null || epochMillis >= plan.resumeAt) &&
                    (plan.cancelledAt == null || epochMillis <= plan.cancelledAt)
                ) {
                    val key = OccurrenceKey(plan.id, scheduledDate.atTime(plan.expectedTime))
                    result.putIfAbsent(key, ScheduledOccurrence(key, epochMillis, sessionDate, session, exchangeZone))
                }
            }
        }
        if (date == latestSlot) break
        date = date.plusDays(1)
    }
    return result.values.sortedBy { it.expectedAt }
}

private fun RecurringPlan.isCadenceDate(date: LocalDate): Boolean {
    val days = date.toEpochDay() - startDate.toEpochDay()
    return when (val rule = cadence) {
        Cadence.Daily -> true
        Cadence.Weekly -> days % 7 == 0L
        Cadence.Biweekly -> days % 14 == 0L
        Cadence.Monthly -> date.dayOfMonth == minOf(startDate.dayOfMonth, YearMonth.from(date).lengthOfMonth())
        is Cadence.Custom -> days % rule.days == 0L
    }
}

fun Ledger.processedOccurrenceIds(): Set<String> = buildSet {
    occurrences.forEach { add(it.key.id) }
    transactions.mapNotNullTo(this) { it.occurrenceId }
}

/**
 * Drops finished revisions of edited plans. An archived plan is kept while it still owns an
 * overdue slot that has not been recorded or a purchase that still needs review, so hidden plans
 * cannot accumulate once their work is done and never lose the zone metadata reviews rely on.
 */
fun Ledger.pruneArchivedPlans(now: Long): Ledger {
    if (isReadOnly || plans.none { it.superseded }) return this
    val processed = processedOccurrenceIds()
    val underReview = occurrences.asSequence()
        .filter { it.status == TransactionStatus.ESTIMATED || it.status == TransactionStatus.PENDING }
        .mapTo(hashSetOf()) { it.key.planId }
    val kept = plans.filterNot { plan ->
        plan.superseded && plan.id !in underReview &&
            dueOccurrences(plan, now, plan.market?.calendar(), processed).isEmpty()
    }
    return if (kept.size == plans.size) this else copy(plans = kept)
}

fun dueOccurrences(
    plan: RecurringPlan,
    now: Long,
    calendar: ExchangeCalendar?,
    processed: Set<String>,
): List<ScheduledOccurrence> {
    val zone = plan.zone
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val resumeDate = plan.resumeAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val last = plan.cancelledAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    return occurrences(plan, resumeDate ?: plan.startDate, minOf(today, last ?: LocalDate.MAX), calendar)
        .filter { it.expectedAt <= now && it.key.id !in processed }
}
