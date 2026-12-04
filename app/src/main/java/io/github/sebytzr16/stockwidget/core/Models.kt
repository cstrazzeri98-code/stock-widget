package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.chart.ChartBar
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.tools.SplitEvent
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import java.math.BigDecimal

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
    /** Average daily volume the source reports, when known; used by volume-spike alerts. */
    val averageVolume: Long? = null,
    val yearHigh: Double? = null,
    val yearLow: Double? = null,
    /** The 52-week high from before this refresh, so a genuine new high can be detected. */
    val yearHighPrior: Double? = null,
    /** The 52-week low from before this refresh, so a genuine new low can be detected. */
    val yearLowPrior: Double? = null,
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
    /** Provider's IANA exchange time zone, when reported. */
    val exchangeZone: String? = null,
    /** Market capitalisation in the quote currency, when the source reports it. */
    val marketCap: Double? = null,
    /** Next earnings date at the start of the exchange-local day, in epoch milliseconds. */
    val earningsDate: Long? = null,
    /** Next dividend date at the start of the exchange-local day, in epoch milliseconds. */
    val dividendDate: Long? = null,
    /** The full 1D chart from this quote's response, kept in memory only. */
    val dayChart: RangeSeries? = null,
    val shortName: String? = null,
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

/**
 * Alert kinds. [ABOVE] and [BELOW] are the original price crossings; [MOVE] is the original
 * daily move alert. The values were kept so user.json written by older builds still decodes.
 */
enum class AlertKind {
    /** Price at or above [PriceAlert.value] (spec "PRICE_ABOVE"). */
    ABOVE,
    /** Price at or below [PriceAlert.value] (spec "PRICE_BELOW"). */
    BELOW,
    /** Absolute move from the previous close of at least [PriceAlert.value] percent. */
    MOVE,
    /** Absolute move of [PriceAlert.value] percent over [PriceAlert.periodDays] days. */
    PCT_PERIOD,
    /** A new 52-week high above the pre-refresh baseline stored on the alert. */
    HIGH_52W,
    /** A new 52-week low below the pre-refresh baseline stored on the alert. */
    LOW_52W,
    /** Reminder [PriceAlert.periodDays] days before the cached [Quote.earningsDate]. */
    EARNINGS,
    /** Reminder [PriceAlert.periodDays] days before the cached [Quote.dividendDate]. */
    DIVIDEND,
    /**
     * Price crossings of a ladder: every level from [PriceAlert.ladderFrom] to
     * [PriceAlert.ladderTo] in steps of [PriceAlert.ladderStep].
     */
    LADDER,
    /**
     * Today's [Quote.volume] is at least [PriceAlert.value] times [Quote.averageVolume].
     * Fires at most once per exchange-local trading day.
     */
    VOLUME_SPIKE,
    /** Total portfolio value in the home currency at or above [PriceAlert.value]. */
    PORTFOLIO_ABOVE,
    /** Total portfolio value in the home currency at or below [PriceAlert.value]. */
    PORTFOLIO_BELOW,
    /** Absolute portfolio change from the previous close of at least [PriceAlert.value] percent. */
    PORTFOLIO_MOVE,
    /** Daily RSI(14) crosses above the level in [PriceAlert.value] (default 70). */
    RSI_ABOVE,
    /** Daily RSI(14) crosses below the level in [PriceAlert.value] (default 30). */
    RSI_BELOW,
    /** The daily MACD(12,26,9) line crosses above its signal line. */
    MACD_BULLISH,
    /** The daily MACD(12,26,9) line crosses below its signal line. */
    MACD_BEARISH,
    /** The daily close crosses above its simple moving average of [PriceAlert.value] days (50 or 200). */
    SMA_ABOVE,
    /** The daily close crosses below its simple moving average of [PriceAlert.value] days (50 or 200). */
    SMA_BELOW;

    /** True for the whole-portfolio kinds, which are stored against [PORTFOLIO_SYMBOL]. */
    val isPortfolio: Boolean
        get() = this == PORTFOLIO_ABOVE || this == PORTFOLIO_BELOW || this == PORTFOLIO_MOVE

    /** True for the technical-indicator kinds, which are evaluated on daily closes. */
    val isIndicator: Boolean
        get() = this == RSI_ABOVE || this == RSI_BELOW || this == MACD_BULLISH ||
            this == MACD_BEARISH || this == SMA_ABOVE || this == SMA_BELOW
}

/** The placeholder [PriceAlert.symbol] for portfolio-wide alerts; never a quote symbol. */
const val PORTFOLIO_SYMBOL = "__portfolio__"

