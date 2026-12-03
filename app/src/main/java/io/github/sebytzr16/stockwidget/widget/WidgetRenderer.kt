package io.github.sebytzr16.stockwidget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import io.github.sebytzr16.stockwidget.MainActivity
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetField
import io.github.sebytzr16.stockwidget.core.widget.WidgetSource
import io.github.sebytzr16.stockwidget.core.widget.widgetConfigFor
import io.github.sebytzr16.stockwidget.core.widget.widgetRenderModel
import io.github.sebytzr16.stockwidget.repository

/** Builds launcher views and in-app previews from the same cached-data rendering path. */
object WidgetRenderer {
    fun render(context: Context, manager: AppWidgetManager, kind: WidgetKind, id: Int) {
        val repo = context.repository
        val user = repo.user.value
        val options = manager.getAppWidgetOptions(id)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 250
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: when (kind) {
            WidgetKind.SINGLE, WidgetKind.STRIP, WidgetKind.TILE -> 64
            WidgetKind.LIST -> 180
            else -> 110
        }
        val config = user.widgetConfigFor(id, kind.configKind)
        manager.updateAppWidget(id, build(context, kind, config, user, repo.market.value, width, height))
        if (kind == WidgetKind.LIST) {
            @Suppress("DEPRECATION")
            manager.notifyAppWidgetViewDataChanged(id, R.id.list)
        }
    }

    internal fun model(config: WidgetConfig, user: UserData, market: MarketData) = widgetRenderModel(config, user, market)

    fun build(
        context: Context,
        kind: WidgetKind,
        config: WidgetConfig,
        user: UserData,
        market: MarketData,
        widthDp: Int,
        heightDp: Int,
        preview: Boolean = false,
    ): RemoteViews = Build(context, kind, config, user, market, widthDp, heightDp, preview).views()

    private class Build(
        val context: Context,
        val kind: WidgetKind,
        val config: WidgetConfig,
        val user: UserData,
        val market: MarketData,
        val width: Int,
        val height: Int,
        val preview: Boolean,
    ) {
        val model = model(config, user, market)
        val style = WidgetStyle(context, model.appearance, user.settings)
        val fields = model.fields
        val id = config.appWidgetId

        fun views(): RemoteViews {
            val views = when {
                kind == WidgetKind.LIST -> list()
                model.portfolioSummary -> portfolio()
                kind == WidgetKind.STRIP -> strip()
                kind == WidgetKind.CHART -> chart()
                kind == WidgetKind.TILE -> tile()
                else -> blocks()
            }
            style.background(views, width, height, kind)
            return views
        }

        fun list(): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_list)
            style.text(views, R.id.list_title, 16f)
            info(views, style, R.id.list_updated, if (WidgetField.TIMESTAMP in fields) updated(context, market.lastSuccess) else "")
            style.text(views, R.id.empty, 13f, secondary = true)
            style.refreshIcon(views)
            val empty = if (model.moversUnavailable) R.string.widget_movers_pending else R.string.widget_list_empty
            views.setTextViewText(R.id.empty, context.getString(empty))
            views.setViewVisibility(R.id.list, if (preview || model.moversUnavailable) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.empty, if (model.rows.isEmpty()) View.VISIBLE else View.GONE)
            if (preview) {
                views.setViewVisibility(R.id.preview_rows, if (model.rows.isEmpty()) View.GONE else View.VISIBLE)
                model.rows.take(2).forEachIndexed { index, row ->
                    if (index > 0) views.addView(R.id.preview_rows, divider(context, style))
                    views.addView(R.id.preview_rows, listRow(context, row, model, style, width))
                }
            } else {
                val adapter = Intent(context, ListWidgetService::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .setData(Uri.parse("stockwidget://list/$id"))
                @Suppress("DEPRECATION")
                views.setRemoteAdapter(R.id.list, adapter)
                views.setEmptyView(R.id.list, R.id.empty)
                views.setPendingIntentTemplate(
                    R.id.list,
                    PendingIntent.getActivity(context, 0, MainActivity.openTemplateIntent(context),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE),
                )
                views.setOnClickPendingIntent(R.id.list_title, if (model.moversUnavailable) setup(context, id) else openApp(context))
                views.setOnClickPendingIntent(R.id.list_refresh, refresh(context, kind))
            }
            return views
        }

