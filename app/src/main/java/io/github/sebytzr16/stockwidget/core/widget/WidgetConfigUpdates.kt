package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WidgetTheme

/*
 * The user-data changes behind `Repository.setWidget`, `setWidgetConfig` and the kind
 * resolution done when a widget updates. Kept here, free of Android, so the upgrade paths are
 * covered by JVM tests.
 *
 * An id in [UserData.widgetConfigsRaw] belongs to a newer app version. This build can neither
 * read nor rewrite it, so every change below leaves the whole entry (config and raw JSON)
 * untouched; only an explicit user action (removing the widget) touches it.
 */

/** Applies the setup screen's picks for [appWidgetId], creating its config when it has none. */
fun UserData.withWidgetSetup(
    appWidgetId: Int,
    kind: WidgetKind?,
    symbols: List<String>,
    theme: WidgetTheme?,
): UserData {
    if (appWidgetId in widgetConfigsRaw) return this
    val config = widgetConfigForSetup(widgetConfigs[appWidgetId], appWidgetId, kind, symbols, theme)
    return copy(
        widgets = if (symbols.isEmpty()) widgets - appWidgetId else widgets + (appWidgetId to symbols),
        widgetThemes = if (theme == null) widgetThemes else widgetThemes + (appWidgetId to theme),
        widgetConfigs = if (config == null) widgetConfigs else widgetConfigs + (appWidgetId to config),
    )
}

/** Stores a full config and mirrors it into the legacy maps so a downgrade keeps working. */
fun UserData.withWidgetConfig(config: WidgetConfig): UserData {
    if (config.appWidgetId in widgetConfigsRaw) return this
    val symbols = (config.source as? WidgetSource.Symbols)?.symbols
    return copy(
        widgets = if (symbols.isNullOrEmpty()) widgets - config.appWidgetId
        else widgets + (config.appWidgetId to symbols),
        widgetThemes = widgetThemes + (config.appWidgetId to config.appearance.theme),
        widgetConfigs = widgetConfigs + (config.appWidgetId to config),
    )
}

/**
 * Resolves the kind of a migrated config from the provider the launcher reports for
 * [appWidgetId]; a config that cannot be read by this build is left as it is.
 */
fun UserData.withResolvedWidgetKind(appWidgetId: Int, kind: WidgetKind): UserData {
    if (appWidgetId in widgetConfigsRaw) return this
    val current = widgetConfigs[appWidgetId] ?: return this
    val upgraded = upgradeLegacyWidgetConfig(current, kind)
    return if (upgraded == current) this else copy(widgetConfigs = widgetConfigs + (appWidgetId to upgraded))
}
