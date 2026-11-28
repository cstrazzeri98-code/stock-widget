package io.github.sebytzr16.stockwidget.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import io.github.sebytzr16.stockwidget.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.system.Notifier
import io.github.sebytzr16.stockwidget.system.Shortcuts
import io.github.sebytzr16.stockwidget.widget.WidgetUpdater
import io.github.sebytzr16.stockwidget.work.RefreshWorker

internal interface RepositoryEffects {
    fun updateWidgets()
    fun updateShortcuts(user: UserData)
    fun scheduleRefresh(minutes: Int)
    fun notifyAlert(hit: AlertHit)

    /** Ids of the widgets currently placed on a launcher (AppWidgetManager). */
    fun liveWidgetIds(): Set<Int> = emptySet()
}

internal class AndroidRepositoryEffects(private val app: Context) : RepositoryEffects {
    override fun updateWidgets() = WidgetUpdater.updateAll(app)
    override fun updateShortcuts(user: UserData) = Shortcuts.update(app, user)
    override fun scheduleRefresh(minutes: Int) = RefreshWorker.schedule(app, minutes)
    override fun notifyAlert(hit: AlertHit) = Notifier.alert(app, hit)
    override fun liveWidgetIds(): Set<Int> = try {
        val manager = AppWidgetManager.getInstance(app)
        WidgetKind.entries.flatMapTo(HashSet()) { manager.getAppWidgetIds(ComponentName(app, it.provider)).asList() }
    } catch (_: RuntimeException) {
        emptySet()
    }
}
