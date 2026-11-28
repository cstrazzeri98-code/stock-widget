package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig

/** A point in a price series: epoch millis and price. */
data class PricePoint(val time: Long, val price: Double)

/** A trading window in epoch millis. */
data class Session(val start: Long, val end: Long) {
    operator fun contains(t: Long): Boolean = t >= start && t < end
}

/**
 * The latest quote for a symbol plus today's regular-session series. A single Yahoo chart
 * call fills all of it, and it's cached so the app and widgets render instantly, offline.
 */
data class Quote(
    val symbol: String,
    val name: String = symbol,
    val price: Double = 0.0,
    val previousClose: Double? = null,
    val open: Double? = null,
    val dayHigh: Double? = null,
    val dayLow: Double? = null,
    val volume: Long? = null,
    val yearHigh: Double? = null,
    val yearLow: Double? = null,
    /** Yahoo currency code; minor units are kept as reported (e.g. "GBp" for pence). */
    val currency: String = "",
    val exchange: String = "",
    /** Yahoo instrument type: EQUITY, ETF, INDEX, CRYPTOCURRENCY, CURRENCY, FUTURE, … */
    val type: String = "",
    /** Decimals Yahoo suggests for this instrument; -1 when unknown. */
    val priceHint: Int = -1,
    val marketTime: Long = 0L,
    val fetchedAt: Long = 0L,
    val gmtOffsetSec: Int = 0,
    val pre: Session? = null,
    val regular: Session? = null,
    val post: Session? = null,
    /** Latest pre-market or after-hours price, when the exchange reports one. */
    val extPrice: Double? = null,
    val extTime: Long = 0L,
    /** Today's regular-session prices, downsampled for storage. */
    val intraday: List<PricePoint> = emptyList(),
) {
    val hasPrice: Boolean get() = price.isFinite() && price > 0.0

    /** Change vs. the previous close, the same baseline Yahoo, Google and brokers use. */
    val change: Double?
        get() = previousClose?.takeIf { hasPrice && it.isFinite() && it > 0.0 }?.let { price - it }
    val changePercent: Double? get() = previousClose?.let { close -> change?.let { it / close * 100.0 } }
    val isUp: Boolean get() = change?.let { it >= 0.0 } ?: true

    val isCrypto: Boolean get() = type == "CRYPTOCURRENCY"
    val isCurrency: Boolean get() = type == "CURRENCY"
    val isIndex: Boolean get() = type == "INDEX" || symbol.startsWith("^") || Indices.isCatalogIndex(symbol)
    val displaySymbol: String get() = displaySymbol(symbol)
}

/** Ticker for display: index tickers like "^GSPC" show without the caret. */
fun displaySymbol(symbol: String): String = symbol.removePrefix("^").uppercase()

data class WatchItem(val symbol: String, val name: String, val pinned: Boolean = false)

/** A position snapshot. Legacy snapshots use quote units until a cost currency is known. */
data class Holding(
    val shares: Double,
    val avgCost: Double,
    val quantityExact: java.math.BigDecimal? = null,
    val averageCostExact: java.math.BigDecimal? = null,
    /** When known, average cost is expressed in this major currency. */
    val costCurrency: String = "",
    val containsEstimates: Boolean = false,
    val hasInconsistency: Boolean = false,
) {
    fun costInQuoteUnits(quoteCurrency: String): java.math.BigDecimal {
        val cost = averageCostExact ?: avgCost.toBigDecimal()
        val unit = Currencies.unit(quoteCurrency)
        return if (costCurrency.isNotBlank() && costCurrency == unit.major) cost.divide(unit.factor.toBigDecimal())
        else cost
    }
}

enum class AlertKind { ABOVE, BELOW, MOVE }

