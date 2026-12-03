package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.R

data class WidgetPreset(
    val id: String,
    val nameRes: Int,
    val kind: WidgetKind,
    val minWidthDp: Int,
    val minHeightDp: Int,
    val source: WidgetSource,
    val fields: Set<WidgetField>,
    val appearance: WidgetAppearance,
) {
    fun applyTo(config: WidgetConfig): WidgetConfig = config.copy(
        source = if (source is WidgetSource.Symbols && config.source is WidgetSource.Symbols) config.source else source,
        fields = fields,
        appearance = appearance,
        presetId = id,
    )
}

object WidgetPresets {
    private val quote = setOf(WidgetField.PRICE, WidgetField.CHANGE_PCT)
    private val block = quote + setOf(WidgetField.OPEN, WidgetField.PREV_CLOSE, WidgetField.CHART)
    private val timestamp = WidgetField.TIMESTAMP
    private val portfolio = setOf(
        WidgetField.PRICE, WidgetField.CHANGE_ABS, WidgetField.CHANGE_PCT,
        WidgetField.GAIN_ABS, WidgetField.GAIN_PCT, WidgetField.CHART,
    )

    private fun preset(
        id: String,
        name: Int,
        kind: WidgetKind,
        width: Int,
        height: Int,
        fields: Set<WidgetField>,
        source: WidgetSource = WidgetConfig.defaultSource(kind),
        compact: Boolean = false,
    ) = WidgetPreset(
        id, name, kind, width, height, source, fields,
        WidgetAppearance(
            showChart = WidgetField.CHART in fields,
            density = if (compact) WidgetDensity.COMPACT else WidgetDensity.COMFORTABLE,
        ),
    )

    private val defaults = listOf(
        preset("list.default", R.string.widget_name_list, WidgetKind.LIST, 250, 180, block + timestamp),
        preset("single.default", R.string.widget_name_single, WidgetKind.SINGLE, 180, 40, block),
        preset("two.default", R.string.widget_name_two, WidgetKind.TWO, 180, 110, block),
        preset("strip.default", R.string.widget_name_strip, WidgetKind.STRIP, 250, 40, quote),
        preset("portfolio.default", R.string.widget_name_portfolio, WidgetKind.PORTFOLIO, 180, 110, portfolio),
        preset("chart.default", R.string.widget_name_chart, WidgetKind.CHART, 250, 110, block + timestamp + WidgetField.CHANGE_ABS),
        preset("tile.default", R.string.widget_name_tile, WidgetKind.TILE, 110, 40, quote),
    )

    // The sizes must match res/xml/widget_*_info.xml: the launcher creates the kind's provider at
    // its declared size and the editor cannot resize a placed widget, so a preset cannot be smaller.
    // The 2×1 quote tile has its own provider and info XML (widget_tile_info.xml) at that size.
    val ALL: List<WidgetPreset> = defaults + listOf(
        preset("single.compact", R.string.widget_preset_compact, WidgetKind.SINGLE, 180, 40, quote, compact = true),
        preset("single.minimal", R.string.widget_preset_minimal, WidgetKind.SINGLE, 180, 40, setOf(WidgetField.PRICE)),
        preset("strip.indices", R.string.widget_preset_indices, WidgetKind.STRIP, 250, 40, quote, WidgetSource.Indices),
    )

    fun forKind(kind: WidgetKind): WidgetPreset? = defaults.firstOrNull { it.kind == kind }

    fun byId(id: String?): WidgetPreset? = ALL.firstOrNull { it.id == id }
}
