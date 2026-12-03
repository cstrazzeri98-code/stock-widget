package io.github.sebytzr16.stockwidget.core.alerts

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RefreshSchedule
import io.github.sebytzr16.stockwidget.core.MarketHours
import io.github.sebytzr16.stockwidget.core.MarketPhase
import io.github.sebytzr16.stockwidget.core.eventCalendarDate
import io.github.sebytzr16.stockwidget.core.exchangeZone
import kotlin.math.abs

/** The pure result of one alert pass: what fired, the new alert state and what is waiting. */
data class AlertEvaluation(
    val hits: List<AlertHit>,
    /** The alert list with firing/re-arm state applied; alerts that did not change are unchanged. */
    val updated: List<PriceAlert>,
    /** Enabled alerts skipped because their quote is missing or stale ("waiting for fresh price"). */
    val waiting: Set<Long>,
)

/**
 * Evaluates price alerts without Android or I/O, so every rule (crossings, re-arming, stale
 * data, period moves and reminders) is covered by plain JVM tests.
 *
 * Price crossings fire once per crossing. They re-arm only after the price moves back past the
 * threshold by [REARM_MARGIN]. Price moves and 52-week extremes are deduplicated by trading
 * day. [evaluate] reports alerts with stale or missing quotes in [AlertEvaluation.waiting].
 * [evaluateDateReminders] uses the cached price and deduplicates by event date.
 */
object AlertEngine {

    /** How far past the threshold the price must return before a price alert re-arms (0.5%). */
    const val REARM_MARGIN = 0.005

    /**
     * How much older than the requested window a base close may be (weekends, holidays, a
     * closed week). A sparse or halted series must not measure a much longer move.
     */
    const val PERIOD_BASE_TOLERANCE_DAYS = 7

    private const val DAY_MS = 86_400_000L

    fun evaluate(
        alerts: List<PriceAlert>,
        quotes: Map<String, Quote>,
        dailyCloses: Map<String, List<PricePoint>> = emptyMap(),
        now: Long = System.currentTimeMillis(),
        refreshMinutes: Int = 30,
    ): AlertEvaluation {
        val hits = ArrayList<AlertHit>()
        val waiting = LinkedHashSet<Long>()
        val updated = alerts.map { alert ->
            if (!alert.enabled) return@map alert
            val quote = quotes[alert.symbol]
            if (quote == null || !hasFreshTrade(quote, now, refreshMinutes)) {
                // Never fire on a stale price: the user would see an old crossing as news.
                waiting += alert.id
                return@map alert
            }
            val outcome = evaluateOne(alert, quote, dailyCloses[alert.symbol].orEmpty(), now)
            if (outcome.hit) hits += AlertHit(alert, quote, outcome.percent)
            outcome.alert
        }
        return AlertEvaluation(hits, updated, waiting)
    }

    internal fun hasFreshTrade(q: Quote, now: Long, refreshMinutes: Int): Boolean {
        val phase = MarketHours.status(q, now).phase
        val maxAge = if (phase == MarketPhase.OPEN || phase == MarketPhase.ALWAYS) {
            RefreshSchedule.freshnessMinutes(refreshMinutes) * 60_000L
        } else {
            4 * DAY_MS
        }
        return q.hasPrice && q.fetchedAt > 0L && q.marketTime > 0L &&
            now - q.fetchedAt in 0..maxAge && now - q.marketTime in 0..maxAge
    }

    /** The exchange-local date of the quote, e.g. "2026-10-26". */
    fun localDay(q: Quote): String =
        eventCalendarDate(q.marketTime.takeIf { it > 0L } ?: q.fetchedAt, exchangeZone(q)).toString()

    private class Outcome(val alert: PriceAlert, val hit: Boolean, val percent: Double? = null)