data class PriceAlert(
    val id: Long,
    val symbol: String,
    val kind: AlertKind,
    /** A price for ABOVE/BELOW, a percentage for MOVE/PCT_PERIOD, days before for reminders. */
    val value: Double,
    val enabled: Boolean = true,
    /** Exchange-local day a daily kind last fired, so it fires at most once a day. */
    val lastFiredDay: String? = null,
    /** Days in the measurement window for [AlertKind.PCT_PERIOD], or days before a reminder. */
    val periodDays: Int = 0,
    /**
     * True while a price crossing is armed. It becomes false when the alert fires and turns
     * true again only after the price moves back past [threshold] by the re-arm margin.
     */
    val armed: Boolean = true,
    /** When this alert last fired (epoch millis); 0 when it never fired. */
    val lastFiredAt: Long = 0L,
    /**
     * The last known rolling extreme for [AlertKind.HIGH_52W] and [AlertKind.LOW_52W].
     * Used when the quote has no pre-refresh extreme.
     */
    val baseline: Double? = null,
    /** Exchange-local calendar dates of events already notified, encoded as epoch days. */
    val remindedEventDays: Set<Long> = emptySet(),
    /** Disables the alert after its first trigger instead of re-arming it. */
    val fireOnce: Boolean = false,
    /** First level of a [AlertKind.LADDER]; null for other kinds. */
    val ladderFrom: Double? = null,
    /** Last level of a [AlertKind.LADDER]; null for other kinds. */
    val ladderTo: Double? = null,
    /** Spacing between [AlertKind.LADDER] levels; null for other kinds. */
    val ladderStep: Double? = null,
    /** Last price seen by a [AlertKind.LADDER], used to detect the next crossing. */
    val lastPrice: Double? = null,
    /** Trade timestamp of the last accepted [AlertKind.LADDER] sample, so older quotes are ignored. */
    val lastSampleAt: Long = 0L,
    /**
     * Last observed side of an indicator kind: 1 when the measure was above its reference,
     * -1 when at or below it, 0 when not yet seen. A crossing needs a known previous side.
     */
    val indicatorSide: Int = 0,
)

/** One alert that fired, with the quote that fired it and a measured percent when relevant. */
data class AlertHit(
    val alert: PriceAlert,
    val quote: Quote,
    val percent: Double? = null,
    /** The crossed ladder level for [AlertKind.LADDER]; null for other kinds. */
    val level: Double? = null,
    /** The portfolio value in the home currency for the portfolio kinds; null otherwise. */
    val portfolioValue: Double? = null,
    /** Today's volume divided by the average volume, for [AlertKind.VOLUME_SPIKE]. */
    val volumeRatio: Double? = null,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How often an automatic backup is written to the folder the user picked. */
enum class AutoBackupFrequency { OFF, DAILY, WEEKLY }

/** A widget's own look: follow the app (SYSTEM) or force light, dark or pure black. */
enum class WidgetTheme { SYSTEM, LIGHT, DARK, BLACK }

enum class SortMode { CUSTOM, NAME, CHANGE, PRICE, VALUE }

/** The secondary figure shown under the price on each home watchlist row. */
enum class WatchColumn { DAY_CHANGE, MARKET_CAP, PE, DIVIDEND_YIELD, VOLUME, RANGE_52W }

/** How fast the market ticker strips scroll, in device-independent pixels per second. */
enum class IndexTickerSpeed(val dpPerSecond: Float) {
    SLOW(12f),
    NORMAL(24f),
    FAST(40f),
}

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val pureBlack: Boolean = false,
    val dynamicColor: Boolean = false,
    /** Background refresh: 0 = live, 5 = five-minute chain, otherwise a periodic interval. */
    val refreshMinutes: Int = 30,
    val onlyWhenOpen: Boolean = true,
    val extendedHours: Boolean = true,
    val alertsEnabled: Boolean = true,
    /** Currency portfolio totals are shown in; empty until first launch picks the device's. */
    val homeCurrency: String = "",
    val sort: SortMode = SortMode.CUSTOM,
    /** The secondary metric under each home row's price; [WatchColumn.DAY_CHANGE] is the original. */
    val watchColumn: WatchColumn = WatchColumn.DAY_CHANGE,
    /** The index cards above the list, in the user's order; see [Settings.DEFAULT_INDICES]. */
    val indices: List<String> = DEFAULT_INDICES,
    /** Automatically scrolls the index cards when enabled. */
    val indexTickerEnabled: Boolean = false,
    val indexTickerSpeed: IndexTickerSpeed = IndexTickerSpeed.SLOW,
    /** The home-screen movers strip; on by default, all provider categories shown. */
    val moversEnabled: Boolean = true,
    val moversRegion: MoverRegion = MoverRegion.US,
    val moversCategories: List<MoverCategory> = DEFAULT_MOVERS_CATEGORIES,
    /** Hides balances, quantities, costs and returns in the app, widgets and previews. */
    val privacyMask: Boolean = false,
    /** Last CSV column mapping: CsvField name to header name. */
    val csvMapping: Map<String, String> = emptyMap(),
    val chartStyle: ChartStyle = ChartStyle(),
    /** Automatic backups: off by default, so no new storage is written without consent. */
    val autoBackup: AutoBackupFrequency = AutoBackupFrequency.OFF,
    /** Content URI of the folder auto-backups are written to; empty until the user picks one. */
    val autoBackupFolder: String = "",
    /** Epoch millis of the last auto-backup attempt; 0 when it never ran. */
    val autoBackupLastAt: Long = 0L,
    /** Whether the last auto-backup attempt succeeded. */
    val autoBackupLastOk: Boolean = false,
    /** File name of the last successful auto-backup; empty when there is none. */
    val autoBackupLastName: String = "",
    val appLockEnabled: Boolean = false,
    val hideAppContent: Boolean = false,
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
    /** Raw widget configs waiting for an installed id or an explicit launcher remap. */
    val detachedWidgetIds: Set<Int> = emptySet(),
    /**
     * Symbols whose dividends are reinvested automatically (DRIP). Kept here rather than on
     * [Holding] because holdings are rebuilt from the ledger on every save. Empty by default.
     */
    val dripSymbols: Set<String> = emptySet(),
    val portfolioBenchmark: String? = null,
    val portfolioTargets: Map<String, BigDecimal> = emptyMap(),
    /** Alert rows from a newer build, kept in their original format and never evaluated. */
    val unknownAlerts: List<UnknownAlert> = emptyList(),
)

