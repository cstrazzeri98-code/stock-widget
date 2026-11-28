package io.github.sebytzr16.stockwidget.core

import java.time.DayOfWeek
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private const val DAY_MS = 86_400_000L

/** Generous upper bound for [ExchangeCalendar.nextRegularOpen]; every calendar trades weekly. */
private const val LOOKAHEAD_DAYS = 400

/**
 * One exchange's trading calendar: its time zone, regular (and optional extended) hours, and the
 * holidays and early closes it knows about. Times are exchange-local and converted through [zone],
 * so DST is handled by java.time. A calendar with [holidaysCovered] false only knows weekends.
 */
interface ExchangeCalendar {
    val id: String
    val zone: ZoneId
    val open: LocalTime
    val close: LocalTime

    /** Start of the pre-market session, when the exchange reports one. */
    val pre: LocalTime?

    /** End of the after-hours session, when the exchange reports one. */
    val post: LocalTime?

    /** End of the after-hours session on an early-close day. */
    val earlyPost: LocalTime?

    /** Whether [holidays] lists real exchange holidays (false means weekends are all it knows). */
    val holidaysCovered: Boolean

    /** Whether early closes are modelled for this exchange. */
    val earlyClosesCovered: Boolean

    fun holidays(year: Int): Set<LocalDate>

    /** The early close time on [date], or null for a normal session. */
    fun earlyClose(date: LocalDate): LocalTime?

    fun isTradingDay(date: LocalDate): Boolean

    fun regularSession(date: LocalDate): Session?

    fun preSession(date: LocalDate): Session?

    fun postSession(date: LocalDate): Session?

    /** The next regular open strictly after [afterMillis], in epoch millis. */
    fun nextRegularOpen(afterMillis: Long): Long
}

/** Shared logic for the rule-based calendars: weekly sessions plus a per-year holiday cache. */
abstract class RuleCalendar(
    override val id: String,
    override val zone: ZoneId,
    override val open: LocalTime,
    override val close: LocalTime,
    override val pre: LocalTime? = null,
    override val post: LocalTime? = null,
    override val earlyPost: LocalTime? = null,
    override val holidaysCovered: Boolean = true,
    override val earlyClosesCovered: Boolean = false,
) : ExchangeCalendar {

    private val holidayCache = HashMap<Int, Set<LocalDate>>()

    protected abstract fun computeHolidays(year: Int): Set<LocalDate>

    override fun holidays(year: Int): Set<LocalDate> =
        synchronized(holidayCache) { holidayCache.getOrPut(year) { computeHolidays(year) } }

    override fun earlyClose(date: LocalDate): LocalTime? = null

    override fun isTradingDay(date: LocalDate): Boolean =
        date.dayOfWeek != SATURDAY && date.dayOfWeek != SUNDAY && date !in holidays(date.year)

    override fun regularSession(date: LocalDate): Session? {
        if (!isTradingDay(date)) return null
        return Session(at(date, open), at(date, earlyClose(date) ?: close))
    }

    override fun preSession(date: LocalDate): Session? {
        val start = pre ?: return null
        val regular = regularSession(date) ?: return null
        return Session(at(date, start), regular.start)
    }

    override fun postSession(date: LocalDate): Session? {
        val end = post ?: return null
        val regular = regularSession(date) ?: return null
        val closeAt = if (earlyClose(date) != null) earlyPost ?: end else end
        return Session(regular.end, at(date, closeAt))
    }

    override fun nextRegularOpen(afterMillis: Long): Long {
        var date = Instant.ofEpochMilli(afterMillis).atZone(zone).toLocalDate()
        repeat(LOOKAHEAD_DAYS) {
            val session = regularSession(date)
            if (session != null && session.start > afterMillis) return session.start
            date = date.plusDays(1)
        }
        return regularSession(date)?.start ?: (afterMillis + DAY_MS)
    }

    protected fun at(date: LocalDate, time: LocalTime): Long =
        date.atTime(time).atZone(zone).toInstant().toEpochMilli()

    /** [from] or the first following weekday that is not already in [taken]. */
    protected fun nextFreeWeekday(taken: Set<LocalDate>, from: LocalDate): LocalDate {
        var day = from
        while (day.dayOfWeek == SATURDAY || day.dayOfWeek == SUNDAY || day in taken) day = day.plusDays(1)
        return day
    }

    /** Saturday moves back to Friday, Sunday moves forward to Monday. */
    protected fun observedSatSun(date: LocalDate): LocalDate = when (date.dayOfWeek) {
        SATURDAY -> date.minusDays(1)
        SUNDAY -> date.plusDays(1)
        else -> date
    }
}

