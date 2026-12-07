package io.github.sebytzr16.stockwidget.core.chart

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln

data class ChartPriceRange(val low: Double, val high: Double, val logarithmic: Boolean = false) {
    val span: Double get() = high - low
    private val axisLow = if (logarithmic) ln(low) else low
    private val axisHigh = if (logarithmic) ln(high) else high
    private val axisSpan get() = axisHigh - axisLow

    operator fun contains(price: Double): Boolean = price >= low && price <= high

    fun yAtPrice(price: Double, top: Float, bottom: Float): Float {
        if (logarithmic && price <= 0.0) return Float.NaN
        val value = if (logarithmic) ln(price) else price
        return (top + (bottom - top) * ((axisHigh - value) / axisSpan)).toFloat()
    }

    fun priceAtFraction(fractionFromTop: Double): Double {
        val value = axisHigh * (1 - fractionFromTop) + axisLow * fractionFromTop
        return if (logarithmic) exp(value) else value
    }

    fun priceAtY(y: Float, top: Float, bottom: Float): Double =
        priceAtFraction((y.toDouble() - top) / (bottom - top))

    fun include(value: Double): ChartPriceRange {
        if (!value.isFinite() || (logarithmic && value <= 0.0)) return this
        return when {
            value < low -> fromAxis((if (logarithmic) ln(value) else value) - axisSpan * 0.06, axisHigh)
            value > high -> fromAxis(axisLow, (if (logarithmic) ln(value) else value) + axisSpan * 0.06)
            else -> this
        }
    }

    fun zoom(factor: Double, focal: Double): ChartPriceRange {
        val anchor = axisLow + focal * axisSpan
        val size = (axisSpan / factor).coerceIn(axisSpan / 2, axisSpan * 2)
            .coerceIn(maxOf(abs(anchor) * 1e-9, 1e-12), maxOf(abs(anchor) * 1000, 1e6))
        return fromAxis(anchor - focal * size, anchor + (1 - focal) * size)
    }

    private fun fromAxis(min: Double, max: Double): ChartPriceRange {
        if (!logarithmic) return ChartPriceRange(min, max)
        val lower = exp(min).coerceAtLeast(Double.MIN_VALUE)
        val upper = exp(max).coerceAtMost(Double.MAX_VALUE)
        return if (lower < upper) ChartPriceRange(lower, upper, logarithmic = true) else this
    }

    companion object {
        fun fit(bars: List<ChartBar>, logarithmic: Boolean = false): ChartPriceRange {
            var low = Double.POSITIVE_INFINITY
            var high = Double.NEGATIVE_INFINITY
            for (bar in bars) {
                if (!bar.close.isFinite()) continue
                low = minOf(low, bar.low ?: bar.close, bar.open ?: bar.close, bar.close)
                high = maxOf(high, bar.high ?: bar.close, bar.open ?: bar.close, bar.close)
            }
            if (low == Double.POSITIVE_INFINITY) {
                return if (logarithmic) ChartPriceRange(1.0, 10.0, logarithmic = true) else ChartPriceRange(0.0, 1.0)
            }
            if (logarithmic && low > 0.0) {
                val padding = maxOf(ln(high) - ln(low), 0.001) * 0.08
                return ChartPriceRange(low, high, logarithmic = true).fromAxis(ln(low) - padding, ln(high) + padding)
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
