package io.github.sebytzr16.stockwidget.core.widget

import io.github.sebytzr16.stockwidget.core.UserData

/*
 * The user-data changes behind `Repository.setWidgetConfig` and the kind resolution done when a
 * widget updates. Kept here, free of Android, so the upgrade paths are covered by JVM tests.
 *
 * Raw entries can represent a newer app version or a detached backup config. A detached
 * config's ID can be reused by the launcher, so a new live config frees the ID and retains
 * the older JSON under a negative ID that the launcher won't assign.
 */

/** Stores a full config and mirrors it into the legacy maps so a downgrade keeps working. */
fun UserData.withWidgetConfig(config: WidgetConfig): UserData {
    val id = config.appWidgetId
    val raw = widgetConfigsRaw[id]
    if (raw != null && id !in detachedWidgetIds) return this
    val base = if (raw == null) this else {
        var detachedId = -1
        while (detachedId in widgetConfigsRaw || detachedId in widgetConfigs) detachedId--
        copy(
            widgetConfigsRaw = widgetConfigsRaw - id + (detachedId to raw),
            detachedWidgetIds = detachedWidgetIds - id + detachedId,
        )
    }
    val symbols = (config.source as? WidgetSource.Symbols)?.symbols
    return base.copy(
        widgets = if (symbols.isNullOrEmpty()) base.widgets - id else base.widgets + (id to symbols),
        widgetThemes = base.widgetThemes + (id to config.appearance.theme),
        widgetConfigs = base.widgetConfigs + (id to config),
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