/** Calendars whose holidays are observed on the next weekday that is still free. */
private abstract class WeekendMovedCalendar(
    id: String,
    zone: ZoneId,
    open: LocalTime,
    close: LocalTime,
    holidaysCovered: Boolean = true,
    earlyClosesCovered: Boolean = false,
) : RuleCalendar(id, zone, open, close, holidaysCovered = holidaysCovered, earlyClosesCovered = earlyClosesCovered) {

    /** The year's holidays before weekend substitution, in any order. */
    protected abstract fun holidayDates(year: Int): List<LocalDate>

    override fun computeHolidays(year: Int): Set<LocalDate> {
        val out = LinkedHashSet<LocalDate>()
        for (day in holidayDates(year).sorted()) {
            out += if (day.dayOfWeek == SATURDAY || day.dayOfWeek == SUNDAY || day in out) {
                nextFreeWeekday(out, day)
            } else {
                day
            }
        }
        return out
    }
}

/**
 * NYSE, Nasdaq and the other US venues: 09:30-16:00 New York with a 04:00 pre-market and
 * after-hours until 20:00 (17:00 on the 13:00 early closes).
 */
private class UsCalendar : RuleCalendar(
    id = "US",
    zone = ZoneId.of("America/New_York"),
    open = LocalTime.of(9, 30),
    close = LocalTime.of(16, 0),
    pre = LocalTime.of(4, 0),
    post = LocalTime.of(20, 0),
    earlyPost = LocalTime.of(17, 0),
    holidaysCovered = true,
    earlyClosesCovered = true,
) {
    override fun computeHolidays(year: Int): Set<LocalDate> {
        val out = LinkedHashSet<LocalDate>()
        val newYear = LocalDate.of(year, Month.JANUARY, 1)
        // A Saturday January 1 is not observed on the preceding Friday: the market stays open.
        if (newYear.dayOfWeek != SATURDAY) out += observedSatSun(newYear)
        out += nthWeekday(year, Month.JANUARY, MONDAY, 3)      // Martin Luther King Jr. Day
        out += nthWeekday(year, Month.FEBRUARY, MONDAY, 3)     // Presidents' Day
        out += easterSunday(year).minusDays(2)                 // Good Friday
        out += lastWeekday(year, Month.MAY, MONDAY)            // Memorial Day
        if (year >= 2022) out += observedSatSun(LocalDate.of(year, Month.JUNE, 19))
        out += observedSatSun(LocalDate.of(year, Month.JULY, 4))
        out += nthWeekday(year, Month.SEPTEMBER, MONDAY, 1)    // Labor Day
        out += nthWeekday(year, Month.NOVEMBER, THURSDAY, 4)   // Thanksgiving
        out += observedSatSun(LocalDate.of(year, Month.DECEMBER, 25))
        return out
    }

    override fun earlyClose(date: LocalDate): LocalTime? {
        if (!isTradingDay(date)) return null
        val thanksgiving = nthWeekday(date.year, Month.NOVEMBER, THURSDAY, 4)
        if (date == thanksgiving.plusDays(1)) return EARLY_CLOSE_1300
        if (date.month == Month.DECEMBER && date.dayOfMonth == 24) return EARLY_CLOSE_1300
        if (date.month == Month.JULY && date.dayOfMonth == 3) {
            val independence = LocalDate.of(date.year, Month.JULY, 4)
            if (independence.dayOfWeek != SATURDAY && independence.dayOfWeek != SUNDAY) return EARLY_CLOSE_1300
        }
        return null
    }

    private companion object {
        val EARLY_CLOSE_1300: LocalTime = LocalTime.of(13, 0)
    }
}

