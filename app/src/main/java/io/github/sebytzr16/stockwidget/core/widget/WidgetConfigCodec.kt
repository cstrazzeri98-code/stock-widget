package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.WidgetTheme
import org.json.JSONArray
import org.json.JSONObject

/**
 * Hand-written JSON for [WidgetConfig], in the same spirit as `core/Codec`: short keys, no
 * reflection. Field names are spelled out in full because changes at this layer must stay
 * readable forever:
 *
 * ```
 * "widgetConfigs": {
 *   "42": {
 *     "v": 2,                          // WidgetConfig.version
 *     "k": "SINGLE",                   // WidgetKind.name
 *     "src": {"t":"symbols","l":["AAPL"]},   // t: symbols|watchlist|portfolio|indices|movers
 *     "f": ["PRICE","CHANGE_PCT"],     // WidgetField.name, declaration order
 *     "a": {"theme":"DARK","bg":-16777216,"fg":-1,"op":100,"r":24,"scale":1.0,"d":"COMPACT","chart":true},
 *     "preset": "single.default"
 *   }
 * }
 * ```
 *
 * Decoding is deliberately forgiving about missing optional keys, unknown enum names (fields,
 * appearance settings) and a blank movers category. It only returns null for a config whose
 * source it cannot represent at all; the caller keeps such an entry verbatim in
 * `UserData.widgetConfigsRaw`, so one broken or newer entry never destroys the others.
 */
object WidgetConfigCodec {

    fun encode(config: WidgetConfig): JSONObject = JSONObject().apply {
        put("v", config.version)
        put("k", config.kind.name)
        put("src", encodeSource(config.source))
        put("f", JSONArray().apply {
            WidgetField.entries.filter { it in config.fields }.forEach { put(it.name) }
        })
        put("a", encodeAppearance(config.appearance))
        if (config.presetId != null) put("preset", config.presetId)
    }

    /**
     * Reads one entry; null means this build cannot represent the config, and the caller must
     * keep its JSON to write it back unchanged.
     */
    fun decode(appWidgetId: Int, o: JSONObject): WidgetConfig? {
        val kind = enumOrNull<WidgetKind>(o.optString("k")) ?: WidgetKind.LEGACY_UNKNOWN
        val source = decodeSource(o.optJSONObject("src")) ?: return null
        val fieldsJson = o.optJSONArray("f")
        val fields = if (fieldsJson == null) {
            WidgetPresets.forKind(kind)?.fields ?: emptySet()
        } else {
            (0 until fieldsJson.length()).mapNotNull { enumOrNull<WidgetField>(fieldsJson.optString(it)) }.toSet()
        }
        return migrate(
            WidgetConfig(
                version = o.optInt("v", WidgetConfig.CURRENT_VERSION),
                appWidgetId = appWidgetId,
                kind = kind,
                source = source,
                fields = fields,
                appearance = decodeAppearance(o.optJSONObject("a"), kind),
                presetId = if (o.isNull("preset")) null else o.optString("preset").takeIf { it.isNotBlank() },
            ),
        )
    }

    /**
     * Chart's 1.1.2 template showed the change both as an amount and a percent, but the stored
     * v1 fields listed only [WidgetField.CHANGE_PCT]. Upgrade that exact shape once, here, and
     * remember it by the version bump; a config the user edited (different fields or no preset)
     * is left alone, and the live preset is never consulted, so editing the preset later cannot
     * retroactively change old widgets.
     */
    private val chartFieldsBefore2 = setOf(
        WidgetField.PRICE, WidgetField.CHANGE_PCT, WidgetField.OPEN, WidgetField.PREV_CLOSE,
        WidgetField.CHART, WidgetField.TIMESTAMP,
    )

    private fun migrate(config: WidgetConfig): WidgetConfig =
        if (config.version < 2 && config.kind == WidgetKind.CHART && config.presetId == "chart.default" &&
            config.fields == chartFieldsBefore2
        ) {
            config.copy(version = WidgetConfig.CURRENT_VERSION, fields = config.fields + WidgetField.CHANGE_ABS)
        } else {
            config
        }

