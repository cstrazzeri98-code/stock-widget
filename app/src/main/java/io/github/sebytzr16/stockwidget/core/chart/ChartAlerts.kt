package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.alerts.AlertEngine
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round

internal data class ChartAlertLevel(val alert: PriceAlert, val price: Double)

internal class ChartAlerts(symbol: String, alerts: List<PriceAlert>) {
    private val priceAlerts = alerts.filter { it.enabled && it.symbol == symbol }
    private val singles = priceAlerts.filter { it.kind == AlertKind.ABOVE || it.kind == AlertKind.BELOW }
    private val ladders = priceAlerts.mapNotNull { alert ->
        if (alert.kind != AlertKind.LADDER) null else AlertEngine.ladderLevels(alert)?.let { alert to it }
    }
    val isEmpty: Boolean get() = singles.isEmpty() && ladders.isEmpty()

    fun visible(range: ChartPriceRange): List<ChartAlertLevel> = buildList {
        for (alert in singles) {
            if (alert.value in range) add(ChartAlertLevel(alert, alert.value))
        }
        var remaining = 50
        for ((alert, levels) in ladders) {
            val found = levels.binarySearch(range.low)
            val start = if (found < 0) -found - 1 else found
            for (index in start until levels.size) {
                val price = levels[index]
                if (price > range.high) break
                add(ChartAlertLevel(alert, price))
                if (--remaining == 0) return@buildList
            }
        }
    }
}

internal fun chartAlertKind(price: Double, current: Double?): AlertKind? {
    if (!price.isFinite() || price <= 0.0 || current == null || !current.isFinite() || current <= 0.0) return null
    return when {
        price > current -> AlertKind.ABOVE
        price < current -> AlertKind.BELOW
        else -> null
    }
}

/**
 * The nearest price just above [price] at the quote's own precision, so an alert created at the
 * live price is a valid crossing instead of one that fires immediately.
 */
internal fun chartAlertAbove(price: Double, priceHint: Int): Double {
    if (!price.isFinite() || price <= 0.0) return price
    val scale = 10.0.pow(Fmt.priceDecimals(price, priceHint))
    val scaled = price * scale
    if (!scaled.isFinite()) return price
    return (floor(scaled) + 1.0) / scale
}

internal fun chartAlertPrice(price: Double, priceHint: Int): Double {
    if (!price.isFinite() || price <= 0.0) return price
    val scale = 10.0.pow(Fmt.priceDecimals(price, priceHint))
    val scaled = price * scale
    return if (scaled.isFinite()) (round(scaled) / scale).takeIf { it > 0.0 } ?: price else price
}
