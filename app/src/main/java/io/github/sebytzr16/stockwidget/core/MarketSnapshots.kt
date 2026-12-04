package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.fundamentals.FundamentalsRules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private const val MAX_SNAPSHOTS = 200

internal fun exchangeZone(quote: Quote?): ZoneId =
    quote?.exchangeZone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: quote?.let { ExchangeCalendars.forQuote(it)?.zone }
        ?: ZoneOffset.ofTotalSeconds((quote?.gmtOffsetSec ?: 0).coerceIn(-64_800, 64_800))

internal fun eventCalendarDate(time: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

private fun eventTimes(snapshot: Fundamentals?, quote: Quote?): Pair<Long?, Long?> =
    if (snapshot == null) quote?.earningsDate to quote?.dividendDate
    else snapshot.financials?.nextEarningsDate to snapshot.dividends?.exDate

internal fun scheduledEventDates(snapshot: Fundamentals?, quote: Quote?, now: Long): Pair<LocalDate?, LocalDate?> {
    val zone = exchangeZone(quote)
    val today = eventCalendarDate(now, zone)
    fun upcoming(time: Long?): LocalDate? =
        time?.takeIf { it > 0 }?.let { eventCalendarDate(it, zone) }?.takeIf { it > today }
    val (earnings, dividend) = eventTimes(snapshot, quote)
    return upcoming(earnings) to upcoming(dividend)
}

internal fun MarketData.pruneSnapshots(now: Long): MarketData {
    val quotes = quotes.mapValues { (symbol, quote) ->
        // Transfer the schedule before evicting the detail snapshot. A present snapshot can clear either event.
        val zone = exchangeZone(quote)
        val (earnings, dividend) = scheduledEventDates(fundamentals[symbol], quote, now)
        fun epoch(date: LocalDate?) = date?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        // The average volume a volume-spike alert measures against comes from the cached
        // fundamentals, since the chart response does not carry one.
        val averageVolume = fundamentals[symbol]?.stats?.averageVolume3m ?: quote.averageVolume
        quote.copy(earningsDate = epoch(earnings), dividendDate = epoch(dividend), averageVolume = averageVolume)
    }
    val recentEvents = events.entries.filter { it.value.isFresh(now) }
        .sortedByDescending { it.value.fetchedAt }.take(MAX_SNAPSHOTS).associate { it.toPair() }
    val recentFundamentals = FundamentalsRules.prune(fundamentals, now).entries
        .sortedByDescending { it.value.fetchedAt }.take(MAX_SNAPSHOTS).associate { it.toPair() }
    return copy(events = recentEvents, fundamentals = recentFundamentals, quotes = quotes)
}