/** Toronto Stock Exchange: 09:30-16:00 Toronto, weekend holidays move to the next free weekday. */
private class TorontoCalendar : WeekendMovedCalendar(
    id = "CA",
    zone = ZoneId.of("America/Toronto"),
    open = LocalTime.of(9, 30),
    close = LocalTime.of(16, 0),
    holidaysCovered = true,
    earlyClosesCovered = true,
) {
    override fun holidayDates(year: Int): List<LocalDate> = listOf(
        LocalDate.of(year, Month.JANUARY, 1),
        nthWeekday(year, Month.FEBRUARY, MONDAY, 3),                                    // Family Day
        easterSunday(year).minusDays(2),                                                // Good Friday
        LocalDate.of(year, Month.MAY, 25).with(TemporalAdjusters.previous(MONDAY)),     // Victoria Day
        LocalDate.of(year, Month.JULY, 1),                                              // Canada Day
        nthWeekday(year, Month.AUGUST, MONDAY, 1),                                      // Civic Holiday
        nthWeekday(year, Month.SEPTEMBER, MONDAY, 1),                                   // Labour Day
        nthWeekday(year, Month.OCTOBER, MONDAY, 2),                                     // Thanksgiving
        LocalDate.of(year, Month.DECEMBER, 25),
        LocalDate.of(year, Month.DECEMBER, 26),
    )

    override fun earlyClose(date: LocalDate): LocalTime? {
        if (!isTradingDay(date)) return null
        if (date.month == Month.DECEMBER && date.dayOfMonth == 24) return LocalTime.of(13, 0)
        return null
    }
}

/** London Stock Exchange: 08:00-16:30 London, 12:30 closes on Christmas Eve and New Year's Eve. */
private class LondonCalendar : WeekendMovedCalendar(
    id = "LSE",
    zone = ZoneId.of("Europe/London"),
    open = LocalTime.of(8, 0),
    close = LocalTime.of(16, 30),
    holidaysCovered = true,
    earlyClosesCovered = true,
) {
    override fun holidayDates(year: Int): List<LocalDate> = listOf(
        LocalDate.of(year, Month.JANUARY, 1),
        easterSunday(year).minusDays(2),                     // Good Friday
        easterSunday(year).plusDays(1),                      // Easter Monday
        nthWeekday(year, Month.MAY, MONDAY, 1),              // Early May bank holiday
        lastWeekday(year, Month.MAY, MONDAY),                // Spring bank holiday
        lastWeekday(year, Month.AUGUST, MONDAY),             // Summer bank holiday
        LocalDate.of(year, Month.DECEMBER, 25),
        LocalDate.of(year, Month.DECEMBER, 26),
    )

    override fun earlyClose(date: LocalDate): LocalTime? {
        if (!isTradingDay(date)) return null
        LSE_2028_EARLY_CLOSES[date]?.let { return it }
        if (date.month == Month.DECEMBER && (date.dayOfMonth == 24 || date.dayOfMonth == 31)) {
            return LocalTime.of(12, 30)
        }
        return null
    }

    private companion object {
        /** Published one-off 12:30 closes that the Christmas/New Year rule does not cover. */
        val LSE_2028_EARLY_CLOSES: Map<LocalDate, LocalTime> = mapOf(
            LocalDate.of(2028, Month.DECEMBER, 22) to LocalTime.of(12, 30),
            LocalDate.of(2028, Month.DECEMBER, 29) to LocalTime.of(12, 30),
        )
    }
}

/** Xetra: 09:00-17:30 Berlin, fixed closures plus published one-off early closes. */
private class XetraCalendar : RuleCalendar(
    id = "XETRA",
    zone = ZoneId.of("Europe/Berlin"),
    open = LocalTime.of(9, 0),
    close = LocalTime.of(17, 30),
    holidaysCovered = true,
    earlyClosesCovered = true,
) {
    override fun computeHolidays(year: Int): Set<LocalDate> = xetraHolidays(year)

    override fun earlyClose(date: LocalDate): LocalTime? {
        if (!isTradingDay(date)) return null
        return XETRA_EARLY_CLOSES[date]
    }

    private companion object {
        /** Published one-off early closes (closing auction starts at 14:00). */
        val XETRA_EARLY_CLOSES: Map<LocalDate, LocalTime> = mapOf(
            LocalDate.of(2026, Month.DECEMBER, 30) to LocalTime.of(14, 0),
        )
    }
}