    /** True when this entry was written by a newer app and must be kept unchanged. */
    fun isFutureVersion(o: JSONObject): Boolean =
        o.optInt("v", WidgetConfig.CURRENT_VERSION) > WidgetConfig.CURRENT_VERSION

    /**
     * Turns the pre-config `widgets` + `widgetThemes` maps into configs. Their kind (and thus
     * their fields, preset and source kind) was never stored, so it is left as
     * [WidgetKind.LEGACY_UNKNOWN] rather than guessed; the widget host resolves it with the
     * provider it is updating ([upgradeLegacyWidgetConfig]).
     */
    fun migrateLegacy(widgets: Map<Int, List<String>>, themes: Map<Int, WidgetTheme>): Map<Int, WidgetConfig> =
        (widgets.keys + themes.keys).sorted().associateWith { id ->
            WidgetConfig(
                appWidgetId = id,
                kind = WidgetKind.LEGACY_UNKNOWN,
                source = WidgetSource.Symbols(widgets[id].orEmpty()),
                fields = emptySet(),
                appearance = WidgetAppearance(theme = themes[id] ?: WidgetTheme.SYSTEM, showChart = false),
                presetId = null,
            )
        }

    private fun encodeSource(source: WidgetSource): JSONObject = JSONObject().apply {
        when (source) {
            is WidgetSource.Symbols -> {
                put("t", "symbols")
                put("l", JSONArray().apply { source.symbols.forEach { put(it) } })
            }
            is WidgetSource.Watchlist -> put("t", "watchlist").put("id", source.id)
            WidgetSource.Portfolio -> put("t", "portfolio")
            WidgetSource.Indices -> put("t", "indices")
            is WidgetSource.Movers -> put("t", "movers").put("cat", source.category)
        }
    }

    private fun decodeSource(o: JSONObject?): WidgetSource? {
        if (o == null) return null
        return when (o.optString("t")) {
            "symbols" -> WidgetSource.Symbols(o.optJSONArray("l").strings())
            "watchlist" -> WidgetSource.Watchlist(o.optString("id").takeIf { it.isNotBlank() } ?: "default")
            "portfolio" -> WidgetSource.Portfolio
            "indices" -> WidgetSource.Indices
            "movers" -> WidgetSource.Movers(
                o.optString("cat").takeIf { it.isNotBlank() } ?: WidgetSource.Movers.DEFAULT_CATEGORY,
            )
            else -> null
        }
    }

    private fun encodeAppearance(a: WidgetAppearance): JSONObject = JSONObject().apply {
        put("theme", a.theme.name)
        if (a.backgroundArgb != null) put("bg", a.backgroundArgb)
        if (a.textArgb != null) put("fg", a.textArgb)
        put("op", a.opacity)
        put("r", a.cornerRadiusDp)
        put("scale", a.textScale.toDouble())
        put("d", a.density.name)
        put("chart", a.showChart)
    }

    private fun decodeAppearance(o: JSONObject?, kind: WidgetKind): WidgetAppearance {
        val defaults = WidgetPresets.forKind(kind)?.appearance ?: WidgetAppearance(showChart = false)
        if (o == null) return defaults
        val scale = o.optDouble("scale", defaults.textScale.toDouble()).toFloat().let {
            if (it.isFinite()) it.coerceIn(WidgetAppearance.MIN_TEXT_SCALE, WidgetAppearance.MAX_TEXT_SCALE) else defaults.textScale
        }
        return WidgetAppearance(
            theme = enumOrNull<WidgetTheme>(o.optString("theme")) ?: defaults.theme,
            backgroundArgb = if (o.isNull("bg")) null else o.optInt("bg"),
            textArgb = if (o.isNull("fg")) null else o.optInt("fg"),
            opacity = o.optInt("op", defaults.opacity).coerceIn(0, 100),
            cornerRadiusDp = o.optInt("r", defaults.cornerRadiusDp).coerceAtLeast(0),
            textScale = scale,
            density = enumOrNull<WidgetDensity>(o.optString("d")) ?: defaults.density,
            showChart = o.optBoolean("chart", defaults.showChart),
        )
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList()
        else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }.distinct()

    private inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? =
        enumValues<E>().firstOrNull { it.name == name }
}
