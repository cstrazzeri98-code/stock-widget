package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.RangeSeries

/**
 * One bar of a detail chart: the open, high, low and close Yahoo reports for the period, with
 * its volume. Values the provider leaves out stay null and render as "—", never as zero.
 */
data class ChartBar(
    val time: Long,
    val open: Double?,
    val high: Double?,
    val low: Double?,
    val close: Double,
    val volume: Long? = null,
    /**
     * Split- and dividend-adjusted close, which only daily and longer ranges report. Kept
     * apart from [close] so the chart can switch between the two.
     */
    val adjClose: Double? = null,
    /** A pre- or post-market bar of a one-day chart: outside the regular session. */
    val extended: Boolean = false,
    /** Time of the final source bar when several bars are combined. */
    val endTime: Long? = null,
) {
    val adjustedClose: Double?
        get() = adjClose?.takeIf { adjusted ->
            adjusted.isFinite() && adjusted > 0.0 && close.isFinite() && close > 0.0 &&
                (adjusted / close).let { it.isFinite() && it > 0.0 }
        }

    val closeTime: Long get() = endTime ?: time
    val closingPoint: PricePoint get() = PricePoint(closeTime, close)

    /** The close's adjustment factor also puts the candle's OHLC on the same basis. */
    fun withAdjustedPrices(): ChartBar {
        val adjusted = adjustedClose ?: return this
        val factor = adjusted / close
        return copy(open = open?.times(factor), high = high?.times(factor), low = low?.times(factor), close = adjusted)
    }
}

/**
 * One comparison series drawn over a chart, as percent change from the first timestamp every
 * compared series shares. [values] lines up with the base chart's bars: null before this
 * symbol has a price there, so a line starts where its own data starts.
 */
data class CompareLine(val symbol: String, val values: List<Double?>) {
    /** The latest change the line shows, for its legend entry. */
    val latest: Double? get() = values.lastOrNull { it != null }
}

/** The bars to draw: the provider's own, or one close-only bar per point when it gave none. */
fun RangeSeries.chartBars(): List<ChartBar> =
    bars.ifEmpty { points.map { ChartBar(it.time, null, null, null, it.price) } }

internal class ChartPrices(
    val bars: List<ChartBar>,
    val reference: Double?,
    private val adjusted: Boolean,
    private val latestFactor: Double?,
) {
    fun livePrice(rawPrice: Double?): Double? =
        if (adjusted) rawPrice?.let { price -> latestFactor?.times(price) } else rawPrice
}

internal fun RangeSeries.chartPrices(adjusted: Boolean): ChartPrices {
    val raw = chartBars()
    if (!adjusted || raw.none { it.adjustedClose != null }) return ChartPrices(raw, reference, false, null)

    val first = raw.first()
    val last = raw.last()
    // Yahoo only supplies the raw previous close. Use the first bar's factor to put
    // that same baseline on the chart's price basis. A missing factor leaves it unknown.
    val adjustedReference = first.adjustedClose?.let { close -> reference?.times(close / first.close) }
    val adjustedBars = raw.map { bar ->
        if (bar.adjustedClose != null) bar.withAdjustedPrices()
        else bar.copy(open = null, high = null, low = null, close = Double.NaN)
    }
    return ChartPrices(adjustedBars, adjustedReference, true, last.adjustedClose?.div(last.close))
}

/**
 * The window a one-day chart plots and where each of its bars sits in it: the regular session,
 * widened to the pre- and post-market hours when the bars cover them. A day before today's open
 * still shows the last session, so the window is shifted onto the day the bars belong to.
 */
data class DayWindow(
    /** Each bar's place in the window, from 0 at its start to 1 at its end; null when unknown. */
    val positions: List<Float>?,
    /** Start of the regular session the bars belong to, which may be an earlier day. */
    val regularStart: Long,
    /** Start and end of the plotted window, extended hours included. */
    val start: Long,
    val end: Long,
)
