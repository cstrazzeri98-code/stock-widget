package io.github.sebytzr16.stockwidget.core.chart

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
     * apart from [close] so an adjusted price is never drawn as the traded one.
     */
    val adjClose: Double? = null,
    /** A pre- or post-market bar of a one-day chart: outside the regular session. */
    val extended: Boolean = false,
)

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
