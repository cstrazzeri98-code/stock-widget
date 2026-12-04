package io.github.sebytzr16.stockwidget.core.screener

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals

/** What the screener sorts a result by; each mode falls back to the ticker on ties. */
enum class ScreenSort { CHANGE, PE, YIELD, MARKET_CAP, SECTOR, NAME }

/** A sector filter: unknown sectors match only when no sector is chosen. */
data class ScreenCriteria(
    val changeMin: Double? = null,
    val changeMax: Double? = null,
    val peMin: Double? = null,
    val peMax: Double? = null,
    val yieldMin: Double? = null,
    val marketCapMin: Double? = null,
    /** A sector name as Yahoo reports it ("Technology"); null means any sector. */
    val sector: String? = null,
    val sort: ScreenSort = ScreenSort.CHANGE,
) {
    /** True when no range, threshold or sector narrows the universe down. */
    val isEmpty: Boolean
        get() = changeMin == null && changeMax == null && peMin == null && peMax == null &&
            yieldMin == null && marketCapMin == null && sector == null
}

/** One symbol that survived the filters, carrying the figures the result list shows. */
data class ScreenRow(
    val symbol: String,
    val display: String,
    val name: String,
    val changePercent: Double?,
    val pe: Double?,
    val yield: Double?,
    val marketCap: Double?,
    val sector: String?,
    /**
     * The currency the market cap is expressed in: the user's home currency when known (caps are
     * converted through cached FX), otherwise the quote's major unit.
     */
    val currency: String = "",
)

/** Pure, local filtering of the user's own lists against cached quotes and fundamentals. */
object Screener {

    /**
     * Every distinct symbol across all of the user's lists, filtered by [criteria] and sorted.
     * Only cached data is read; a missing figure never excludes a row unless a bound requires it.
     */
    fun screen(user: UserData, market: MarketData, criteria: ScreenCriteria): List<ScreenRow> {
        val symbols = user.watchlists.flatMap { it.symbols }.distinct()
        val bySymbol = user.items.associateBy { it.symbol }
        val home = user.settings.homeCurrency
        // Every listed symbol becomes a row: a missing quote or figure fails only the bounds that
        // require it, instead of dropping a symbol that still has cached fundamentals.
        val rows = symbols.map { symbol -> row(symbol, bySymbol[symbol], market, home) }
            .filter { matches(it, criteria) }
        return sort(rows, criteria.sort)
    }

    private fun row(symbol: String, item: WatchItem?, market: MarketData, home: String): ScreenRow {
        val quote: Quote? = market.quotes[symbol]
        val fundamentals: Fundamentals? = market.fundamentals[symbol]
        val yield = fundamentals?.dividends?.yield ?: fundamentals?.etf?.yield
        // A cached fundamental without a quote still knows its currency; using it keeps a
        // foreign cap from being labelled and compared as if it were already the home currency.
        val unit = Currencies.unit(quote?.currency?.takeIf { it.isNotBlank() } ?: fundamentals?.currency.orEmpty())
        val rawCap = fundamentals?.stats?.marketCap ?: quote?.marketCap
        // Caps arrive in the quote currency, which may be a minor unit. Converting them to the
        // home currency makes JPY and USD figures comparable; without a rate the cap is unknown.
        val cap = rawCap?.let { amount ->
            val major = amount * unit.factor
            if (home.isBlank() || unit.major.isBlank() || unit.major == home) major
            else Portfolio.rate(market.fx, unit.major, home)?.let { major * it }
        }
        val name = (item?.name ?: quote?.name).takeIf { !it.isNullOrBlank() && it != symbol } ?: displaySymbol(symbol)
        return ScreenRow(
            symbol = symbol,
            display = displaySymbol(symbol),
            name = name,
            changePercent = quote?.changePercent,
            pe = fundamentals?.financials?.peTrailing,
            yield = yield,
            marketCap = cap,
            sector = fundamentals?.company?.sector,
            currency = home.ifBlank { unit.major },
        )
    }

    /** The yield field is entered as a percentage; a cached yield is a fraction (2 means 0.02). */
    fun yieldFraction(percent: Double?): Double? = percent?.takeIf { it.isFinite() }?.div(100.0)

    /** True when [row] satisfies every bound in [criteria]; a missing figure fails a required bound. */
    fun matches(row: ScreenRow, criteria: ScreenCriteria): Boolean {
        fun within(value: Double?, min: Double?, max: Double?): Boolean = when {
            min == null && max == null -> true
            value == null -> false
            min != null && value < min -> false
            max != null && value > max -> false
            else -> true
        }
        return within(row.changePercent, criteria.changeMin, criteria.changeMax) &&
            within(row.pe, criteria.peMin, criteria.peMax) &&
            within(row.yield, criteria.yieldMin, null) &&
            within(row.marketCap, criteria.marketCapMin, null) &&
            (criteria.sector == null || row.sector == criteria.sector)
    }

    private fun sort(rows: List<ScreenRow>, mode: ScreenSort): List<ScreenRow> {
        // A missing figure sorts last in either direction instead of pretending to be the smallest.
        fun by(mode: ScreenSort): Comparator<ScreenRow> = when (mode) {
            ScreenSort.CHANGE -> nullsLast { it.changePercent }
            ScreenSort.PE -> nullsLast { it.pe }
            ScreenSort.YIELD -> nullsLast { it.yield }
            ScreenSort.MARKET_CAP -> nullsLast { it.marketCap }
            // Alphabetical, with a symbol whose sector is unknown after every known one.
            ScreenSort.SECTOR -> compareBy<ScreenRow>({ it.sector == null }, { it.sector ?: "" })
            ScreenSort.NAME -> compareBy { it.display }
        }
        val primary = by(mode)
        return rows.sortedWith(if (mode == ScreenSort.NAME) primary else primary.thenBy { it.display })
    }

    /** Descending by [selector], with a missing figure after every known one. */
    private fun nullsLast(selector: (ScreenRow) -> Double?): Comparator<ScreenRow> =
        Comparator { a, b ->
            val x = selector(a)
            val y = selector(b)
            when {
                x == null && y == null -> 0
                x == null -> 1
                y == null -> -1
                else -> y.compareTo(x)
            }
        }
}
