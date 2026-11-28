package io.github.sebytzr16.stockwidget.core.chart

/**
 * Where the label of a shaded one-day segment goes: the pre-market one at the top-left of its
 * segment, the after-hours one right-aligned at the segment's right edge and clamped inside the
 * whole plot. An after-hours label that would cover one already placed drops to the bottom of the
 * plot just above the baseline instead of taking a second line, so a segment shows one label only.
 */
object ChartLabels {

    /** A placed label in device pixels. */
    data class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
        val right: Float get() = left + width
        val bottom: Float get() = top + height

        fun intersects(other: Box): Boolean =
            left < other.right && right > other.left && top < other.bottom && bottom > other.top
    }

    /**
     * The box of one segment's label. [placed] holds the labels already drawn; the after-hours
     * one moves to the bottom of the plot, [bottomInset] above [plotBottom], when it would cover
     * one of them.
     */
    fun segmentLabel(
        segmentLeft: Float,
        segmentRight: Float,
        preMarket: Boolean,
        labelWidth: Float,
        labelHeight: Float,
        top: Float,
        plotLeft: Float,
        plotRight: Float,
        plotBottom: Float,
        placed: List<Box> = emptyList(),
        inset: Float = 0f,
        bottomInset: Float = 0f,
    ): Box {
        // Never wider than the plot: keep the whole label inside the chart's plotting area.
        val maxLeft = (plotRight - labelWidth).coerceAtLeast(plotLeft)
        val left = if (preMarket) {
            (segmentLeft + inset).coerceIn(plotLeft, maxLeft)
        } else {
            (segmentRight - inset - labelWidth).coerceIn(plotLeft, maxLeft)
        }
        val box = Box(left, top, labelWidth, labelHeight)
        if (!preMarket && placed.any { box.intersects(it) }) {
            return Box(left, (plotBottom - bottomInset - labelHeight).coerceAtLeast(top), labelWidth, labelHeight)
        }
        return box
    }
}
