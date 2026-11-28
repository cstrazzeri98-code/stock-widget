package io.github.sebytzr16.stockwidget.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class MarketPhase { OPEN, PRE, POST, CLOSED, ALWAYS }

/** Where a market is in its day; [until] is when that changes (the close, the next open), if known. */
data class MarketStatus(val phase: MarketPhase, val until: Long? = null)

/**
 * Market sessions from Yahoo's trading periods, corrected by the exchange calendar when one is
 * known: holidays, early closes and DST come from [ExchangeCalendar], and Yahoo's own sessions are
 * used only while they are for the exchange's current day (then they are authoritative). Without a
 * calendar the cached periods are projected onto today (same exchange-local times) and weekends
 * are skipped, so the answer stays useful between refreshes.
 */
object MarketHours {

    private const val DAY = 86_400_000L
    private const val GRACE_BEFORE = 15 * 60_000L
    private const val GRACE_AFTER = 30 * 60_000L

    fun status(q: Quote, now: Long): MarketStatus {
        if (q.isCrypto) return MarketStatus(MarketPhase.ALWAYS)
        val calendar = ExchangeCalendars.forQuote(q)
        val reg = q.regular
        if (calendar != null && !isCurrentDay(reg?.start, now, calendar)) return calendarStatus(calendar, now)
        if (reg == null) return MarketStatus(MarketPhase.CLOSED)
        val off = q.gmtOffsetSec * 1000L
        // Yahoo's session start is a real instant; move it by whole exchange-local days, not by the
        // (often zero) reported offset, so a session that starts on the previous UTC date still lands today.
        val shift = if (calendar != null) shiftToToday(reg.start, now, calendar.zone) else shiftToToday(reg.start, now, off)
        val today = reg.shifted(shift)
        val weekend = if (calendar != null) localDate(now, calendar.zone).dayOfWeek.value >= 6 else isWeekend(now, off)
        if (!weekend) {
            if (now in today) return MarketStatus(MarketPhase.OPEN, today.end)
            val pre = q.pre?.shifted(shift)
            if (pre != null && now in pre) return MarketStatus(MarketPhase.PRE, today.start)
            val post = q.post?.shifted(shift)
            if (post != null && now in post) return MarketStatus(MarketPhase.POST, post.end)
        }
        // Today's Yahoo session is authoritative while it is for the exchange's current day, so a
        // countdown before it opens must point at that start, not at the calendar's default open.
        val until = if (calendar != null && today.start > now) {
            today.start
        } else {
            calendar?.nextRegularOpen(now) ?: nextOpen(today.start, now, off)
        }
        return MarketStatus(MarketPhase.CLOSED, until)
    }

    /**
     * Whether a background refresh is worth it for [q] right now: while its market trades
     * (pre and post included), plus a little grace to catch the open and the final close.
     */
    fun isActive(q: Quote, now: Long): Boolean {
        if (q.isCrypto) return true
        val off = q.gmtOffsetSec * 1000L
        if (q.isCurrency) return !isWeekend(now, off)
        val calendar = ExchangeCalendars.forQuote(q)
        if (calendar != null && !isCurrentDay(q.regular?.start, now, calendar)) {
            return calendarActive(calendar, now)
        }
        val reg = q.regular ?: return true
        if (calendar != null) {
            if (localDate(now, calendar.zone).dayOfWeek.value >= 6) return false
        } else if (isWeekend(now, off)) {
            return false
        }
        val shift = if (calendar != null) shiftToToday(reg.start, now, calendar.zone) else shiftToToday(reg.start, now, off)
        val start = (q.pre ?: reg).start + shift - GRACE_BEFORE
        val end = (q.post ?: reg).end + shift + GRACE_AFTER
        return now in start until end
    }

    /** True when any of [quotes] is active, or when nothing is known yet. */
    fun anyActive(quotes: Collection<Quote>, now: Long): Boolean =
        quotes.isEmpty() || quotes.any { isActive(it, now) }

    /** Whether exchange holiday data is modelled for [q]'s exchange (false = weekends only). */
    fun holidaysCovered(q: Quote): Boolean = ExchangeCalendars.forQuote(q)?.holidaysCovered ?: false

    /** Saturday or Sunday at the exchange's UTC offset. */
    fun isWeekend(t: Long, offsetMs: Long): Boolean {
        val dayOfWeek = Math.floorMod(Math.floorDiv(t + offsetMs, DAY) + 3L, 7L) // 0 = Monday
        return dayOfWeek >= 5L
    }

    /** Phase on a calendar day that has no usable cached sessions (stale or missing). */
    private fun calendarStatus(calendar: ExchangeCalendar, now: Long): MarketStatus {
        val date = localDate(now, calendar.zone)
        val reg = calendar.regularSession(date)
        if (reg != null) {
            if (now in reg) return MarketStatus(MarketPhase.OPEN, reg.end)
            val pre = calendar.preSession(date)
            if (pre != null && now in pre) return MarketStatus(MarketPhase.PRE, reg.start)
            val post = calendar.postSession(date)
            if (post != null && now in post) return MarketStatus(MarketPhase.POST, post.end)
        }
        return MarketStatus(MarketPhase.CLOSED, calendar.nextRegularOpen(now))
    }

    private fun calendarActive(calendar: ExchangeCalendar, now: Long): Boolean {
        val date = localDate(now, calendar.zone)
        val reg = calendar.regularSession(date) ?: return false
        val start = (calendar.preSession(date) ?: reg).start - GRACE_BEFORE
        val end = (calendar.postSession(date) ?: reg).end + GRACE_AFTER
        return now in start until end
    }

    private fun isCurrentDay(start: Long?, now: Long, calendar: ExchangeCalendar): Boolean =
        start != null && localDate(start, calendar.zone) == localDate(now, calendar.zone)

    private fun localDate(t: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

    private fun Session.shifted(by: Long) = Session(start + by, end + by)

    /** Whole days that move [t] onto the exchange-local calendar day of [now]. */
    private fun shiftToToday(t: Long, now: Long, off: Long): Long =
        (Math.floorDiv(now + off, DAY) - Math.floorDiv(t + off, DAY)) * DAY

    /** Whole days that move [t] onto [now]'s calendar day in [zone] (DST-safe whole-date difference). */
    private fun shiftToToday(t: Long, now: Long, zone: ZoneId): Long =
        (localDate(now, zone).toEpochDay() - localDate(t, zone).toEpochDay()) * DAY

    private fun nextOpen(todayOpen: Long, now: Long, off: Long): Long {
        var open = todayOpen
        while (open <= now || isWeekend(open, off)) open += DAY
        return open
    }
}
