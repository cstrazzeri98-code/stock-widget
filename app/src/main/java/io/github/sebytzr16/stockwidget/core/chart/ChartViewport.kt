package io.github.sebytzr16.stockwidget.core.chart

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

data class ChartPriceRange(val low: Double, val high: Double) {
    val span: Double get() = high - low

    operator fun contains(price: Double): Boolean = price >= low && price <= high

    fun yAtPrice(price: Double, top: Float, bottom: Float): Float =
        (top + (bottom - top) * ((high - price) / span)).toFloat()

    fun priceAtY(y: Float, top: Float, bottom: Float): Double {
        val fraction = (y.toDouble() - top) / (bottom - top)
        return high * (1 - fraction) + low * fraction
    }

    fun include(value: Double): ChartPriceRange = when {
        value < low -> copy(low = value - span * 0.06)
        value > high -> copy(high = value + span * 0.06)
        else -> this
    }

    fun zoom(factor: Double, focal: Double): ChartPriceRange {
        val anchor = low + focal * span
        val size = (span / factor).coerceIn(span / 2, span * 2)
            .coerceIn(maxOf(abs(anchor) * 1e-9, 1e-12), maxOf(abs(anchor) * 1000, 1e6))
        return ChartPriceRange(anchor - focal * size, anchor + (1 - focal) * size)
    }

    companion object {
        fun fit(bars: List<ChartBar>): ChartPriceRange {
            if (bars.isEmpty()) return ChartPriceRange(0.0, 1.0)
            var low = Double.POSITIVE_INFINITY
            var high = Double.NEGATIVE_INFINITY
            for (bar in bars) {
                low = minOf(low, bar.low ?: bar.close, bar.open ?: bar.close, bar.close)
                high = maxOf(high, bar.high ?: bar.close, bar.open ?: bar.close, bar.close)
            }
            val padding = maxOf(high - low, abs(high) * 0.001, 1e-9) * 0.08
            return ChartPriceRange(low - padding, high + padding)
        }
    }
}

/** Bar centers sit at index + 0.5. A null price range fits the visible bars as the window moves. */
data class ChartViewport(
    val start: Double,
    val span: Double,
    val price: ChartPriceRange? = null,
) {
    fun firstIndex(count: Int): Int = floor(start).toInt().coerceIn(0, count)

    fun endIndex(count: Int): Int = ceil(start + span).toInt().coerceIn(0, count)

    fun pan(bars: Double, count: Int): ChartViewport =
        copy(start = (start + bars).coerceIn(0.0, maxOf(0.0, count - span)))

    fun zoom(factor: Double, focal: Double, count: Int): ChartViewport {
        val available = count.coerceAtLeast(1).toDouble()
        val newSpan = (span / factor).coerceIn(minOf(5.0, available), available)
        val anchor = focal.coerceIn(0.0, 1.0)
        val left = start + (span - newSpan) * anchor
        return copy(start = left.coerceIn(0.0, available - newSpan), span = newSpan)
    }

    fun rebase(previous: List<ChartBar>, expanded: List<ChartBar>): ChartViewport {
        val index = firstIndex(previous.size)
        val anchor = previous.getOrNull(index) ?: return zoom(1.0, 0.0, expanded.size)
        val found = expanded.binarySearchBy(anchor.time) { it.time }
        // An older fetch can finish a partial hourly candle that used to start at the anchor.
        val newIndex = if (found >= 0) found else (-found - 2).coerceAtLeast(0)
        return copy(start = start + newIndex - index).zoom(1.0, 0.0, expanded.size)
    }

    companion object {
        fun auto(count: Int): ChartViewport {
            val span = count.coerceIn(1, 70).toDouble()
            return ChartViewport(maxOf(0.0, count - span), span)
        }
    }
}