    private fun evaluateOne(alert: PriceAlert, q: Quote, closes: List<PricePoint>, now: Long): Outcome =
        when (alert.kind) {
            AlertKind.ABOVE -> crossing(alert, q.price, above = true, now = now)
            AlertKind.BELOW -> crossing(alert, q.price, above = false, now = now)
            AlertKind.MOVE -> daily(alert, q, q.changePercent, now)
            AlertKind.PCT_PERIOD -> daily(alert, q, periodPercent(closes, q, alert.periodDays), now)
            AlertKind.HIGH_52W -> newExtreme(alert, q, high = true, now)
            AlertKind.LOW_52W -> newExtreme(alert, q, high = false, now)
            AlertKind.EARNINGS -> reminder(alert, q.earningsDate, q, now)
            AlertKind.DIVIDEND -> reminder(alert, q.dividendDate, q, now)
        }

    /**
     * Date-only reminders (earnings, dividends) evaluated independently of the price: they run
     * even when the market is closed and the cached price is stale. Only enabled reminder
     * alerts are considered; their dates come from the quote as filled by the repository.
     */
    fun evaluateDateReminders(
        alerts: List<PriceAlert>,
        quotes: Map<String, Quote>,
        now: Long = System.currentTimeMillis(),
    ): AlertEvaluation {
        val hits = ArrayList<AlertHit>()
        val waiting = LinkedHashSet<Long>()
        val updated = alerts.map { alert ->
            if (!alert.enabled || (alert.kind != AlertKind.EARNINGS && alert.kind != AlertKind.DIVIDEND)) {
                return@map alert
            }
            val quote = quotes[alert.symbol]
            if (quote == null || !quote.hasPrice) {
                // The notification quotes the price, so a reminder waits for any cached price
                // rather than showing an unavailable "0".
                waiting += alert.id
                return@map alert
            }
            val outcome = evaluateOne(alert, quote, emptyList(), now)
            if (outcome.hit) hits += AlertHit(alert, quote)
            outcome.alert
        }
        return AlertEvaluation(hits, updated, waiting)
    }

    /** Prefer the previous response's rolling extreme, which can fall as old sessions expire. */
    private fun newExtreme(alert: PriceAlert, q: Quote, high: Boolean, now: Long): Outcome {
        val prior = (if (high) q.yearHighPrior else q.yearLowPrior)?.takeIf { it.isFinite() && it > 0.0 }
        val rolling = (if (high) q.yearHigh else q.yearLow)?.takeIf { it.isFinite() && it > 0.0 }
        val baseline = prior ?: alert.baseline
        val next = alert.copy(baseline = rolling ?: baseline)
        if (baseline == null || !baseline.isFinite() || baseline <= 0.0) return Outcome(next, false)
        val broken = if (high) q.price > baseline else q.price < baseline
        if (!broken) return Outcome(next, false)
        val day = localDay(q)
        if (alert.lastFiredDay?.let { it >= day } == true) return Outcome(next, false)
        val updated = next.copy(baseline = rolling ?: q.price, lastFiredDay = day, lastFiredAt = now)
        return Outcome(updated, true, q.price)
    }

    private fun crossing(alert: PriceAlert, price: Double, above: Boolean, now: Long): Outcome {
        if (above) {
            if (alert.armed && price >= alert.value) {
                return Outcome(alert.copy(armed = false, lastFiredAt = now), true)
            }
            if (!alert.armed && price <= alert.value * (1.0 - REARM_MARGIN)) {
                return Outcome(alert.copy(armed = true), false)
            }
        } else {
            if (alert.armed && price <= alert.value) {
                return Outcome(alert.copy(armed = false, lastFiredAt = now), true)
            }
            if (!alert.armed && price >= alert.value * (1.0 + REARM_MARGIN)) {
                return Outcome(alert.copy(armed = true), false)
            }
        }
        return Outcome(alert, false)
    }

    /** A kind that fires at most once per exchange-local day. */
    private fun daily(alert: PriceAlert, q: Quote, measure: Double?, now: Long): Outcome {
        val day = localDay(q)
        if (measure == null || measure.isNaN() || alert.lastFiredDay == day) return Outcome(alert, false)
        if (abs(measure) < alert.value) return Outcome(alert, false)
        return Outcome(alert.copy(lastFiredDay = day, lastFiredAt = now), true, measure)
    }

