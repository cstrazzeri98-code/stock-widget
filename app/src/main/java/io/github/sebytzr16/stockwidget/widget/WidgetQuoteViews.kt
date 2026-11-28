package io.github.sebytzr16.stockwidget.widget

import android.content.Context
import android.view.View
import android.widget.RemoteViews
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketHours
import io.github.sebytzr16.stockwidget.core.MarketPhase
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.widget.WidgetField
import io.github.sebytzr16.stockwidget.core.widget.WidgetQuoteRow
import io.github.sebytzr16.stockwidget.core.widget.WidgetRenderModel

internal fun listRow(
    context: Context, row: WidgetQuoteRow, model: WidgetRenderModel, style: WidgetStyle, widthDp: Int,
): RemoteViews = RemoteViews(context.packageName, R.layout.widget_list_row).also {
    fillBlock(context, it, row, model, style, ((widthDp - 42) * 0.9f / 1.9f).toInt(), 36, list = true)
}

internal fun fillBlock(
    context: Context, views: RemoteViews, row: WidgetQuoteRow, model: WidgetRenderModel, style: WidgetStyle,
    chartWidth: Int, chartHeight: Int, timestamp: String = "", narrow: Boolean = false, list: Boolean = false,
) {
    val tight = style.compact || narrow
    quoteHeader(views, row, model.fields, style, if (tight) 12f else 15f, 22f,
        autoSizePrice = true, priceMultiplier = if (tight) 0.76f else 1f)
    // With no cached price an O/P line is just "—"; the name (or a loading hint) is more useful.
    info(views, style, R.id.info,
        row.nameOrLoading(context.getString(R.string.widget_loading)) ?: openPrevious(context, row, model.fields))
    info(views, style, R.id.extra_info, extraDetails(context, row, model.fields, timestamp))
    if (tight) {
        val vertical = if (list) 4 else 1
        style.padding(views, R.id.block, 0, vertical, if (list) 4 else 0, vertical)
    }
    drawChart(context, views, model.showChart, row.quote?.intraday?.map { it.price }.orEmpty(),
        row.quote?.isUp ?: true, chartWidth.coerceAtLeast(48), chartHeight.coerceAtLeast(28), 2f)
}

internal fun quoteHeader(
    views: RemoteViews, row: WidgetQuoteRow, fields: Set<WidgetField>, style: WidgetStyle,
    symbolSize: Float, priceSize: Float, autoSizePrice: Boolean = false, secondarySymbol: Boolean = false,
    priceMultiplier: Float = 1f,
) {
    val quote = row.quote
    val symbol = Indices.short(row.symbol) ?: displaySymbol(row.symbol)
    style.text(views, R.id.symbol, symbolSize, secondary = secondarySymbol)
    views.setTextViewText(R.id.symbol, symbol)
    val price = if (WidgetField.PRICE in fields) {
        Fmt.price(quote?.takeIf { it.hasPrice }?.price, quote?.currency.orEmpty(), quote?.priceHint ?: -1)
    } else null
    val delta = if (quote?.hasPrice == true) {
        Fmt.signedPrice(quote.change, quote.currency, Fmt.priceDecimals(quote.price, quote.priceHint))
    } else Fmt.UNAVAILABLE
    field(views, style, R.id.price, priceSize, price, autoSizePrice, priceMultiplier)
    val change = amountAndPercent(fields, WidgetField.CHANGE_ABS, WidgetField.CHANGE_PCT, delta, quote?.changePercent)
    change(views, style, R.id.change, change, quote?.change?.let { it >= 0.0 })
}

internal fun openPrevious(context: Context, row: WidgetQuoteRow, fields: Set<WidgetField>): String {
    val q = row.quote
    fun price(value: Double?) = Fmt.price(value, q?.currency.orEmpty(), q?.priceHint ?: -1)
    val open = WidgetField.OPEN in fields
    val previous = WidgetField.PREV_CLOSE in fields
    return when {
        open && previous -> context.getString(R.string.widget_open_prev_close, price(q?.open), price(q?.previousClose))
        open -> context.getString(R.string.widget_detail_open, price(q?.open))
        previous -> context.getString(R.string.widget_detail_previous, price(q?.previousClose))
        else -> ""
    }
}