/** Börse Frankfurt floor: 08:00-22:00 Berlin, the same fixed closures as Xetra. */
private class FrankfurtCalendar : RuleCalendar(
    id = "FRA",
    zone = ZoneId.of("Europe/Berlin"),
    open = LocalTime.of(8, 0),
    close = LocalTime.of(22, 0),
    holidaysCovered = true,
    earlyClosesCovered = false,
) {
    override fun computeHolidays(year: Int): Set<LocalDate> = xetraHolidays(year)
}

/** German exchanges' fixed closures: no substitutes and no early closes (those are per venue). */
private fun xetraHolidays(year: Int): Set<LocalDate> = setOf(
    LocalDate.of(year, Month.JANUARY, 1),
    easterSunday(year).minusDays(2),                     // Good Friday
    easterSunday(year).plusDays(1),                      // Easter Monday
    LocalDate.of(year, Month.MAY, 1),
    LocalDate.of(year, Month.DECEMBER, 24),
    LocalDate.of(year, Month.DECEMBER, 25),
    LocalDate.of(year, Month.DECEMBER, 26),
    LocalDate.of(year, Month.DECEMBER, 31),
)

/** Euronext venues: fixed closures, 14:05 local early close on Christmas Eve and New Year's Eve. */
private class EuronextCalendar(
    id: String,
    zone: ZoneId,
    open: LocalTime,
    close: LocalTime,
    private val early: LocalTime,
) : RuleCalendar(id, zone, open, close, holidaysCovered = true, earlyClosesCovered = true) {

    override fun computeHolidays(year: Int): Set<LocalDate> = euronextHolidays(year)

    override fun earlyClose(date: LocalDate): LocalTime? {
        if (!isTradingDay(date)) return null
        return if (date.month == Month.DECEMBER && (date.dayOfMonth == 24 || date.dayOfMonth == 31)) early else null
    }
}

/** Euronext venues that close outright on Christmas Eve and New Year's Eve instead of an early close. */
private class EuronextClosedCalendar(
    id: String,
    zone: ZoneId,
    open: LocalTime,
    close: LocalTime,
) : RuleCalendar(id, zone, open, close, holidaysCovered = true, earlyClosesCovered = false) {

    override fun computeHolidays(year: Int): Set<LocalDate> = euronextHolidays(year) + setOf(
        LocalDate.of(year, Month.DECEMBER, 24),
        LocalDate.of(year, Month.DECEMBER, 31),
    )
}

/** The common Euronext holiday set. */
private fun euronextHolidays(year: Int): Set<LocalDate> = setOf(
    LocalDate.of(year, Month.JANUARY, 1),
    easterSunday(year).minusDays(2),                     // Good Friday
    easterSunday(year).plusDays(1),                      // Easter Monday
    LocalDate.of(year, Month.MAY, 1),
    LocalDate.of(year, Month.DECEMBER, 25),
    LocalDate.of(year, Month.DECEMBER, 26),
)

/** Australian Securities Exchange: 10:00-16:00 Sydney, 14:10 closes on Christmas Eve and New Year's Eve. */
private class AsxCalendar : RuleCalendar(
    id = "ASX",
    zone = ZoneId.of("Australia/Sydney"),
    open = LocalTime.of(10, 0),
    close = LocalTime.of(16, 0),
    holidaysCovered = true,
    earlyClosesCovered = true,
) {
    override fun computeHolidays(year: Int): Set<LocalDate> {
        val out = LinkedHashSet<LocalDate>()
        out += movedForward(out, LocalDate.of(year, Month.JANUARY, 1))                   // New Year's Day
        out += movedForward(out, LocalDate.of(year, Month.JANUARY, 26))                 // Australia Day
        out += easterSunday(year).minusDays(2)                                          // Good Friday
        out += easterSunday(year).plusDays(1)                                           // Easter Monday
        out += LocalDate.of(year, Month.APRIL, 25)                                      // Anzac Day, no substitute
        out += nthWeekday(year, Month.JUNE, MONDAY, 2)                                  // King's Birthday
        out += movedForward(out, LocalDate.of(year, Month.DECEMBER, 25))
        out += movedForward(out, LocalDate.of(year, Month.DECEMBER, 26))
        return out
    }

    private fun movedForward(taken: Set<LocalDate>, day: LocalDate): LocalDate =
        if (day.dayOfWeek == SATURDAY || day.dayOfWeek == SUNDAY || day in taken) nextFreeWeekday(taken, day) else day

    override fun earlyClose(date: LocalDate): LocalTime? {
        if (!isTradingDay(date)) return null
        return if (date.month == Month.DECEMBER && (date.dayOfMonth == 24 || date.dayOfMonth == 31)) {
            LocalTime.of(14, 10)
        } else null
    }
}

