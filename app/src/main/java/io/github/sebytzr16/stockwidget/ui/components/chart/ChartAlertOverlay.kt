package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.chart.AlertTagLayout
import io.github.sebytzr16.stockwidget.core.chart.ChartAlertLevel
import kotlin.math.abs

class ChartAlertActions(
    val onCreate: (Double, AlertKind) -> Unit,
    val onEdit: (PriceAlert) -> Unit,
    val onMove: (PriceAlert, Double) -> Unit,
    val onDelete: (PriceAlert) -> Unit,
)

/** The resource naming an alert kind, shared by its tag and its accessibility label. */
internal fun chartAlertKindResource(kind: AlertKind): Int = when (kind) {
    AlertKind.ABOVE -> R.string.alert_kind_above
    AlertKind.BELOW -> R.string.alert_kind_below
    AlertKind.MOVE -> R.string.alert_kind_move
    AlertKind.PCT_PERIOD -> R.string.alert_kind_period
    AlertKind.HIGH_52W -> R.string.alert_kind_high
    AlertKind.LOW_52W -> R.string.alert_kind_low
    AlertKind.EARNINGS -> R.string.alert_kind_earnings
    AlertKind.DIVIDEND -> R.string.alert_kind_dividend
    AlertKind.LADDER -> R.string.alert_kind_ladder
    // The kinds below are never drawn on the price scale; only ABOVE/BELOW/LADDER reach here.
    AlertKind.VOLUME_SPIKE -> R.string.alert_kind_volume_spike
    AlertKind.RSI_ABOVE -> R.string.alert_kind_rsi_above
    AlertKind.RSI_BELOW -> R.string.alert_kind_rsi_below
    AlertKind.MACD_BULLISH -> R.string.alert_kind_macd_bullish
    AlertKind.MACD_BEARISH -> R.string.alert_kind_macd_bearish
    AlertKind.SMA_ABOVE -> R.string.alert_kind_sma_above
    AlertKind.SMA_BELOW -> R.string.alert_kind_sma_below
    AlertKind.PORTFOLIO_ABOVE -> R.string.alert_kind_portfolio_above
    AlertKind.PORTFOLIO_BELOW -> R.string.alert_kind_portfolio_below
    AlertKind.PORTFOLIO_MOVE -> R.string.alert_kind_portfolio_move
}

internal class ChartAlertMark(
    val level: ChartAlertLevel,
    val y: Float,
    val color: Color,
    val tag: ChartAlertTag?,
)

internal class ChartAlertTag(val text: TextLayoutResult, val rect: Rect, val color: Color) {
    val textColor = if (color.luminance() > 0.35f) Color.Black else Color.White
}

internal fun DrawScope.drawChartAlerts(
    marks: List<ChartAlertMark>,
    left: Float,
    right: Float,
    dash: PathEffect,
    /** Whether the tags sit over the plot at its left instead of in the right-hand gutter. */
    inside: Boolean = false,
) {
    val corner = CornerRadius(3.dp.toPx())
    for (index in marks.indices) {
        val mark = marks[index]
        val tag = mark.tag
        val ladder = mark.level.alert.kind == AlertKind.LADDER
        drawLine(
            mark.color, Offset(left, mark.y), Offset(right, mark.y),
            strokeWidth = if (ladder) 0.7.dp.toPx() else 1.dp.toPx(), pathEffect = dash,
        )
        if (tag != null) {
            val box = tag.rect
            // A tag shifted off its line is tied back to it: from the scale's edge to a gutter
            // tag, or down its own right edge for an inline tag at the plot's left.
            if (abs(box.center.y - mark.y) > 1f) {
                val (lineX, tagX) = AlertTagLayout.connector(inside, right, box.left, box.right)
                drawLine(mark.color, Offset(lineX, mark.y), Offset(tagX, box.center.y))
            }
            drawRoundRect(tag.color, box.topLeft, Size(box.width, box.height), corner)
            drawText(tag.text, color = tag.textColor, topLeft = Offset(box.left + 3.dp.toPx(), box.top + 1.dp.toPx()))
        }
    }
}

/**
 * The scale owns its touch stream so a tag drag cannot pan or scrub the plot. Multi-pointer
 * gestures are the exception to tag handling: they zoom the price scale here, with the same
 * `calculatePan` math the chart's navigator uses for its price region, so a pinch over the tags
 * zooms exactly as a pinch over the bare scale did before the overlay existed.
 */
internal suspend fun PointerInputScope.detectAlertScaleGestures(
    chartTop: () -> Float,
    bounds: () -> ChartGestureBounds,
    marks: () -> List<ChartAlertMark>,
    navigation: () -> ChartNavigation?,
    onHold: (Float) -> Unit,
    onTap: (PriceAlert) -> Unit,
    onDrag: (ChartAlertLevel, Float) -> Unit,
    onRelease: (ChartAlertLevel, Float) -> Unit,
    onCancel: () -> Unit,
) {
    awaitEachGesture {
        // The down is consumed so the chart's navigator does not treat this scale press as its own;
        // a pinch is then zoomed here with the same math instead of falling through.
        val down = awaitFirstDown()
        down.consume()
        val frame = bounds()
        val y = down.position.y + chartTop()
        val x = down.position.x + frame.right
        val hitInset = 4.dp.toPx()
        val hit = marks().asSequence().filter { mark ->
            val rect = mark.tag?.rect ?: return@filter false
            x >= rect.left - hitInset && x <= rect.right + hitInset &&
                y >= rect.top - hitInset && y <= rect.bottom + hitInset
        }.minByOrNull { abs(it.tag!!.rect.center.y - y) }
        val level = hit?.level
        val movable = level != null && level.alert.kind != AlertKind.LADDER
        // Keep the initial grab offset, including for a label shifted to avoid another one.
        val dragStartY = hit?.y ?: y
        when (pressOutcome(down, y, frame, navigation, onTap = { level?.let { onTap(it.alert) } })) {
            // A lift, or a pinch already applied, ends the gesture before anything is created.
            PressOutcome.RELEASED, PressOutcome.PINCHED -> return@awaitEachGesture
            // A long press over empty scale offers a new alert at the finger and ends the gesture.
            PressOutcome.HELD -> if (level == null) {
                onHold(y)
                return@awaitEachGesture
            }
            PressOutcome.DRAGGED -> Unit
        }
        // A tag follows the finger (or opens on a plain tap); the bare scale zooms instead.
        if (level != null) dragTag(down, level, movable, dragStartY, onTap, onDrag, onRelease, onCancel)
        else dragScale(down, y, frame, navigation, onCancel)
    }
}

