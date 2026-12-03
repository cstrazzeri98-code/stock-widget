package io.github.sebytzr16.stockwidget.core.chart

import io.github.sebytzr16.stockwidget.core.RangeSeries

/**
 * The pages of one candle interval, newest page plus the older ranges fetched as the user pans
 * back. Yahoo repeats bars across ranges, so a page is only merged when it reaches further back
 * and its bars before the current earliest are prepended.
 */
object CandlePages {

    /** Whether a freshly fetched [page] reaches further back than the series on screen. */
    fun isOlder(page: RangeSeries, current: RangeSeries): Boolean {
        val first = page.firstTime() ?: return false
        val oldest = current.firstTime() ?: return true
        return first < oldest
    }

    /** [older]'s series followed by the [newer] bars that come after its last one. */
    fun merge(older: RangeSeries, newer: RangeSeries): RangeSeries {
        val last = older.lastTime() ?: return newer
        return older.copy(
            bars = older.bars + newer.bars.filter { it.time > last },
            points = older.points + newer.points.filter { it.time > last },
        )
    }

    private fun RangeSeries.firstTime(): Long? =
        bars.firstOrNull()?.time ?: points.firstOrNull()?.time

    private fun RangeSeries.lastTime(): Long? =
        bars.lastOrNull()?.time ?: points.lastOrNull()?.time
}