/** Exchanges whose holidays are not modelled: weekdays only, regular hours only. */
private class WeekdayCalendar(
    id: String,
    zone: ZoneId,
    open: LocalTime,
    close: LocalTime,
) : RuleCalendar(id, zone, open, close, holidaysCovered = false, earlyClosesCovered = false) {
    override fun computeHolidays(year: Int): Set<LocalDate> = emptySet()
}

/**
 * Maps a [Quote]'s exchange (the friendly [Exchanges.friendly] name the app stores, or a raw
 * Yahoo code from older cached data) to its [ExchangeCalendar]. Unknown exchanges, crypto and
 * currencies return null, so [MarketHours] keeps its session-projection fallback.
 */
object ExchangeCalendars {

    val us: ExchangeCalendar = UsCalendar()
    val toronto: ExchangeCalendar = TorontoCalendar()
    val london: ExchangeCalendar = LondonCalendar()
    val xetra: ExchangeCalendar = XetraCalendar()
    val frankfurt: ExchangeCalendar = FrankfurtCalendar()
    val paris: ExchangeCalendar =
        EuronextCalendar("PAR", ZoneId.of("Europe/Paris"), LocalTime.of(9, 0), LocalTime.of(17, 30), LocalTime.of(14, 5))
    val amsterdam: ExchangeCalendar =
        EuronextCalendar("AMS", ZoneId.of("Europe/Amsterdam"), LocalTime.of(9, 0), LocalTime.of(17, 30), LocalTime.of(14, 5))
    val brussels: ExchangeCalendar =
        EuronextCalendar("BRU", ZoneId.of("Europe/Brussels"), LocalTime.of(9, 0), LocalTime.of(17, 30), LocalTime.of(14, 5))
    val lisbon: ExchangeCalendar =
        EuronextCalendar("LIS", ZoneId.of("Europe/Lisbon"), LocalTime.of(8, 0), LocalTime.of(16, 30), LocalTime.of(13, 5))
    val asx: ExchangeCalendar = AsxCalendar()
    val tokyo: ExchangeCalendar = WeekdayCalendar("TYO", ZoneId.of("Asia/Tokyo"), LocalTime.of(9, 0), LocalTime.of(15, 30))
    val hongKong: ExchangeCalendar =
        WeekdayCalendar("HKG", ZoneId.of("Asia/Hong_Kong"), LocalTime.of(9, 30), LocalTime.of(16, 0))
    val shanghai: ExchangeCalendar =
        WeekdayCalendar("SHH", ZoneId.of("Asia/Shanghai"), LocalTime.of(9, 30), LocalTime.of(15, 0))
    val shenzhen: ExchangeCalendar =
        WeekdayCalendar("SHZ", ZoneId.of("Asia/Shanghai"), LocalTime.of(9, 30), LocalTime.of(15, 0))
    val india: ExchangeCalendar =
        WeekdayCalendar("IN", ZoneId.of("Asia/Kolkata"), LocalTime.of(9, 15), LocalTime.of(15, 30))
    val milan: ExchangeCalendar =
        EuronextClosedCalendar("MIL", ZoneId.of("Europe/Rome"), LocalTime.of(9, 0), LocalTime.of(17, 30))
    val oslo: ExchangeCalendar =
        EuronextClosedCalendar("OSL", ZoneId.of("Europe/Oslo"), LocalTime.of(9, 0), LocalTime.of(16, 20))
    val swiss: ExchangeCalendar =
        WeekdayCalendar("EBS", ZoneId.of("Europe/Zurich"), LocalTime.of(9, 0), LocalTime.of(17, 30))
    val madrid: ExchangeCalendar =
        WeekdayCalendar("MCE", ZoneId.of("Europe/Madrid"), LocalTime.of(9, 0), LocalTime.of(17, 30))