data class PriceAlert(
    val id: Long,
    val symbol: String,
    val kind: AlertKind,
    /** A price for ABOVE/BELOW, a percentage for MOVE. */
    val value: Double,
    val enabled: Boolean = true,
    /** Exchange-local day a MOVE alert last fired, so it fires at most once a day. */
    val lastFiredDay: String? = null,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** A widget's own look: follow the app (SYSTEM) or force light, dark or pure black. */
enum class WidgetTheme { SYSTEM, LIGHT, DARK, BLACK }

enum class SortMode { CUSTOM, NAME, CHANGE, PRICE, VALUE }

/** How fast the home index ticker scrolls, in device-independent pixels per second. */
enum class IndexTickerSpeed(val dpPerSecond: Float) {
    SLOW(12f),
    NORMAL(24f),
    FAST(40f),
}

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val pureBlack: Boolean = false,
    val dynamicColor: Boolean = false,
    val refreshMinutes: Int = 30,
    val onlyWhenOpen: Boolean = true,
    val extendedHours: Boolean = true,
    val alertsEnabled: Boolean = true,
    /** Currency portfolio totals are shown in; empty until first launch picks the device's. */
    val homeCurrency: String = "",
    val sort: SortMode = SortMode.CUSTOM,
    val indices: List<String> = DEFAULT_INDICES,
    /** Slowly scrolls the index row above the watchlist. */
    val indexTickerEnabled: Boolean = true,
    val indexTickerSpeed: IndexTickerSpeed = IndexTickerSpeed.SLOW,
    /** The home-screen movers strip; on by default, all provider categories shown. */
    val moversEnabled: Boolean = true,
    val moversRegion: MoverRegion = MoverRegion.US,
    val moversCategories: List<MoverCategory> = DEFAULT_MOVERS_CATEGORIES,
) {
    companion object {
        val DEFAULT_INDICES = listOf("^GSPC", "^IXIC", "^DJI")

        /**
         * Categories shown in this order by default. Trending comes last because Yahoo's
         * trending endpoint returns symbols only, so a strip that starts there would open with
         * a row of empty change columns; the screeners always carry price and change.
         */
        val DEFAULT_MOVERS_CATEGORIES = listOf(
            MoverCategory.GAINERS,
            MoverCategory.LOSERS,
            MoverCategory.MOST_ACTIVE,
            MoverCategory.TRENDING,
        )
    }
}

/** Everything the user owns. Small, and saved whenever it changes. */
data class UserData(
    val items: List<WatchItem> = emptyList(),
    val holdings: Map<String, Holding> = emptyMap(),
    val alerts: List<PriceAlert> = emptyList(),
    val notes: Map<String, String> = emptyMap(),
    /** Widget id to the symbols it shows (single, two-stock, strip and chart widgets). */
    val widgets: Map<Int, List<String>> = emptyMap(),
    val settings: Settings = Settings(),
    /** Widget id to its theme; widgets not listed follow the app. */
    val widgetThemes: Map<Int, WidgetTheme> = emptyMap(),
    /** Widget id to its versioned configuration (see core/widget/WidgetConfig.kt). */
    val widgetConfigs: Map<Int, WidgetConfig> = emptyMap(),
    /**
     * Raw JSON of widget configs this build cannot decode, kept verbatim and written back
     * unchanged so upgrading again never loses that widget's settings: entries written by a
     * newer app version, and entries whose source or shape this build does not understand.
     * Such ids are read-only here (see `core/widget/WidgetConfigUpdates.kt`).
     */
    val widgetConfigsRaw: Map<Int, String> = emptyMap(),
    /** Named lists of symbols in the user's order; [items] holds their per-symbol data. */
    val watchlists: List<Watchlist> = listOf(defaultWatchlist(items)),
    /** The list the app shows; falls back to the first list when the id is unknown. */
    val activeWatchlistId: String = DEFAULT_WATCHLIST_ID,
)

/** The last fetched market data. Rebuilt on every refresh. */
data class MarketData(
    val quotes: Map<String, Quote> = emptyMap(),
    /** Exchange rates keyed like "USDEUR": how many EUR one USD buys. */
    val fx: Map<String, Double> = emptyMap(),
    val lastSuccess: Long = 0L,
    val lastAttempt: Long = 0L,
    val lastError: String? = null,
    /** Movers lists keyed by region and category (see [moversKey]); cached with the quotes. */
    val movers: Map<String, MoversSnapshot> = emptyMap(),
)

data class SearchResult(val symbol: String, val name: String, val exchange: String, val type: String)

data class NewsItem(val title: String, val publisher: String, val link: String, val time: Long)

/** Detail-screen chart ranges and the Yahoo range/interval that backs each. */
enum class ChartRange(val label: String, val range: String, val interval: String) {
    D1("1D", "1d", "5m"),
    W1("1W", "5d", "15m"),
    M1("1M", "1mo", "60m"),
    M3("3M", "3mo", "1d"),
    M6("6M", "6mo", "1d"),
    YTD("YTD", "ytd", "1d"),
    Y1("1Y", "1y", "1d"),
    Y5("5Y", "5y", "1wk"),
    MAX("Max", "max", "1mo"),
}

/** A chart for one range: its points and the price its change is measured from. */
data class RangeSeries(val points: List<PricePoint>, val reference: Double?)
