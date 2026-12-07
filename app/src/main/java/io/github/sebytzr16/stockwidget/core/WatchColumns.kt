package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.fundamentals.compactMoney
import io.github.sebytzr16.stockwidget.core.fundamentals.fractionPercent
import io.github.sebytzr16.stockwidget.core.fundamentals.majorCurrency

/**
 * A secondary figure shown under a home watchlist row's price, with an optional 0..1 position
 * for the 52-week range bar. [up] is set only for the day change, so other metrics stay neutral.
 */
data class WatchSecondary(val text: String, val up: Boolean? = null, val range: Float? = null)

/**
 * The math behind the watchlist's custom column. Everything comes from the cached quote and
 * fundamentals (see [MarketData.fundamentals]); a missing value returns null so the row can show
 * "—" instead of a misleading zero. Pure, so the JVM tests cover each column.
 */
object WatchColumns {

    /** The formatted secondary metric for [column], or null when its data is unavailable. */
    fun secondary(column: WatchColumn, quote: Quote?, fundamentals: Fundamentals?): WatchSecondary? {
        if (quote == null || !quote.hasPrice) return null
        return when (column) {
            WatchColumn.DAY_CHANGE -> WatchSecondary(Fmt.quoteChange(quote), quote.isUp)
            WatchColumn.MARKET_CAP -> {
                val cap = fundamentals?.stats?.marketCap ?: quote.marketCap ?: return null
                WatchSecondary(compactMoney(cap, majorCurrency(quote.currency)))
            }
            WatchColumn.PE -> fundamentals?.financials?.peTrailing?.let { WatchSecondary(Fmt.signedNumber(it, 2)) }
            WatchColumn.DIVIDEND_YIELD -> {
                // Funds publish their yield in the ETF section, companies in the dividend section.
                val yield = fundamentals?.dividends?.yield ?: fundamentals?.etf?.yield ?: return null
                WatchSecondary(fractionPercent(yield))
            }
            // The quote's own volume wins, but a cached fundamentals volume fills the gap; a known
            // zero is real trading data, not a missing value.
            WatchColumn.VOLUME -> (quote.volume ?: fundamentals?.stats?.volume)?.let { WatchSecondary(Fmt.compact(it)) }
            WatchColumn.RANGE_52W -> {
                val low = fundamentals?.stats?.week52Low ?: quote.yearLow
                val high = fundamentals?.stats?.week52High ?: quote.yearHigh
                val position = rangePosition(quote.price, low, high) ?: return null
                WatchSecondary(Fmt.percent(position * 100.0, signed = false), range = position.toFloat())
            }
        }
    }

    /**
     * The price's 0..1 position between [low] and [high], clamped to the range. A high at or below
     * the low, or any missing side, yields null rather than a misleading fraction.
     */
    fun rangePosition(price: Double?, low: Double?, high: Double?): Double? {
        val p = price?.takeIf { it.isFinite() }
        val lo = low?.takeIf { it.isFinite() }
        val hi = high?.takeIf { it.isFinite() }
        if (p == null || lo == null || hi == null || hi <= lo) return null
        return ((p - lo) / (hi - lo)).coerceIn(0.0, 1.0)
    }
}
