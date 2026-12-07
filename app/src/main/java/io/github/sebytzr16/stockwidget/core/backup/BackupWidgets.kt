package io.github.sebytzr16.stockwidget.core.backup

import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.alertIds
import io.github.sebytzr16.stockwidget.core.nextAlertId
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfigCodec
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.withWidgetConfig
import org.json.JSONObject

/** A manual backup has no launcher mapping. Keep its configs detached from live widgets. */
internal fun detachBackupWidgets(user: UserData, original: JSONObject?): UserData {
    val raw = user.widgetConfigsRaw + user.widgetConfigs.mapValues { (id, config) ->
        original?.optJSONObject(id.toString())?.toString() ?: WidgetConfigCodec.encode(config).toString()
    }
    return user.copy(
        widgets = emptyMap(), widgetThemes = emptyMap(), widgetConfigs = emptyMap(),
        widgetConfigsRaw = raw, detachedWidgetIds = raw.keys,
    )
}

/**
 * A REPLACE restore keeps the local config, theme and raw (future-version) entry of every widget
 * id that is live in AppWidgetManager; the backup's entry for that id stays detached under an
 * alias id. Only a launcher-supplied remap ([remapBackupWidgets]) may bind a backup config later.
 * Returns the new state and how many live widgets kept their local configuration.
 */
internal fun keepLiveLocalWidgets(local: UserData, replaced: UserData, live: Set<Int>): Pair<UserData, Int> {
    val kept = live.filter {
        it in local.widgetConfigs || it in local.widgetConfigsRaw && it !in local.detachedWidgetIds
    }
    if (kept.isEmpty()) return replaced to 0
    val raw = replaced.widgetConfigsRaw.toMutableMap()
    val detached = replaced.detachedWidgetIds.toMutableSet()
    val configs = replaced.widgetConfigs.toMutableMap()
    val widgets = replaced.widgets.toMutableMap()
    val themes = replaced.widgetThemes.toMutableMap()
    var alias = -1
    for (id in kept) {
        raw.remove(id)?.let { imported ->
            while (alias in raw || alias in live || alias in local.widgetConfigsRaw) alias--
            raw[alias] = imported
            if (detached.remove(id)) detached.add(alias)
        }
        detached.remove(id)
        configs.remove(id); widgets.remove(id); themes.remove(id)
        local.widgetConfigs[id]?.let { configs[id] = it }
        local.widgets[id]?.let { widgets[id] = it }
        local.widgetThemes[id]?.let { themes[id] = it }
        if (id !in local.detachedWidgetIds) local.widgetConfigsRaw[id]?.let { raw[id] = it }
    }
    return replaced.copy(
        widgets = widgets, widgetThemes = themes, widgetConfigs = configs,
        widgetConfigsRaw = raw, detachedWidgetIds = detached,
    ) to kept.size
}

/** Only the launcher supplies old-to-new IDs, and the destination provider must agree. */
internal fun remapBackupWidgets(user: UserData, oldIds: IntArray, newIds: IntArray, kinds: Map<Int, WidgetKind>): UserData {
    val sources = oldIds.toSet()
    val configs = user.widgetConfigs.toMutableMap()
    val raw = user.widgetConfigsRaw.toMutableMap()
    val detached = user.detachedWidgetIds.toMutableSet()
    val widgets = user.widgets.toMutableMap()
    val themes = user.widgetThemes.toMutableMap()
    val moved = mutableListOf<WidgetConfig>()

    for ((index, id) in oldIds.withIndex()) {
        val original = user.widgetConfigsRaw[id]
        // A live (non-detached) raw entry, such as a future-version config, is never ours to detach.
        if (original != null && id !in user.detachedWidgetIds) continue
        val config = user.widgetConfigs[id] ?: original?.let {
            val json = JSONObject(it)
            if (WidgetConfigCodec.isFutureVersion(json)) null else WidgetConfigCodec.decode(id, json)
        }
        if (config == null && original == null) continue
        configs.remove(id)
        widgets.remove(id)
        themes.remove(id)
        val destination = newIds.getOrNull(index)
        if (config != null && destination != null && kinds[destination] == config.kind &&
            (destination == id || destination !in user.widgetConfigsRaw || destination in user.detachedWidgetIds) &&
            (destination in sources || destination !in user.widgetConfigs)
        ) {
            raw.remove(id)
            detached.remove(id)
            moved += config.copy(appWidgetId = destination)
        } else {
            raw[id] = original ?: WidgetConfigCodec.encode(checkNotNull(config)).toString()
            detached.add(id)
        }
    }
    val result = user.copy(
        widgets = widgets, widgetThemes = themes, widgetConfigs = configs,
        widgetConfigsRaw = raw, detachedWidgetIds = detached,
    )
    return moved.fold(result) { state, config -> state.withWidgetConfig(config) }
}

internal fun mergeBackupUsers(local: UserData, incoming: UserData): UserData {
    val incomingLists = incoming.watchlists.associateBy { it.id }
    val localLists = local.watchlists.map { it.id }.toSet()
    val localWidgetIds = local.widgetConfigs.keys + local.widgetConfigsRaw.keys
    val used = localWidgetIds + incoming.widgetConfigsRaw.keys
    val importedRaw = mutableMapOf<Int, String>()
    var alias = -1
    for ((id, raw) in incoming.widgetConfigsRaw) {
        while (alias in used) alias--
        val key = if (id in localWidgetIds) alias-- else id
        importedRaw[key] = raw
    }
    // DRIP is a per-symbol choice: keep the local one for a holding that already exists, and
    // only bring the backup's choice in for a holding this device did not have before.
    val importedHoldingSymbols = incoming.holdings.keys - local.holdings.keys
    val dripSymbols = local.dripSymbols + incoming.dripSymbols.intersect(importedHoldingSymbols)
    val localAlertIds = local.alerts.mapTo(hashSetOf()) { it.id }
    val localUnknownIds = local.unknownAlerts.mapNotNull { it.id }.toSet()
    val reservedAlertIds = (local.alertIds() + incoming.alertIds()).toMutableSet()
    val importedAlerts = incoming.alerts.distinctBy { it.id }.mapNotNull { alert ->
        when (alert.id) {
            in localAlertIds -> null
            in localUnknownIds -> {
                val id = nextAlertId(reservedAlertIds)
                reservedAlertIds += id
                alert.copy(id = id).takeUnless { local.alerts.any { existing -> existing == alert.copy(id = existing.id) } }
            }
            else -> alert
        }
    }
    return local.copy(
        items = (local.items + incoming.items).distinctBy { it.symbol },
        watchlists = local.watchlists.map { list ->
            list.copy(symbols = (list.symbols + incomingLists[list.id]?.symbols.orEmpty()).distinct())
        } + incoming.watchlists.filter { it.id !in localLists },
        holdings = incoming.holdings + local.holdings,
        alerts = local.alerts + importedAlerts,
        unknownAlerts = local.unknownAlerts + incoming.unknownAlerts.filterNot { it in local.unknownAlerts },
        notes = incoming.notes + local.notes,
        dripSymbols = dripSymbols,
        widgetConfigsRaw = local.widgetConfigsRaw + importedRaw,
        detachedWidgetIds = local.detachedWidgetIds + importedRaw.keys,
    )
}