        fun blocks(): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_blocks)
            views.removeAllViews(R.id.content)
            if (model.rows.isEmpty()) return empty(views)
            showContent(views)
            if (!preview) views.setOnClickPendingIntent(android.R.id.background, null)
            val chartWidth = ((width - 38) * 0.9f / 1.9f).toInt()
            val chartHeight = (height - 28 - 13 * (model.rows.size - 1)) / model.rows.size - 24
            model.rows.forEachIndexed { index, row ->
                if (index > 0) views.addView(R.id.content, divider(context, style))
                val block = RemoteViews(context.packageName, R.layout.widget_block)
                fillBlock(context, block, row, model, style, chartWidth, chartHeight,
                    if (WidgetField.TIMESTAMP in fields) updated(context, market.lastSuccess) else "",
                    narrow = width < 150)
                if (!preview) block.setOnClickPendingIntent(R.id.block, openSymbol(context, row.symbol))
                views.addView(R.id.content, block)
            }
            return views
        }

        fun strip(): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_strip)
            views.removeAllViews(R.id.content)
            if (model.rows.isEmpty()) return empty(views)
            showContent(views)
            if (!preview) views.setOnClickPendingIntent(android.R.id.background, null)
            model.rows.forEachIndexed { index, row ->
                if (index > 0) views.addView(R.id.content, divider(context, style, vertical = true))
                val cell = RemoteViews(context.packageName, R.layout.widget_strip_cell)
                quoteHeader(cell, row, fields, style, 12f, 15f, autoSizePrice = true, secondarySymbol = true)
                if (style.compact) style.padding(cell, R.id.cell, 4, 0, 2, 0)
                if (!preview) cell.setOnClickPendingIntent(R.id.cell, openSymbol(context, row.symbol))
                views.addView(R.id.content, cell)
            }
            return views
        }

        fun tile(): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_tile)
            val row = model.rows.firstOrNull() ?: return empty(views)
            showContent(views)
            quoteHeader(views, row, fields, style, 13f, 20f, autoSizePrice = true, secondarySymbol = true)
            if (!preview) views.setOnClickPendingIntent(android.R.id.background, openSymbol(context, row.symbol))
            return views
        }

        fun chart(): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_chart)
            val row = model.rows.firstOrNull() ?: return empty(views)
            showContent(views)
            val quote = row.quote
            quoteHeader(views, row, fields, style, 15f, 17f)
            info(views, style, R.id.name, quote?.name ?: row.name.orEmpty())
            info(views, style, R.id.info, openPrevious(context, row, fields))
            info(views, style, R.id.extra_info, extraDetails(context, row, fields))
            info(views, style, R.id.updated, if (WidgetField.TIMESTAMP in fields) updated(context, market.lastSuccess) else "")
            drawChart(context, views, model.showChart, quote?.intraday?.map { it.price }.orEmpty(),
                quote?.isUp ?: true, width - 32, (height - 96).coerceAtLeast(32), 2.25f)
            if (!preview) views.setOnClickPendingIntent(android.R.id.background, openSymbol(context, row.symbol))
            return views
        }

        fun portfolio(): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_portfolio)
            if (!preview) views.setOnClickPendingIntent(android.R.id.background, openApp(context))
            val summary = Portfolio.summarize(user.holdings, market.quotes, market.fx, user.settings.homeCurrency)
            if (summary == null) {
                val message = if (user.holdings.isEmpty()) R.string.widget_portfolio_empty else R.string.widget_loading
                return empty(views, message, openSetup = false)
            }
            showContent(views)
            val label = context.getString(R.string.widget_portfolio_label, summary.currency)
            val mask = user.settings.privacyMask
            style.text(views, R.id.label, 12f, secondary = true)
            views.setTextViewText(R.id.label, if (summary.complete) label else label + " · " + context.getString(R.string.widget_partial))
            field(views, style, R.id.value, 26f,
                if (WidgetField.PRICE in fields) Privacy.money(summary.value, summary.currency, enabled = mask) else null, autoSize = true)
            val day = amountAndPercent(fields, WidgetField.CHANGE_ABS, WidgetField.CHANGE_PCT,
                Fmt.money(summary.dayChange, summary.currency, signed = true), summary.dayChangePercent)
                ?.let { Privacy.masked(mask, it) }
            val gain = amountAndPercent(fields, WidgetField.GAIN_ABS, WidgetField.GAIN_PCT,
                Fmt.money(summary.gain, summary.currency, signed = true), summary.gainPercent)
                ?.let { Privacy.masked(mask, it) }
            val dayUp = summary.dayChange?.let { it >= 0.0 }
            info(views, style, R.id.today_label, if (day != null) context.getString(R.string.today) else "")
            info(views, style, R.id.total_label, if (gain != null) context.getString(R.string.total_return) else "")
            change(views, style, R.id.day, day, dayUp)
            change(views, style, R.id.total, gain, summary.gain >= 0.0)
            drawChart(context, views, model.showChart, summary.series, dayUp ?: true, width - 32,
                (height - 108).coerceAtLeast(32), 2f, summary.dayChange?.let { summary.value - it })
            return views
        }

        fun empty(views: RemoteViews, message: Int? = null, openSetup: Boolean = true): RemoteViews {
            views.setViewVisibility(R.id.content, View.GONE)
            views.setViewVisibility(R.id.empty, View.VISIBLE)
            val hint = message ?: when {
                model.moversUnavailable -> R.string.widget_movers_pending
                config.source !is WidgetSource.Symbols -> R.string.widget_source_empty
                kind.picks == 1 -> R.string.widget_pick_one
                else -> R.string.widget_pick_many
            }
            style.text(views, R.id.empty, 13f, secondary = true)
            views.setTextViewText(R.id.empty, context.getString(hint))
            if (!preview && openSetup) views.setOnClickPendingIntent(android.R.id.background, setup(context, id))
            return views
        }

        private fun showContent(views: RemoteViews) {
            views.setViewVisibility(R.id.content, View.VISIBLE)
            views.setViewVisibility(R.id.empty, View.GONE)
        }
    }

    private fun updated(context: Context, timestamp: Long): String {
        if (timestamp <= 0L) return Fmt.UNAVAILABLE
        val flags = if (DateUtils.isToday(timestamp)) DateUtils.FORMAT_SHOW_TIME
        else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
        return DateUtils.formatDateTime(context, timestamp, flags)
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openSymbol(context: Context, symbol: String): PendingIntent = PendingIntent.getActivity(
        context, 0, MainActivity.openSymbolIntent(context, symbol),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun setup(context: Context, id: Int): PendingIntent = PendingIntent.getActivity(
        context, id, WidgetSetupActivity.intent(context, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun refresh(context: Context, kind: WidgetKind): PendingIntent = PendingIntent.getBroadcast(
        context, kind.ordinal,
        Intent(context, kind.provider).setAction(StockWidget.ACTION_REFRESH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

}