/** The original alert object and its reserved ID, when it has a positive integer ID. */
data class UnknownAlert(val json: String, val id: Long?)

internal fun UserData.alertIds(): Set<Long> =
    alerts.mapTo(mutableSetOf()) { it.id } + unknownAlerts.mapNotNull { it.id }

internal fun nextAlertId(usedIds: Set<Long>): Long {
    val highest = usedIds.maxOrNull()?.coerceAtLeast(0L) ?: 0L
    if (highest < Long.MAX_VALUE) return highest + 1L
    return generateSequence(1L) { it + 1L }.first { it !in usedIds }
}

/** The last fetched market data. Rebuilt on every refresh. */
data class MarketData(
    val quotes: Map<String, Quote> = emptyMap(),
    /** Exchange rates keyed like "USDEUR": how many EUR one USD buys. */
    val fx: Map<String, Double> = emptyMap(),
    /** When each [fx] pair was cached (epoch millis); a key missing here has no known time. */
    val fxAt: Map<String, Long> = emptyMap(),
    val lastSuccess: Long = 0L,
    val lastAttempt: Long = 0L,
    val lastError: String? = null,
    /** Movers lists keyed by region and category (see [moversKey]); cached with the quotes. */
    val movers: Map<String, MoversSnapshot> = emptyMap(),
    /** Dividend and split events keyed by symbol, cached for a day (see core/tools/MarketEvents.kt). */
    val events: Map<String, io.github.sebytzr16.stockwidget.core.tools.EventsSnapshot> = emptyMap(),
    /**
     * Daily closes per symbol, used by [AlertKind.PCT_PERIOD] without a network call at check
     * time. Filled by a normal refresh for symbols that have a period alert.
     */
    val dailyCloses: Map<String, List<PricePoint>> = emptyMap(),
    /** Fundamentals keyed by symbol, fetched lazily and kept for a day (see Repository). */
    val fundamentals: Map<String, Fundamentals> = emptyMap(),
)

data class SearchResult(val symbol: String, val name: String, val exchange: String, val type: String)

/** What kind of story a news item is; drives the detail and feed category filters. */
enum class NewsCategory { NEWS, OFFICIAL, INSIDER, ANALYST_RUMOR }

/**
 * One news story. Everything beyond the headline, publisher, link and time is optional:
 * older cached items and sources without thumbnails or tickers still decode and render.
 */
data class NewsItem(
    val title: String,
    val publisher: String,
    val link: String,
    val time: Long,
    /** The source's stable id (Yahoo's uuid); empty when it has none. */
    val id: String = "",
    /** The source's short teaser, when it provides one. */
    val summary: String? = null,
    val thumbnailUrl: String? = null,
    val thumbnailWidth: Int = 0,
    val thumbnailHeight: Int = 0,
    val category: NewsCategory = NewsCategory.NEWS,
    /** Publisher domain, e.g. "reuters.com"; null when it cannot be read from the link. */
    val sourceUrl: String? = null,
    /** Symbols the story is tagged with. */
    val relatedSymbols: List<String> = emptyList(),
    /** Other publishers that carried the same story, filled in by deduplication. */
    val alsoReportedBy: List<String> = emptyList(),
    /** True when the category rests on rumor wording alone, so the UI labels it unverified. */
    val isUnverified: Boolean = false,
) {
    /** The publisher as shown to the reader; kept as a name so old call sites keep working. */
    val sourceName: String get() = publisher
}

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

/**
 * A chart for one range: its points, the price its change is measured from, and its quote
 * currency. [bars] holds the same periods with their open, high, low and volume when the
 * provider reports them; older cached series and providers that only give closes leave it
 * empty and still draw a line.
 */
data class RangeSeries(
    val points: List<PricePoint>,
    val reference: Double?,
    val currency: String = "",
    val bars: List<ChartBar> = emptyList(),
    /** The latest pre-market or after-hours price and its time, on a one-day chart. */
    val extPrice: Double? = null,
    val extTime: Long = 0L,
    val splits: List<SplitEvent> = emptyList(),
    /** Time at which Yahoo sampled the last daily bar, when its session was still in progress. */
    val provisionalLastBarAt: Long? = null,
)
