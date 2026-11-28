package io.github.sebytzr16.stockwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import io.github.sebytzr16.stockwidget.MainActivity
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.widget.WidgetRenderModel
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.widget.widgetConfigFor
import io.github.sebytzr16.stockwidget.repository
import io.github.sebytzr16.stockwidget.ui.Ui

/** Rows for the list widget, in the same order as the app's list. */
class ListWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))

    private class Factory(private val context: Context, private val widgetId: Int) : RemoteViewsService.RemoteViewsFactory {

        private data class Snapshot(val model: WidgetRenderModel, val style: WidgetStyle, val width: Int)

        @Volatile private var snapshot: Snapshot? = null

        override fun onCreate() = Unit

        override fun onDataSetChanged() {
            val repo = context.repository
            val user = repo.user.value
            val market = repo.market.value
            val config = user.widgetConfigFor(widgetId, WidgetKind.LIST.configKind)
            val width = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
                .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 250
            val model = WidgetRenderer.model(config, user, market)
            // List rows follow the app's pins and sort for this widget's own list; a movers
            // list keeps the provider's ranking and other sources keep their own order.
            val rows = when (config.source) {
                is WidgetSource.Symbols, is WidgetSource.Watchlist -> {
                    val bySymbol = model.rows.associateBy { it.symbol }
                    Ui.widgetItems(user, market, config).mapNotNull { bySymbol[it.symbol] }
                }
                else -> model.rows
            }
            snapshot = Snapshot(
                model.copy(rows = rows),
                WidgetStyle(context, config.appearance, user.settings),
                width,
            )
        }

        override fun getCount(): Int = snapshot?.model?.rows?.size ?: 0

        override fun getViewAt(position: Int): RemoteViews? {
            val current = snapshot ?: return null
            val row = current.model.rows.getOrNull(position) ?: return null
            return listRow(context, row, current.model, current.style, current.width).apply {
                setOnClickFillInIntent(R.id.block, MainActivity.openFillIn(row.symbol))
            }
        }

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long =
            snapshot?.model?.rows?.getOrNull(position)?.symbol?.hashCode()?.toLong() ?: position.toLong()

        override fun hasStableIds(): Boolean = true

        override fun onDestroy() {
            snapshot = null
        }
    }
}
