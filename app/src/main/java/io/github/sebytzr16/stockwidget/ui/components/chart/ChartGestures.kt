package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import io.github.sebytzr16.stockwidget.core.chart.ChartPriceRange
import io.github.sebytzr16.stockwidget.core.chart.ChartViewport
import kotlin.math.abs
import kotlin.math.exp

internal class ChartGestureBounds(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
    val priceBottom: Float,
    val prices: ChartPriceRange,
    val priceGestures: Boolean,
)

private enum class DragRegion { PLOT, PRICE, TIME }

/** A vertical zoom of the price scale around [anchorY], the y where the gesture started. */
internal fun ChartViewport.zoomPrice(panY: Float, anchorY: Float, frame: ChartGestureBounds): ChartViewport {
    val height = (frame.priceBottom - frame.top).coerceAtLeast(1f)
    val anchor = (1 - (anchorY - frame.top) / height).toDouble().coerceIn(0.0, 1.0)
    val scale = price?.takeIf { it.logarithmic == frame.prices.logarithmic } ?: frame.prices
    return copy(price = scale.zoom(exp((-panY / height * 2).toDouble()), anchor))
}

internal suspend fun PointerInputScope.detectChartNavigation(
    navigation: () -> ChartNavigation?,
    barCount: () -> Int,
    bounds: () -> ChartGestureBounds,
) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val initial = bounds()
        val region = when {
            down.position.y > initial.bottom -> DragRegion.TIME
            down.position.x > initial.right -> DragRegion.PRICE
            else -> DragRegion.PLOT
        }
        var dragged = false
        var travel = Offset.Zero
        var requestedEarlier = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) break
            var pan = event.calculatePan()
            val zoom = event.calculateZoom().toDouble()
            if (!dragged) {
                travel += pan
                dragged = abs(travel.x) > viewConfiguration.touchSlop ||
                    abs(travel.y) > viewConfiguration.touchSlop || zoom != 1.0
                if (dragged) pan = travel
            }
            if (!dragged || (pan == Offset.Zero && zoom == 1.0)) continue
            val nav = navigation() ?: break
            val frame = bounds()
            val width = (frame.right - frame.left).coerceAtLeast(1f)
            val count = barCount()
            val focal = if (zoom == 1.0) 0.5 else {
                val centroid = event.calculateCentroid(useCurrent = false)
                ((centroid.x - frame.left) / width).toDouble()
            }
            var pastLeft = false
            nav.onViewport { current ->
                when {
                    region == DragRegion.PRICE && frame.priceGestures -> current.zoomPrice(pan.y, down.position.y, frame)
                    region == DragRegion.TIME -> current.zoom(exp((pan.x / width * 2).toDouble()), 1.0, count)
                    region == DragRegion.PLOT -> {
                        val scaled = current.zoom(zoom, focal, count)
                        val shift = -pan.x / width * scaled.span
                        pastLeft = shift < 0 && scaled.start + shift < 0
                        scaled.pan(shift, count)
                    }
                    else -> current
                }
            }
            if (pastLeft && !requestedEarlier) {
                requestedEarlier = true
                nav.onEarlier()
            }
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}
