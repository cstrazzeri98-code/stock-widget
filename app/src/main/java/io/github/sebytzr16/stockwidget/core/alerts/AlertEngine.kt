package io.github.sebytzr16.stockwidget.core.alerts

import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.PORTFOLIO_SYMBOL
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RefreshSchedule
import io.github.sebytzr16.stockwidget.core.MarketHours
import io.github.sebytzr16.stockwidget.core.MarketPhase
import io.github.sebytzr16.stockwidget.core.eventCalendarDate
import io.github.sebytzr16.stockwidget.core.chart.ChartIndicators
import io.github.sebytzr16.stockwidget.core.exchangeZone
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.pow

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

    /** A ladder alert stays quiet for this long after it fires (five minutes). */
    const val LADDER_QUIET_MS = 5 * 60_000L

    /** The most levels a single ladder alert may contain. */
    const val LADDER_MAX_LEVELS = 2000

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
            // The portfolio kinds are evaluated as a whole by [evaluatePortfolio].
            if (alert.kind.isPortfolio) return@map alert
            val quote = quotes[alert.symbol]
            if (quote == null || !hasFreshTrade(quote, now, refreshMinutes)) {
                // Never fire on a stale price: the user would see an old crossing as news.
                waiting += alert.id
                return@map alert
            }
            val outcome = evaluateOne(alert, quote, dailyCloses[alert.symbol].orEmpty(), now)
            if (outcome.hit) {
                hits += AlertHit(alert, quote, outcome.percent, outcome.level, volumeRatio = outcome.volumeRatio)
                // A fire-once alert disables itself once it has triggered.
                if (alert.fireOnce) outcome.alert.copy(enabled = false, armed = false) else outcome.alert
            } else {
                outcome.alert
            }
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

    private class Outcome(
        val alert: PriceAlert,
        val hit: Boolean,
        val percent: Double? = null,
        val level: Double? = null,
        val volumeRatio: Double? = null,
    )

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
            AlertKind.LADDER -> ladder(alert, q.price, q.marketTime, now)
            AlertKind.VOLUME_SPIKE -> volumeSpike(alert, q, now)
            AlertKind.RSI_ABOVE, AlertKind.RSI_BELOW, AlertKind.MACD_BULLISH, AlertKind.MACD_BEARISH,
            AlertKind.SMA_ABOVE, AlertKind.SMA_BELOW -> indicator(alert, q, closes, now)
            // Portfolio kinds need the whole portfolio, not one quote; see [evaluatePortfolio].
            AlertKind.PORTFOLIO_ABOVE, AlertKind.PORTFOLIO_BELOW, AlertKind.PORTFOLIO_MOVE -> Outcome(alert, false)
        }

    /**
     * Daily closes the indicator alerts may use. While the exchange-local day is still being
     * traded (or never closes, like crypto) the last bar is provisional and is dropped, so a
     * crossing is judged on completed daily closes only and cannot flap with the live price.
     */
    internal fun completedCloses(closes: List<PricePoint>, q: Quote, now: Long): List<Double> {
        val sorted = closes.filter { it.price.isFinite() && it.price > 0.0 }.sortedBy { it.time }
        val phase = MarketHours.status(q, now).phase
        if (sorted.isEmpty() || (phase != MarketPhase.OPEN && phase != MarketPhase.ALWAYS)) {
            return sorted.map { it.price }
        }
        val zone = exchangeZone(q)
        val today = eventCalendarDate(now, zone)
        val last = sorted.last()
        val trimmed = if (eventCalendarDate(last.time, zone) >= today) sorted.dropLast(1) else sorted
        return trimmed.map { it.price }
    }

    /**
     * The side of an indicator kind on the latest of [closes]: 1 above its reference, -1 at or
     * below it, null when there is too little history. RSI(14) compares with `alert.value`,
     * MACD(12,26,9) its line with its signal, SMA the close with the `alert.value`-day average.
     */
    internal fun indicatorSide(kind: AlertKind, level: Double, closes: List<Double>): Int? {
        val reference: Pair<Double, Double> = when (kind) {
            AlertKind.RSI_ABOVE, AlertKind.RSI_BELOW -> {
                val rsi = ChartIndicators.rsi(closes).lastOrNull() ?: return null
                rsi to level
            }
            AlertKind.MACD_BULLISH, AlertKind.MACD_BEARISH -> {
                val macd = ChartIndicators.macd(closes).lastOrNull() ?: return null
                val signal = macd.signal ?: return null
                macd.line to signal
            }
            AlertKind.SMA_ABOVE, AlertKind.SMA_BELOW -> {
                val n = level.toInt()
                if (!level.isFinite() || n <= 0 || closes.size < n) return null
                closes.last() to closes.takeLast(n).average()
            }
            else -> return null
        }
        if (!reference.first.isFinite() || !reference.second.isFinite()) return null
        return if (reference.first > reference.second) 1 else -1
    }

    /**
     * Fires once per crossing: the side is stored on the alert, the first sight only seeds it,
     * and the alert fires when the side flips in the direction the kind watches.
     */
    private fun indicator(alert: PriceAlert, q: Quote, closes: List<PricePoint>, now: Long): Outcome {
        val side = indicatorSide(alert.kind, alert.value, completedCloses(closes, q, now))
            ?: return Outcome(alert, false)
        val tracked = if (alert.indicatorSide == side) alert else alert.copy(indicatorSide = side)
        val up = alert.kind == AlertKind.RSI_ABOVE || alert.kind == AlertKind.MACD_BULLISH || alert.kind == AlertKind.SMA_ABOVE
        val crossed = alert.indicatorSide != 0 && alert.indicatorSide != side && (side == 1) == up
        if (!crossed) return Outcome(tracked, false)
        return Outcome(tracked.copy(lastFiredAt = now, lastFiredDay = localDay(q)), true)
    }

    /**
     * Fires when today's [Quote.volume] is at least `value × [Quote.averageVolume]`, at most
     * once per exchange-local trading day. Missing volume or average volume never fires, so an
     * unavailable figure is never treated as a spike.
     */
    private fun volumeSpike(alert: PriceAlert, q: Quote, now: Long): Outcome {
        val volume = q.volume
        val average = q.averageVolume
        if (volume == null || average == null || volume <= 0L || average <= 0L) return Outcome(alert, false)
        if (!alert.value.isFinite() || alert.value <= 0.0) return Outcome(alert, false)
        val zone = exchangeZone(q)
        val day = localDay(q)
        // The volume sample must belong to today's exchange-local session. A stale quote kept
        // fresh by the closed-market window (e.g. Friday's tape on Sunday) must not fire.
        if (day != eventCalendarDate(now, zone).toString()) return Outcome(alert, false)
        if (alert.lastFiredDay == day) return Outcome(alert, false)
        val ratio = volume.toDouble() / average.toDouble()
        if (ratio < alert.value) return Outcome(alert, false)
        return Outcome(alert.copy(lastFiredDay = day, lastFiredAt = now), true, volumeRatio = ratio)
    }

    /**
     * Evaluates the whole-portfolio alerts against the current total value and its daily move,
     * both in the home currency. [value] and [changePercent] are null when unknown, and an
     * unknown figure never fires. Value crossings re-arm like price crossings ([REARM_MARGIN]);
     * the daily move fires at most once per market session.
     */
    fun evaluatePortfolio(
        alerts: List<PriceAlert>,
        value: Double?,
        changePercent: Double?,
        currency: String,
        now: Long = System.currentTimeMillis(),
        // The market session the move was computed from, so a refresh after midnight with the
        // same quotes does not look like a new day. Null falls back to the device date.
        sessionDay: String? = null,
    ): AlertEvaluation {
        val hits = ArrayList<AlertHit>()
        val waiting = LinkedHashSet<Long>()
        val dayKey = sessionDay
            ?: eventCalendarDate(now, java.time.ZoneId.systemDefault()).toString()
        val quote = Quote(
            symbol = PORTFOLIO_SYMBOL,
            currency = currency,
            price = value ?: 0.0,
            fetchedAt = now,
            marketTime = now,
        )
        val updated = alerts.map { alert ->
            if (!alert.enabled || !alert.kind.isPortfolio) return@map alert
            val outcome = when (alert.kind) {
                AlertKind.PORTFOLIO_ABOVE, AlertKind.PORTFOLIO_BELOW -> {
                    if (value == null || !value.isFinite()) {
                        waiting += alert.id
                        return@map alert
                    }
                    portfolioCrossing(alert, value, above = alert.kind == AlertKind.PORTFOLIO_ABOVE, now)
                }
                AlertKind.PORTFOLIO_MOVE -> {
                    if (changePercent == null || !changePercent.isFinite()) {
                        waiting += alert.id
                        return@map alert
                    }
                    portfolioDaily(alert, changePercent, dayKey, now)
                }
                else -> Outcome(alert, false)
            }
            if (outcome.hit) {
                hits += AlertHit(alert, quote, outcome.percent, outcome.level, portfolioValue = value)
                if (alert.fireOnce) outcome.alert.copy(enabled = false, armed = false) else outcome.alert
            } else {
                outcome.alert
            }
        }
        return AlertEvaluation(hits, updated, waiting)
    }

    private fun portfolioCrossing(alert: PriceAlert, value: Double, above: Boolean, now: Long): Outcome {
        // The first valid sample only seeds the crossing: if the total already sits past the
        // threshold, no crossing happened yet, so the alert waits for the opposite side.
        val firstSample = alert.lastSampleAt <= 0L
        val tracked = alert.copy(lastSampleAt = maxOf(alert.lastSampleAt, now))
        if (above) {
            if (tracked.armed && value >= tracked.value) {
                if (firstSample) return Outcome(tracked.copy(armed = false), false)
                return Outcome(tracked.copy(armed = false, lastFiredAt = now), true, level = value)
            }
            if (!tracked.armed && value <= tracked.value * (1.0 - REARM_MARGIN)) {
                return Outcome(tracked.copy(armed = true), false)
            }
        } else {
            if (tracked.armed && value <= tracked.value) {
                if (firstSample) return Outcome(tracked.copy(armed = false), false)
                return Outcome(tracked.copy(armed = false, lastFiredAt = now), true, level = value)
            }
            if (!tracked.armed && value >= tracked.value * (1.0 + REARM_MARGIN)) {
                return Outcome(tracked.copy(armed = true), false)
            }
        }
        return Outcome(tracked, false)
    }

    private fun portfolioDaily(alert: PriceAlert, percent: Double, dayKey: String, now: Long): Outcome {
        if (alert.lastFiredDay == dayKey) return Outcome(alert, false)
        if (abs(percent) < alert.value) return Outcome(alert, false)
        return Outcome(alert.copy(lastFiredDay = dayKey, lastFiredAt = now), true, percent)
    }


    /**
     * The levels of a [AlertKind.LADDER], ascending. Null when the alert's inputs are missing
     * or invalid: a non-positive or non-finite bound or step, or more than
     * [LADDER_MAX_LEVELS] levels.
     */
    fun ladderLevels(alert: PriceAlert): List<Double>? {
        val from = alert.ladderFrom ?: return null
        val to = alert.ladderTo ?: return null
        val step = alert.ladderStep ?: return null
        if (!from.isFinite() || !to.isFinite() || !step.isFinite()) return null
        if (from <= 0.0 || to <= 0.0 || step <= 0.0) return null
        // BigDecimal.valueOf keeps the short decimal form ("0.3"), not the exact binary value.
        val lo = java.math.BigDecimal.valueOf(minOf(from, to))
        val hi = java.math.BigDecimal.valueOf(maxOf(from, to))
        val size = java.math.BigDecimal.valueOf(step)
        // Count in decimal arithmetic, so 19.99 / 0.01 is exactly 1999 rungs, not 1998.
        val count = (hi - lo).divide(size, 0, RoundingMode.FLOOR).toInt() + 1
        if (count !in 1..LADDER_MAX_LEVELS) return null
        // Generate each level as from + i*step in decimal, so a step of 0.1 yields 0.3 instead of
        // 0.30000000000000004 and a quote landing exactly on it is not missed.
        return (0 until count).map { i -> (lo + size * i.toBigDecimal()).toDouble() }
    }

    /** Half of the smallest tick the levels are expressed in, well below the step itself. */
    private fun ladderEpsilon(step: Double): Double {
        val scale = java.math.BigDecimal.valueOf(step).scale().coerceIn(0, 12)
        return minOf(0.5 * 10.0.pow(-scale), step / 10_000.0)
    }

    /**
     * Fires when the price crosses any ladder level, then stays quiet for
     * [LADDER_QUIET_MS]. The first sight of a symbol only records its price, so a fresh alert
     * does not fire for a level the price already sits above or below.
     */
    private fun ladder(alert: PriceAlert, price: Double, marketTime: Long, now: Long): Outcome {
        val levels = ladderLevels(alert) ?: return Outcome(alert, false)
        // A sample older than the one already accepted would roll the baseline back and fabricate
        // a crossing that never happened after the newer trade.
        if (alert.lastSampleAt > 0L && marketTime < alert.lastSampleAt) return Outcome(alert, false)
        val tracked = alert.copy(lastPrice = price, lastSampleAt = maxOf(alert.lastSampleAt, marketTime))
        val last = alert.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
        if (last == null) return Outcome(tracked, false)
        // During the quiet period the price is still tracked so crossings are not replayed. A start
        // in the future means the clock moved back; treat that stale window as already expired.
        val quiet = alert.lastFiredAt in 1..now && now - alert.lastFiredAt < LADDER_QUIET_MS
        if (quiet) return Outcome(tracked, false)
        val epsilon = ladderEpsilon(alert.ladderStep ?: 0.0)
        val crossed = levels.filter { level ->
            (last < level - epsilon && price >= level - epsilon) ||
                (last > level + epsilon && price <= level + epsilon)
        }
        if (crossed.isEmpty()) return Outcome(tracked, false)
        // Name the level closest to the current price: the last one crossed by the move.
        val nearest = crossed.minByOrNull { abs(it - price) }!!
        return Outcome(tracked.copy(lastFiredAt = now), true, level = nearest)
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
            if (outcome.hit) {
                hits += AlertHit(alert, quote, outcome.percent, outcome.level)
                if (alert.fireOnce) outcome.alert.copy(enabled = false, armed = false) else outcome.alert
            } else {
                outcome.alert
            }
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
