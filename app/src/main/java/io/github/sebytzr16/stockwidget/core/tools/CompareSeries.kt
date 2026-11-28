package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.PricePoint

/**
 * A percent-change series with the timestamp of every point, so series that start on
 * different dates can be placed on one shared time axis instead of being index-aligned.
 */
data class NormalizedSeries(
    val percent: List<Double>,
    val times: List<Long>,
)

object CompareSeries {

    /** Percent change from the first usable close, or null when there is nothing to plot. */
    fun normalize(points: List<PricePoint>): NormalizedSeries? {
        val valid = points
            .filter { it.price.isFinite() && it.price > 0.0 }
            .sortedBy { it.time }
        if (valid.size < 2) return null
        val first = valid.first().price
        return NormalizedSeries(
            percent = valid.map { (it.price / first - 1.0) * 100.0 },
            times = valid.map { it.time },
        )
    }
}
