package io.github.sebytzr16.stockwidget.core.recurring

import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.ExchangeCalendar
import io.github.sebytzr16.stockwidget.core.ExchangeCalendars
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RuleCalendar
import io.github.sebytzr16.stockwidget.core.Session
import io.github.sebytzr16.stockwidget.core.ledger.RecurringMarket
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Unaggregated intraday candles and date-bounded daily closes for ledger estimates. */
interface RecurringHistoryProvider {
    suspend fun recurringIntraday(symbol: String, range: ChartRange): ProviderResult<List<PricePoint>>
    suspend fun recurringDaily(symbol: String, from: Long, until: Long): ProviderResult<List<PricePoint>>
}

fun Quote.recurringMarket(): RecurringMarket? {
    val calendar = ExchangeCalendars.forQuote(this)
    val zone = calendar?.zone ?: exchangeZone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: ZoneOffset.UTC.takeIf { isCrypto } ?: return null
    val open = regular?.let { Instant.ofEpochMilli(it.start).atZone(zone).toLocalTime() }
    val close = regular?.let { Instant.ofEpochMilli(it.end).atZone(zone).toLocalTime() }
    if (calendar == null && !isCrypto && (open == null || close == null || open == close)) return null
    return RecurringMarket(exchange, type, currency, zone, open, close)
}

fun RecurringMarket.calendar(): ExchangeCalendar? {
    if (type == "CRYPTOCURRENCY") return null
    ExchangeCalendars.forQuote(Quote(symbol = "", exchange = exchange, type = type))?.let { return it }
    val sessionOpen = open ?: return null
    val sessionClose = close ?: return null
    return object : RuleCalendar(exchange, zone, sessionOpen, sessionClose, holidaysCovered = false) {
        override fun computeHolidays(year: Int): Set<LocalDate> = emptySet()

        override fun regularSession(date: LocalDate): Session? {
            if (!isTradingDay(date)) return null
            val closeDate = if (sessionClose <= sessionOpen) date.plusDays(1) else date
            return Session(at(date, sessionOpen), at(closeDate, sessionClose))
        }
    }
}

/** True when session times come from a quote taken at creation time instead of a built-in calendar. */
fun RecurringMarket.usesStoredSessionTimes(): Boolean =
    type != "CRYPTOCURRENCY" && ExchangeCalendars.forQuote(Quote(symbol = "", exchange = exchange, type = type)) == null

/** Plans cannot size purchases without the instrument's trading currency. */
fun RecurringMarket.hasTradingCurrency(): Boolean = currency.isNotBlank()
