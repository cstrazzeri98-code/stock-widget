package io.github.sebytzr16.stockwidget.core.heatmap

import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.activeWatchlist
import io.github.sebytzr16.stockwidget.core.displaySymbol

/** Which symbols the heatmap shows. */
enum class HeatmapScope { ACTIVE, ALL, INDICES }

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

    fun entries(u: UserData, m: MarketData, scope: HeatmapScope): List<HeatmapEntry> {
        val symbols = when (scope) {
            HeatmapScope.ACTIVE -> u.activeWatchlist().symbols
            HeatmapScope.ALL -> u.watchlists.flatMap { it.symbols }
            HeatmapScope.INDICES -> u.settings.indices
        }.distinct()
        return symbols.map { symbol ->
            val quote = m.quotes[symbol]
            HeatmapEntry(
                symbol = symbol,
                label = Indices.short(symbol) ?: quote?.name?.takeIf { it.isNotBlank() } ?: displaySymbol(symbol),
                changePercent = quote?.changePercent,
                // Equal cells: the chart response does not report market cap, so weighting by
                // it would silently shrink or drop quote-less symbols into untappable tiles.
                weight = 1.0,
            )
        }
    }
}