    /** Fires once per event date within the alert's lead time. */
    private fun reminder(alert: PriceAlert, date: Long?, q: Quote, now: Long): Outcome {
        if (date == null || date <= 0L || alert.periodDays <= 0) return Outcome(alert, false)
        val zone = exchangeZone(q)
        val today = eventCalendarDate(now, zone)
        val event = eventCalendarDate(date, zone)
        if (today < event.minusDays(alert.periodDays.toLong()) || today >= event) return Outcome(alert, false)
        val eventDay = event.toEpochDay()
        if (eventDay in alert.remindedEventDays) return Outcome(alert, false)
        val migrated = migrateReminder(alert, q)
        if (migrated != alert) return Outcome(migrated, false)
        return Outcome(alert.copy(
            lastFiredAt = now,
            lastFiredDay = localDay(q),
            remindedEventDays = alert.remindedEventDays.filter { it >= today.toEpochDay() }.toSet() + eventDay,
        ), true)
    }

    /**
     * Absolute percent move from the close [days] days before the latest close. Gaps (weekends,
     * holidays, missing bars) use the closest earlier close, up to [PERIOD_BASE_TOLERANCE_DAYS]
     * later than the window; not enough history returns null.
     */
    fun periodPercent(closes: List<PricePoint>, q: Quote, days: Int): Double? {
        if (days <= 0) return null
        val sorted = closes.filter { it.price.isFinite() && it.price > 0.0 }.sortedBy { it.time }
        if (sorted.size < 2) return null
        val zone = exchangeZone(q)
        val lastBar = sorted.last()
        val latest = if (q.hasPrice && q.marketTime > lastBar.time) PricePoint(q.marketTime, q.price) else lastBar
        val latestDay = eventCalendarDate(latest.time, zone)
        val cutoff = latestDay.minusDays(days.toLong())
        val base = sorted.lastOrNull { eventCalendarDate(it.time, zone) <= cutoff } ?: return null
        if (eventCalendarDate(base.time, zone) < cutoff.minusDays(PERIOD_BASE_TOLERANCE_DAYS.toLong())) return null
        return (latest.price - base.price) / base.price * 100.0
    }
}

/** Commit only alerts that still have the same instance and state as the evaluated snapshot. */
internal fun commitAlertEvaluation(
    current: List<PriceAlert>,
    evaluated: List<PriceAlert>,
    result: AlertEvaluation,
): AlertEvaluation {
    val before = evaluated.associateBy { it.id }
    val proposed = result.updated.associateBy { it.id }
    val committed = HashSet<Long>()
    val updated = current.map { alert ->
        val next = proposed[alert.id]
        if (alert.enabled && alert === before[alert.id] && next != null && next != alert) {
            committed += alert.id
            next
        } else {
            alert
        }
    }
    return AlertEvaluation(result.hits.filter { it.alert.id in committed }, updated, emptySet())
}

/** Older settings record when the reminder fired. Resolve its event against the cached schedule. */
internal fun migrateReminder(alert: PriceAlert, quote: Quote?): PriceAlert {
    if (quote == null || alert.lastFiredAt <= 0 || alert.periodDays <= 0 || alert.remindedEventDays.isNotEmpty()) return alert
    val date = when (alert.kind) {
        AlertKind.EARNINGS -> quote.earningsDate
        AlertKind.DIVIDEND -> quote.dividendDate
        else -> null
    }?.takeIf { it > 0 } ?: return alert
    val zone = exchangeZone(quote)
    val event = eventCalendarDate(date, zone)
    val fired = eventCalendarDate(alert.lastFiredAt, zone)
    return if (fired >= event.minusDays(alert.periodDays.toLong()) && fired < event) {
        alert.copy(remindedEventDays = setOf(event.toEpochDay()))
    } else {
        alert
    }
}
