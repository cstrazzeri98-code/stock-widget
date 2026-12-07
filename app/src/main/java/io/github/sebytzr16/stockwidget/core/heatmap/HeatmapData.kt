package io.github.sebytzr16.stockwidget.core.heatmap

import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Sectors
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.core.displaySymbol

/** Which symbols the heatmap shows. */
enum class HeatmapScope { ACTIVE, ALL, INDICES, SECTORS }

/** One heatmap cell before layout: what to show, its move and its relative weight. */
data class HeatmapEntry(
    val symbol: String,
    val label: String,
    /** Today's move in percent; null when the quote or previous close is unavailable. */
    val changePercent: Double?,
    val weight: Double,
)

/** Builds heatmap entries from cached data only; it never fetches. */
object HeatmapData {

    /**
     * The cells for [scope]. [sectorLabel] resolves a sector ETF to its translated name on the
     * SECTORS scope; the UI passes one backed by string resources, and tests pass null to keep
     * this class free of Android. Without it the ETF's own name or ticker is shown.
     */
    fun entries(
        u: UserData,
        m: MarketData,
        scope: HeatmapScope,
        sectorLabel: (String) -> String? = { null },
    ): List<HeatmapEntry> {
        val symbols = when (scope) {
            HeatmapScope.ACTIVE -> u.activeWatchlist().symbols
            HeatmapScope.ALL -> u.watchlists.flatMap { it.symbols }
            HeatmapScope.INDICES -> u.settings.indices
            HeatmapScope.SECTORS -> Sectors.SYMBOLS
        }.distinct()
        return symbols.map { symbol ->
            val quote = m.quotes[symbol]
            HeatmapEntry(
                symbol = symbol,
                // The lists show the ticker so a long company name is never cut off; index cells
                // keep their own short name, including one the quote cached from the provider.
                label = when (scope) {
                    HeatmapScope.ACTIVE, HeatmapScope.ALL -> displaySymbol(symbol)
                    HeatmapScope.INDICES -> fallbackLabel(symbol, quote)
                    HeatmapScope.SECTORS -> sectorLabel(symbol) ?: fallbackLabel(symbol, quote)
                },
                changePercent = quote?.changePercent,
                // Equal cells: the chart response does not report market cap, so weighting by
                // it would silently shrink or drop quote-less symbols into untappable tiles.
                weight = 1.0,
            )
        }
    }

    private fun fallbackLabel(symbol: String, quote: Quote?): String =
        Indices.short(symbol) ?: quote?.name?.takeIf { it.isNotBlank() } ?: displaySymbol(symbol)
}