private enum class PressOutcome { HELD, RELEASED, PINCHED, DRAGGED }

/**
 * Waits out the long-press timeout while the finger stays put. A lift reports [RELEASED] after
 * [onTap]; a move past the touch slop reports [DRAGGED]; a second pointer reports [PINCHED] after
 * the pinch has been applied. The timeout itself reports [HELD].
 */
private suspend fun AwaitPointerEventScope.pressOutcome(
    down: PointerInputChange,
    anchorY: Float,
    frame: ChartGestureBounds,
    navigation: () -> ChartNavigation?,
    onTap: () -> Unit,
): PressOutcome {
    val start = down.position
    val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent()
            // A second pointer ends the wait; the pinch then runs without the long-press timeout.
            if (event.multiPointer) return@withTimeoutOrNull PressOutcome.PINCHED
            val change = event.changes.singleOrNull() ?: return@withTimeoutOrNull PressOutcome.PINCHED
            if (change.isConsumed) return@withTimeoutOrNull PressOutcome.RELEASED
            change.consume()
            if (!change.pressed) {
                onTap()
                return@withTimeoutOrNull PressOutcome.RELEASED
            }
            if ((change.position - start).getDistance() > viewConfiguration.touchSlop) {
                return@withTimeoutOrNull PressOutcome.DRAGGED
            }
        }
        @Suppress("UNREACHABLE_CODE")
        PressOutcome.HELD
    }
    // The wait stopped on a second pointer, so currentEvent holds the first pinch frame.
    if (early == PressOutcome.PINCHED) {
        pinch(anchorY, frame, navigation)
        return PressOutcome.PINCHED
    }
    return early ?: PressOutcome.HELD
}

/** Drags the grabbed tag, or opens it on a lift that never moved past the touch slop. */
private suspend fun AwaitPointerEventScope.dragTag(
    down: PointerInputChange,
    level: ChartAlertLevel,
    movable: Boolean,
    dragStartY: Float,
    onTap: (PriceAlert) -> Unit,
    onDrag: (ChartAlertLevel, Float) -> Unit,
    onRelease: (ChartAlertLevel, Float) -> Unit,
    onCancel: () -> Unit,
) {
    var moved = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            // A second pointer turns this into the chart's pinch instead of a tag move.
            if (event.multiPointer) return
            val change = event.changes.singleOrNull() ?: return
            if (change.isConsumed) return
            change.consume()
            val dragY = dragStartY + change.position.y - down.position.y
            if (!change.pressed) {
                if (movable && moved) onRelease(level, dragY) else if (!moved) onTap(level.alert)
                return
            }
            moved = moved || (change.position - down.position).getDistance() > viewConfiguration.touchSlop
            if (movable && moved) onDrag(level, dragY)
        }
    } finally {
        onCancel()
    }
}

/** Drags the scale itself: a vertical zoom, the same as the chart's price-region drag. */
private suspend fun AwaitPointerEventScope.dragScale(
    down: PointerInputChange,
    anchorY: Float,
    frame: ChartGestureBounds,
    navigation: () -> ChartNavigation?,
    onCancel: () -> Unit,
) {
    var previous = down.position.y
    try {
        while (true) {
            val event = awaitPointerEvent()
            if (event.multiPointer) {
                pinch(anchorY, frame, navigation)
                return
            }
            val change = event.changes.singleOrNull() ?: return
            if (change.isConsumed) return
            change.consume()
            if (!change.pressed) return
            val nav = navigation()
            val delta = change.position.y - previous
            if (nav != null && !nav.scrubMode && delta != 0f) {
                nav.onViewport { current -> current.zoomPrice(delta, anchorY, frame) }
            }
            previous = change.position.y
        }
    } finally {
        onCancel()
    }
}

/**
 * Zooms the price scale by a pinch's vertical travel until every pointer lifts. This mirrors the
 * price-region branch of [detectChartNavigation], so a pinch over the tags reads as it did over
 * the bare scale before the overlay existed.
 */
private suspend fun AwaitPointerEventScope.pinch(
    anchorY: Float,
    frame: ChartGestureBounds,
    navigation: () -> ChartNavigation?,
): PressOutcome {
    var event = currentEvent
    while (event.changes.any { it.pressed }) {
        val pan = event.calculatePan().y
        val nav = navigation()
        if (nav != null && !nav.scrubMode && pan != 0f) {
            nav.onViewport { current -> current.zoomPrice(pan, anchorY, frame) }
        }
        event.changes.forEach { it.consume() }
        event = awaitPointerEvent()
    }
    event.changes.forEach { it.consume() }
    return PressOutcome.PINCHED
}

private val PointerEvent.multiPointer: Boolean get() = changes.size > 1