internal fun extraDetails(context: Context, row: WidgetQuoteRow, fields: Set<WidgetField>, timestamp: String = ""): String {
    val q = row.quote
    fun price(value: Double?) = Fmt.price(value, q?.currency.orEmpty(), q?.priceHint ?: -1)
    return buildList {
        if (WidgetField.HIGH_LOW in fields) add(context.getString(R.string.widget_detail_range, price(q?.dayLow), price(q?.dayHigh)))
        if (WidgetField.VOLUME in fields) add(context.getString(R.string.widget_detail_volume, Fmt.compact(q?.volume)))
        if (WidgetField.MARKET_STATUS in fields) {
            val phase = q?.let { MarketHours.status(it, System.currentTimeMillis()).phase }
            add(when (phase) {
                MarketPhase.OPEN -> context.getString(R.string.widget_market_open)
                MarketPhase.PRE -> context.getString(R.string.widget_market_pre)
                MarketPhase.POST -> context.getString(R.string.widget_market_post)
                MarketPhase.CLOSED -> context.getString(R.string.widget_market_closed)
                MarketPhase.ALWAYS -> context.getString(R.string.status_always)
                null -> Fmt.UNAVAILABLE
            })
        }
        if (timestamp.isNotEmpty()) add(timestamp)
    }.joinToString(" · ")
}

internal fun info(views: RemoteViews, style: WidgetStyle, id: Int, value: String) {
    style.text(views, id, 11f, secondary = true)
    style.value(views, id, value.takeIf { it.isNotEmpty() })
}

internal fun field(
    views: RemoteViews, style: WidgetStyle, id: Int, size: Float, value: String?, autoSize: Boolean = false,
    multiplier: Float = 1f,
) {
    style.text(views, id, size, autoSize = autoSize)
    style.value(views, id, value, if (autoSize) multiplier else null)
}

internal fun change(views: RemoteViews, style: WidgetStyle, id: Int, value: String?, up: Boolean?) {
    style.text(views, id, 12f, trend = up)
    style.value(views, id, value)
}

internal fun amountAndPercent(
    fields: Set<WidgetField>, amountField: WidgetField, percentField: WidgetField, amount: String, percent: Double?,
): String? = when {
    amountField in fields && percentField in fields ->
        if (amount == Fmt.UNAVAILABLE && percent == null) amount else amount + " (" + Fmt.percent(percent) + ")"
    amountField in fields -> amount
    percentField in fields -> Fmt.percent(percent)
    else -> null
}

internal fun divider(context: Context, style: WidgetStyle, vertical: Boolean = false): RemoteViews =
    RemoteViews(context.packageName, if (vertical) R.layout.widget_divider_vertical else R.layout.widget_divider)
        .also(style::divider)

internal fun drawChart(
    context: Context, views: RemoteViews, enabled: Boolean, prices: List<Double>, up: Boolean,
    widthDp: Int, heightDp: Int, strokeDp: Float, baseline: Double? = null,
) {
    val points = prices.filter { it.isFinite() }
    views.setViewVisibility(R.id.chart, when {
        !enabled -> View.GONE
        points.size < 2 -> View.INVISIBLE
        else -> View.VISIBLE
    })
    if (!enabled || points.size < 2) return
    val density = context.resources.displayMetrics.density
    views.setImageViewBitmap(R.id.chart, ChartBitmap.render(
        points, baseline, if (up) ChartBitmap.UP else ChartBitmap.DOWN,
        (widthDp * density).toInt().coerceIn(2, 900),
        (heightDp * density).toInt().coerceIn(2, 400),
        strokeDp * density,
    ))
}
