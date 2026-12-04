package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.WidgetTheme

/**
 * What a widget shows, in a form the data layer can save and test without Android.
 *
 * This mirrors the seven RemoteViews providers in `widget/Widgets.kt` (same names, mapped by
 * name) but lives in `core` so it is plain Kotlin. [LEGACY_UNKNOWN] is only used for configs
 * migrated from the pre-config data, where the provider that owns an app widget id is not
 * known while decoding: the widget host resolves the real kind from AppWidgetManager when it
 * updates that id and upgrades the config then ([upgradeLegacyWidgetConfig]). No other kind is
 * ever guessed at decode time.
 */
enum class WidgetKind { LIST, SINGLE, TWO, STRIP, PORTFOLIO, CHART, TILE, LEGACY_UNKNOWN }

/** The pieces of data a widget can display. */
enum class WidgetField {
    PRICE, CHANGE_ABS, CHANGE_PCT,
    /** All-time gain of the portfolio, as an amount or a percentage (see `Portfolio.Summary.gain`). */
    GAIN_ABS, GAIN_PCT,
    OPEN, PREV_CLOSE, HIGH_LOW, VOLUME, MARKET_STATUS, CHART, TIMESTAMP,
}

/** Rows either keep the current spacing or tighten it for small widgets. */
enum class WidgetDensity { COMFORTABLE, COMPACT }

/** Where a widget's symbols come from. */
sealed class WidgetSource {
    /** An explicit, ordered list of symbols (single, two-stock, strip and chart widgets). */
    data class Symbols(val symbols: List<String>) : WidgetSource()

    /** The app's watchlist, in the user's order; [id] leaves room for named lists later. */
    data class Watchlist(val id: String = "default") : WidgetSource()

    /** The user's holdings summary. */
    data object Portfolio : WidgetSource()

    /** The indices configured in settings. */
    data object Indices : WidgetSource()

    /** Today's top movers, e.g. "gainers". */
    data class Movers(val category: String = DEFAULT_CATEGORY) : WidgetSource() {
        companion object {
            /** Category a movers widget starts with, and the fallback for a blank stored one. */
            const val DEFAULT_CATEGORY = "gainers"
        }
    }
}

/**
 * A widget's own look. Null colors mean "use the app's themed resources", which is today's
 * behaviour; opacity is a percentage and textScale is a multiplier clamped to
 * [MIN_TEXT_SCALE]..[MAX_TEXT_SCALE] when decoded.
 */
data class WidgetAppearance(
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val backgroundArgb: Int? = null,
    val textArgb: Int? = null,
    val opacity: Int = 100,
    val cornerRadiusDp: Int = DEFAULT_CORNER_RADIUS_DP,
    val textScale: Float = 1f,
    val density: WidgetDensity = WidgetDensity.COMFORTABLE,
    val showChart: Boolean = true,
) {
    companion object {
        /** Matches `dimen/widget_radius`, the corner radius every widget background uses today. */
        const val DEFAULT_CORNER_RADIUS_DP = 24
        const val MIN_TEXT_SCALE = 0.5f
        const val MAX_TEXT_SCALE = 2f
    }
}

/**
 * The full, versioned configuration of one placed widget, keyed by its app widget id.
 *
 * [version] is the schema version of this object, not the app version. Decoders keep a config
 * they don't understand verbatim (see `UserData.widgetConfigsRaw`) and never rewrite it.
 */
data class WidgetConfig(
    val version: Int = CURRENT_VERSION,
    val appWidgetId: Int,
    val kind: WidgetKind,
    val source: WidgetSource,
    val fields: Set<WidgetField> = emptySet(),
    val appearance: WidgetAppearance = WidgetAppearance(),
    val presetId: String? = null,
) {
    companion object {
        const val CURRENT_VERSION = 2

        /** A config for a freshly placed widget, laid out exactly like the current release. */
        fun create(appWidgetId: Int, kind: WidgetKind, source: WidgetSource = defaultSource(kind)): WidgetConfig {
            val preset = WidgetPresets.forKind(kind)
            return WidgetConfig(
                appWidgetId = appWidgetId,
                kind = kind,
                source = source,
                fields = preset?.fields ?: emptySet(),
                appearance = preset?.appearance ?: WidgetAppearance(showChart = false),
                presetId = preset?.id,
            )
        }

        /** The source a widget of [kind] starts with; callers override it when they have picks. */
        fun defaultSource(kind: WidgetKind): WidgetSource = when (kind) {
            WidgetKind.LIST -> WidgetSource.Watchlist()
            WidgetKind.PORTFOLIO -> WidgetSource.Portfolio
            else -> WidgetSource.Symbols(emptyList())
        }
    }
}

/**
 * Fills in the kind of a config migrated from pre-config data once the launcher reports which
 * provider owns its id, rebuilding the preset fields and look (theme aside, which the user
 * picked) so the config reproduces the 1.1.2 widget. Configs of a known kind and
 * [WidgetKind.LEGACY_UNKNOWN] targets are returned unchanged.
 */
fun upgradeLegacyWidgetConfig(config: WidgetConfig, kind: WidgetKind): WidgetConfig {
    if (config.kind != WidgetKind.LEGACY_UNKNOWN || kind == WidgetKind.LEGACY_UNKNOWN) return config
    val preset = WidgetPresets.forKind(kind) ?: return config
    val source = when {
        kind == WidgetKind.PORTFOLIO -> WidgetSource.Portfolio
        kind == WidgetKind.LIST && (config.source as? WidgetSource.Symbols)?.symbols.isNullOrEmpty() ->
            WidgetSource.Watchlist()
        else -> config.source
    }
    return config.copy(
        kind = kind,
        source = source,
        fields = preset.fields,
        appearance = preset.appearance.copy(theme = config.appearance.theme),
        presetId = preset.id,
    )
}

/**
 * Moves configs to the ids a restored widget got from the launcher. Ids without a new id are
 * dropped (that widget no longer exists) and moved configs get their appWidgetId updated.
 */
fun remapWidgetConfigs(configs: Map<Int, WidgetConfig>, oldIds: IntArray, newIds: IntArray): Map<Int, WidgetConfig> {
    val moved = oldIds.indices.mapNotNull { i ->
        configs[oldIds[i]]?.let { config -> newIds.getOrNull(i)?.let { newId -> newId to config.copy(appWidgetId = newId) } }
    }
    return configs - oldIds.toSet() + moved
}

/** Drops the configs of deleted widgets. */
fun removeWidgetConfigs(configs: Map<Int, WidgetConfig>, ids: Collection<Int>): Map<Int, WidgetConfig> =
    configs - ids.toSet()
