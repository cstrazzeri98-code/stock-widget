package io.github.sebytzr16.stockwidget.core.tools

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A cash dividend per share, at Yahoo's ex-dividend timestamp. */
data class DividendEvent(
    val symbol: String,
    /** Epoch millis of the ex-dividend date. */
    val epochMs: Long,
    val amountPerShare: BigDecimal,
) {
    val date: LocalDate get() = Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate()
}

/** A share split, e.g. 4:1. */
data class SplitEvent(
    val symbol: String,
    val epochMs: Long,
    val numerator: BigDecimal,
    val denominator: BigDecimal,
) {
    val date: LocalDate get() = Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate()
}

/** The events block of one chart response. */
data class EventSet(
    val dividends: List<DividendEvent> = emptyList(),
    val splits: List<SplitEvent> = emptyList(),
)

/**
 * Dividend and split events for one symbol, cached in market data for a day. Amounts are in
 * the quote currency Yahoo reports (minor units such as GBp stay as reported).
 */
data class EventsSnapshot(
    val symbol: String,
    val currency: String = "",
    val dividends: List<DividendEvent> = emptyList(),
    val splits: List<SplitEvent> = emptyList(),
    val fetchedAt: Long = 0L,
) {
    fun isFresh(now: Long): Boolean = fetchedAt > 0L && now - fetchedAt < TTL_MS

    val latestDividends: List<DividendEvent> get() = dividends.sortedByDescending { it.epochMs }

    companion object {
        const val TTL_MS = 24 * 60 * 60 * 1000L
    }
}
