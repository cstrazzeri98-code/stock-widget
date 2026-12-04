package io.github.sebytzr16.stockwidget.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.sebytzr16.stockwidget.MainActivity
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertHit
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.exchangeZone
import io.github.sebytzr16.stockwidget.core.eventCalendarDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Price-alert notifications. */
object Notifier {

    private const val CHANNEL_ALERTS = "price_alerts"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.channel_alerts),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.channel_alerts_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked by canNotify()
    fun alert(context: Context, hit: AlertHit, redact: Boolean = false) {
        if (!canNotify(context)) return
        val q = hit.quote
        val a = hit.alert
        if (a.kind.isPortfolio) {
            notifyPortfolio(context, hit, redact)
            return
        }
        val price = Fmt.price(q.price, q.currency, q.priceHint)
        val title = when (a.kind) {
            AlertKind.ABOVE -> context.getString(R.string.alert_title_above, q.displaySymbol, Fmt.price(a.value, q.currency, q.priceHint))
            AlertKind.BELOW -> context.getString(R.string.alert_title_below, q.displaySymbol, Fmt.price(a.value, q.currency, q.priceHint))
            AlertKind.MOVE -> context.getString(
                if (q.isUp) R.string.alert_title_up else R.string.alert_title_down,
                q.displaySymbol,
                Fmt.percent(q.changePercent, signed = false),
            )
            AlertKind.PCT_PERIOD -> context.getString(
                R.string.alert_title_period,
                q.displaySymbol,
                Fmt.percent(hit.percent ?: a.value),
                a.periodDays,
            )
            AlertKind.HIGH_52W -> context.getString(R.string.alert_title_high, q.displaySymbol, price)
            AlertKind.LOW_52W -> context.getString(R.string.alert_title_low, q.displaySymbol, price)
            AlertKind.EARNINGS -> context.getString(R.string.alert_title_earnings, q.displaySymbol, dateText(context, q.earningsDate, q))
            AlertKind.DIVIDEND -> context.getString(R.string.alert_title_dividend, q.displaySymbol, dateText(context, q.dividendDate, q))
            AlertKind.LADDER -> context.getString(
                R.string.alert_title_ladder,
                q.displaySymbol,
                Fmt.priceWithStep(hit.level, a.ladderStep, q.currency, q.priceHint),
            )
            AlertKind.VOLUME_SPIKE -> context.getString(
                R.string.alert_title_volume_spike,
                q.displaySymbol,
                Fmt.number(hit.volumeRatio ?: a.value, 1),
            )
            AlertKind.RSI_ABOVE -> context.getString(R.string.alert_title_rsi_above, q.displaySymbol, Fmt.number(a.value, 0))
            AlertKind.RSI_BELOW -> context.getString(R.string.alert_title_rsi_below, q.displaySymbol, Fmt.number(a.value, 0))
            AlertKind.MACD_BULLISH -> context.getString(R.string.alert_title_macd_bullish, q.displaySymbol)
            AlertKind.MACD_BEARISH -> context.getString(R.string.alert_title_macd_bearish, q.displaySymbol)
            AlertKind.SMA_ABOVE -> context.getString(R.string.alert_title_sma_above, q.displaySymbol, a.value.toInt())
            AlertKind.SMA_BELOW -> context.getString(R.string.alert_title_sma_below, q.displaySymbol, a.value.toInt())
            AlertKind.PORTFOLIO_ABOVE, AlertKind.PORTFOLIO_BELOW, AlertKind.PORTFOLIO_MOVE -> ""
        }
        val at = if (q.marketTime > 0L) q.marketTime else q.fetchedAt
        val text = context.getString(R.string.alert_text, price, Fmt.percent(q.changePercent), timeText(context, at))
        val open = PendingIntent.getActivity(
            context,
            a.id.toInt(),
            MainActivity.openSymbolIntent(context, q.symbol),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        NotificationManagerCompat.from(context).notify(a.id.toInt(), notification)
    }

    /** Portfolio alerts open the portfolio screen; the value is in the home currency. */
    @SuppressLint("MissingPermission") // checked by canNotify()
    private fun notifyPortfolio(context: Context, hit: AlertHit, redact: Boolean) {
        val a = hit.alert
        val currency = hit.quote.currency
        val value = hit.portfolioValue ?: hit.level
        val percent = hit.percent
        // With Hide balances on, the total and the move are masked and the notification is
        // hidden from the lock screen, since both reveal private portfolio data.
        fun money(v: Double?) = Privacy.money(v, currency, enabled = redact)
        fun percentText(p: Double?, signed: Boolean) =
            if (redact) Privacy.MASK else Fmt.percent(p, signed)
        val title = when (a.kind) {
            AlertKind.PORTFOLIO_ABOVE -> context.getString(
                R.string.alert_title_portfolio_above,
                money(value),
            )
            AlertKind.PORTFOLIO_BELOW -> context.getString(
                R.string.alert_title_portfolio_below,
                money(value),
            )
            else -> context.getString(
                if ((percent ?: 0.0) >= 0.0) R.string.alert_title_portfolio_up else R.string.alert_title_portfolio_down,
                percentText(percent, signed = false),
            )
        }
        val text = if (a.kind == AlertKind.PORTFOLIO_MOVE) {
            context.getString(R.string.alert_portfolio_text, money(value))
        } else {
            context.getString(R.string.alert_portfolio_text_move, percentText(percent, signed = true))
        }
        val open = PendingIntent.getActivity(
            context,
            a.id.toInt(),
            MainActivity.openPortfolioIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(if (redact) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        NotificationManagerCompat.from(context).notify(a.id.toInt(), notification)
    }

    /** The date an earnings or dividend reminder refers to, or an em dash when unknown. */
    private fun dateText(context: Context, date: Long?, quote: Quote): String = if (date == null || date <= 0L) Fmt.UNAVAILABLE
    else formatEventDate(date, quote, context.resources.configuration.locales[0])

    /** The price timestamp, so a notification never implies a fresher price than it saw. */
    private fun timeText(context: Context, at: Long): String = if (at <= 0L) Fmt.UNAVAILABLE
    else DateUtils.formatDateTime(
        context,
        at,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
    )
}

internal fun formatEventDate(date: Long, quote: Quote, locale: Locale): String =
    eventCalendarDate(date, exchangeZone(quote)).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
