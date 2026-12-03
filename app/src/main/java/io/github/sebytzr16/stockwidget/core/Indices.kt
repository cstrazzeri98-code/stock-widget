package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.R
import java.util.Locale

/** Popular indices: surfaced first in search and offered for the indices strip. */
object Indices {

    data class Info(val symbol: String, val name: String, val short: String, val keywords: List<String>)

    val POPULAR = listOf(
        Info("^GSPC", "S&P 500", "S&P 500", listOf("s&p", "sp", "sp500", "s&p 500", "spx", "500")),
        Info("^IXIC", "NASDAQ Composite", "NASDAQ", listOf("nasdaq", "ixic", "composite")),
        Info("^DJI", "Dow Jones Industrial Average", "Dow", listOf("dow", "dji", "jones", "industrial")),
        Info("^RUT", "Russell 2000", "Russell 2000", listOf("russell", "rut", "2000")),
        Info("^VIX", "CBOE Volatility Index", "VIX", listOf("vix", "volatility")),
        Info("^GSPTSE", "S&P/TSX Composite", "TSX", listOf("tsx", "toronto", "canada", "s&p/tsx", "gsptse")),
        Info("^FTSE", "FTSE 100", "FTSE 100", listOf("ftse", "footsie", "uk 100")),
        Info("^GDAXI", "DAX", "DAX", listOf("dax", "german")),
        Info("^FCHI", "CAC 40", "CAC 40", listOf("cac", "cac 40", "french")),
        Info("^STOXX50E", "Euro Stoxx 50", "Euro Stoxx 50", listOf("stoxx", "eurostoxx", "euro stoxx")),
        Info("FTSEMIB.MI", "FTSE MIB", "FTSE MIB", listOf("mib", "ftse mib", "italy", "milan")),
        Info("^IBEX", "IBEX 35", "IBEX 35", listOf("ibex", "spain", "madrid")),
        Info("^N225", "Nikkei 225", "Nikkei", listOf("nikkei", "n225", "japan")),
        Info("^HSI", "Hang Seng", "Hang Seng", listOf("hang seng", "hsi", "hong kong")),
        Info("000001.SS", "Shanghai Composite", "Shanghai", listOf("shanghai", "sse", "china", "000001")),
        Info("^BSESN", "BSE Sensex", "Sensex", listOf("sensex", "bse", "india", "bombay")),
        Info("^NSEI", "Nifty 50", "Nifty 50", listOf("nifty", "nse", "india", "nifty 50")),
        Info("^AXJO", "S&P/ASX 200", "ASX 200", listOf("asx", "australia", "asx 200", "axjo")),
        Info("BTC-USD", "Bitcoin", "Bitcoin", listOf("btc", "bitcoin")),
    )

    fun short(symbol: String): String? = POPULAR.firstOrNull { it.symbol == symbol }?.short

    /**
     * True when [symbol] is an index in this catalog, with or without a leading caret:
     * "000001.SS" is a Shanghai index too. Bitcoin is a quote, not an index.
     */
    fun isCatalogIndex(symbol: String): Boolean {
        val s = symbol.uppercase(Locale.ROOT)
        return s != "BTC-USD" && POPULAR.any { it.symbol == s }
    }

    /**
     * Indices whose name, ticker or keyword starts with the query, so "S&P 500" reliably
     * finds ^GSPC while a company search like "spotify" doesn't surface an index.
     */
    fun matches(query: String): List<SearchResult> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.length < 2) return emptyList()
        return POPULAR.filter { idx ->
            idx.name.lowercase(Locale.ROOT).contains(q) ||
                idx.symbol.removePrefix("^").lowercase(Locale.ROOT).startsWith(q) ||
                idx.keywords.any { it.startsWith(q) }
        }.map {
            SearchResult(it.symbol, it.name, if (it.symbol == "BTC-USD") "Crypto" else "Index",
                if (it.symbol == "BTC-USD") "CRYPTOCURRENCY" else "INDEX")
        }
    }
}

/**
 * The eleven SPDR sector ETFs the sector heatmap shows, in the usual sector order. Each tracks one
 * GICS sector, so its price move stands in for the sector's today. [name] is a string resource.
 */
object Sectors {

    data class Info(val symbol: String, val name: Int)

    val ALL = listOf(
        Info("XLK", R.string.sector_technology),
        Info("XLF", R.string.sector_financials),
        Info("XLV", R.string.sector_health_care),
        Info("XLY", R.string.sector_consumer_discretionary),
        Info("XLP", R.string.sector_consumer_staples),
        Info("XLE", R.string.sector_energy),
        Info("XLI", R.string.sector_industrials),
        Info("XLU", R.string.sector_utilities),
        Info("XLRE", R.string.sector_real_estate),
        Info("XLC", R.string.sector_communication_services),
        Info("XLB", R.string.sector_materials),
    )

    val SYMBOLS: List<String> = ALL.map { it.symbol }

    fun info(symbol: String): Info? = ALL.firstOrNull { it.symbol == symbol.uppercase(Locale.ROOT) }

    /** The string resource for a sector's name, or null when [symbol] is not a sector ETF. */
    fun label(symbol: String): Int? = info(symbol)?.name
}
