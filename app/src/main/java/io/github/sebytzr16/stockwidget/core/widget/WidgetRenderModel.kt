package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.MoverCategory
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.WidgetTheme
import io.github.sebytzr16.stockwidget.core.moversKey
import io.github.sebytzr16.stockwidget.core.orderedWatchItems
import io.github.sebytzr16.stockwidget.core.resolveWidgetSymbols
import kotlin.math.pow
import kotlin.math.roundToInt

fun UserData.widgetConfigFor(id: Int, kind: WidgetKind): WidgetConfig {
    val stored = widgetConfigs[id]
    if (stored == null) {
        val default = WidgetConfig.defaultSource(kind)
        val source = if (default is WidgetSource.Symbols) widgets[id]?.let { WidgetSource.Symbols(it) } ?: default
        else default
        val fresh = WidgetConfig.create(id, kind, source)
        return fresh.copy(appearance = fresh.appearance.copy(theme = widgetThemes[id] ?: WidgetTheme.SYSTEM))
    }
    return upgradeLegacyWidgetConfig(stored, kind)
}

data class WidgetQuoteRow(val symbol: String, val name: String?, val quote: Quote?) {
    /**
     * The name (or [fallback]) to show while the row has no price to render: an "O — · P —"
     * detail line would be noise for a symbol that was just added or is offline.
     */
    fun nameOrLoading(fallback: String): String? =
        if (quote == null || !quote.hasPrice) name ?: fallback else null
}

data class WidgetRenderModel(
    val rows: List<WidgetQuoteRow>,
    val fields: Set<WidgetField>,
    val appearance: WidgetAppearance,
    val portfolioSummary: Boolean,
    val moversUnavailable: Boolean,
) {
    val showChart: Boolean get() = appearance.showChart && WidgetField.CHART in fields
}

val widgetDetailFields = setOf(
    WidgetField.OPEN, WidgetField.PREV_CLOSE, WidgetField.HIGH_LOW, WidgetField.VOLUME, WidgetField.MARKET_STATUS,
)

fun WidgetKind.symbolLimit(): Int = when (this) {
    WidgetKind.SINGLE, WidgetKind.CHART, WidgetKind.TILE -> 1
    WidgetKind.TWO, WidgetKind.PORTFOLIO -> 2
    WidgetKind.STRIP -> 4
    WidgetKind.LIST, WidgetKind.LEGACY_UNKNOWN -> Int.MAX_VALUE
}

fun WidgetConfig.supportedFields(): Set<WidgetField> {
    val quote = setOf(WidgetField.PRICE, WidgetField.CHANGE_ABS, WidgetField.CHANGE_PCT)
    return when {
        kind == WidgetKind.PORTFOLIO && source == WidgetSource.Portfolio ->
            WidgetPresets.forKind(kind)!!.fields
        kind == WidgetKind.STRIP || kind == WidgetKind.TILE -> quote
        else -> quote + widgetDetailFields + setOf(WidgetField.CHART, WidgetField.TIMESTAMP)
    }
}

fun widgetRenderModel(
    config: WidgetConfig,
    user: UserData,
    market: MarketData,
): WidgetRenderModel {
    val portfolioSummary = config.kind == WidgetKind.PORTFOLIO && config.source == WidgetSource.Portfolio
    val movers = config.source as? WidgetSource.Movers
    val symbols = when (val source = config.source) {
        is WidgetSource.Symbols -> source.symbols
        // A named list (2A): the widget's own list, falling back like the app's selector.
        is WidgetSource.Watchlist -> resolveWidgetSymbols(user, config)
        WidgetSource.Portfolio -> if (portfolioSummary) emptyList() else user.holdings.keys.toList()
        WidgetSource.Indices -> user.settings.indices
        is WidgetSource.Movers -> moverSymbols(user, market, source.category)
    }
    // List rows follow the app's sort and pins; a movers list keeps the provider's ranking.
    val ordered = if (config.kind == WidgetKind.LIST && movers == null) {
        val bySymbol = user.items.associateBy { it.symbol }
        val listed = symbols.distinct().map { bySymbol[it] ?: WatchItem(it, it) }
        user.orderedWatchItems(market, listed).map { it.symbol }
    } else {
        symbols
    }
    val names = user.items.associate { it.symbol to it.name }
    val rows = ordered.distinct().take(config.kind.symbolLimit()).map { WidgetQuoteRow(it, names[it], market.quotes[it]) }
    return WidgetRenderModel(
        rows,
        config.fields.intersect(config.supportedFields()),
        config.appearance,
        portfolioSummary,
        movers != null && rows.isEmpty(),
    )
}

/** The cached movers symbols for a widget's stored category, in the provider's order. */
private fun moverSymbols(user: UserData, market: MarketData, category: String): List<String> {
    val parsed = MoverCategory.of(category) ?: MoverCategory.GAINERS
    return market.movers[moversKey(user.settings.moversRegion, parsed)]?.items?.map { it.symbol }.orEmpty()
}

fun contrastRatio(foreground: Int, background: Int): Double {
    fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val component = ((color ushr shift) and 255) / 255.0
            return if (component <= 0.04045) component / 12.92 else ((component + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
    val a = luminance(compositeWidgetColor(foreground, background))
    val b = luminance(background)
    return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}

fun compositeWidgetColor(over: Int, under: Int): Int {
    val alpha = (over ushr 24) / 255.0
    fun channel(shift: Int): Int {
        val top = (over ushr shift) and 255
        val bottom = (under ushr shift) and 255
        return (top * alpha + bottom * (1 - alpha)).roundToInt() shl shift
    }
    return 0xFF000000.toInt() or channel(16) or channel(8) or channel(0)
}

/**
 * The opaque color a widget paints behind its content: the chosen background (or the theme
 * surface) at [opacity] percent, composited over the theme surface.
 *
 * Keeping the painted surface opaque is what makes [contrastRatio] meaningful: a translucent
 * color would otherwise be judged against the theme while the wallpaper really showed through,
 * so unreadable combinations passed the 4.5 guard. With the scrim the contrast check sees
 * exactly what the launcher draws.
 */
fun widgetSurfaceColor(backgroundArgb: Int?, opacity: Int, themeSurface: Int): Int {
    val color = backgroundArgb ?: themeSurface
    val alpha = ((color ushr 24) * (opacity.coerceIn(0, 100) / 100.0)).roundToInt()
    return compositeWidgetColor((color and 0x00FFFFFF) or (alpha shl 24), themeSurface)
}

/**
 * True when a SYSTEM-themed widget must keep the layout's day/night text color.
 *
 * From Android 12 on, [android.widget.RemoteViews.setColorInt] caches a light and a dark color
 * and the launcher picks one when the system theme changes. Before that (minSdk 26) the launcher
 * only re-applies the cached RemoteViews, so a color baked at render time keeps the old palette
 * over the new night background. Leaving the color to the resources there matches the 1.1.2
 * widgets and follows the theme without a refresh.
 */
fun keepsResourceTextColor(theme: WidgetTheme, customColors: Boolean, sdkInt: Int, trend: Boolean?): Boolean =
    theme == WidgetTheme.SYSTEM && !customColors && trend == null && sdkInt < 31

fun readableWidgetText(requested: Int?, background: Int, themeText: Int): Int {
    if (requested != null && contrastRatio(requested, background) >= 4.5) return requested
    if (contrastRatio(themeText, background) >= 4.5) return themeText
    val black = 0xFF000000.toInt()
    return if (contrastRatio(black, background) >= 4.5) black else 0xFFFFFFFF.toInt()
}
