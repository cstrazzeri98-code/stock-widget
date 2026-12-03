package io.github.sebytzr16.stockwidget.core

enum class DataStatus { CURRENT, STALE, UNAVAILABLE }

/** Uses the regular-session quote time and the time the response reached the app. */
fun quoteDataStatus(quote: Quote?, now: Long, refreshMinutes: Int): DataStatus {
    if (quote == null || !quote.hasPrice) return DataStatus.UNAVAILABLE
    val phase = MarketHours.status(quote, now).phase
    val open = phase == MarketPhase.OPEN || phase == MarketPhase.ALWAYS
    // The latest close can legitimately predate the current date by a long weekend.
    val staleAfter = if (open) RefreshSchedule.freshnessMinutes(refreshMinutes) * 60_000L else 4 * 86_400_000L
    val fetchAge = now - quote.fetchedAt
    val marketAge = now - quote.marketTime
    if (quote.fetchedAt <= 0L || fetchAge > staleAfter ||
        (quote.marketTime > 0L && marketAge > staleAfter)
    ) return DataStatus.STALE
    return DataStatus.CURRENT
}