    private val CALENDARS: Map<String, ExchangeCalendar> = buildCalendars()

    fun forQuote(q: Quote): ExchangeCalendar? {
        if (q.isCrypto || q.isCurrency) return null
        val key = q.exchange.trim().uppercase(Locale.US)
        if (key.isEmpty()) return null
        return CALENDARS[key]
    }

    private fun buildCalendars(): Map<String, ExchangeCalendar> {
        val map = HashMap<String, ExchangeCalendar>()
        fun add(calendar: ExchangeCalendar, vararg keys: String) {
            for (key in keys) map[key] = calendar
        }
        add(
            us,
            "NASDAQ", "NMS", "NGM", "NCM", "NAS",
            "NYSE", "NYQ", "NYS",
            "NYSE ARCA", "PCX",
            "NYSE AMERICAN", "ASE",
            "CBOE BZX", "BATS", "BTS",
            "OTC", "PNK", "OTCQB", "OQB", "OTCQX", "OQX",
            "S&P", "SNP", "DOW JONES", "DJI",
        )
        add(toronto, "TORONTO (TSX)", "TSX", "TOR", "VAN", "TSX VENTURE")
        add(london, "LONDON", "LSE", "LONDON (IOB)", "IOB", "LONDON STOCK EXCHANGE")
        add(xetra, "XETRA", "GER")
        add(frankfurt, "FRANKFURT", "FRA")
        add(paris, "PARIS", "PAR", "EURONEXT PARIS")
        add(amsterdam, "AMSTERDAM", "AMS", "EURONEXT AMSTERDAM")
        add(brussels, "BRUSSELS", "BRU", "EURONEXT BRUSSELS")
        add(lisbon, "LISBON", "LIS", "EURONEXT LISBON")
        add(asx, "ASX", "AUSTRALIAN STOCK EXCHANGE")
        add(tokyo, "TOKYO", "TYO", "JPX", "TOKYO STOCK EXCHANGE")
        add(hongKong, "HONG KONG", "HKG", "HKSE")
        add(shanghai, "SHANGHAI", "SHH")
        add(shenzhen, "SHENZHEN", "SHZ")
        add(india, "INDIA (NSE)", "NSI", "NSE", "BOMBAY (BSE)", "BSE")
        add(milan, "MILAN", "MIL", "BORSA ITALIANA")
        add(oslo, "OSLO", "OSL")
        add(swiss, "SIX SWISS", "EBS", "VTX", "SWISS")
        add(madrid, "MADRID", "MCE", "BME")
        return map
    }
}

/** The Sunday of Easter for [year] (anonymous Gregorian algorithm). */
private fun easterSunday(year: Int): LocalDate {
    val a = year % 19
    val b = year / 100
    val c = year % 100
    val d = b / 4
    val e = b % 4
    val f = (b + 8) / 25
    val g = (b - f + 1) / 3
    val h = (19 * a + b - d - g + 15) % 30
    val i = c / 4
    val k = c % 4
    val l = (32 + 2 * e + 2 * i - h - k) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val month = (h + l - 7 * m + 114) / 31
    val day = (h + l - 7 * m + 114) % 31 + 1
    return LocalDate.of(year, month, day)
}

/** The [n]th [dayOfWeek] of [month] in [year]. */
private fun nthWeekday(year: Int, month: Month, dayOfWeek: DayOfWeek, n: Int): LocalDate {
    val first = LocalDate.of(year, month, 1)
    val offset = Math.floorMod(dayOfWeek.value - first.dayOfWeek.value, 7)
    return first.plusDays((offset + (n - 1) * 7).toLong())
}

/** The last [dayOfWeek] of [month] in [year]. */
private fun lastWeekday(year: Int, month: Month, dayOfWeek: DayOfWeek): LocalDate {
    val last = LocalDate.of(year, month, 1).with(TemporalAdjusters.lastDayOfMonth())
    return last.minusDays(Math.floorMod(last.dayOfWeek.value - dayOfWeek.value, 7).toLong())
}
