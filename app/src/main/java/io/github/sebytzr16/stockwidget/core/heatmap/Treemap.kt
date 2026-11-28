package io.github.sebytzr16.stockwidget.core.heatmap

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** One laid-out treemap cell in normalized coordinates (0..1) or pixels when a size is passed. */
data class TreemapTile(
    val id: String,
    /** The original weight this tile represents (e.g. market cap or 1 when equal). */
    val value: Double,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
) {
    val area: Double get() = width * height
}

/**
 * Squarified treemap (Bruls, Huizing, van Wijk). Tiles are laid out from the largest to the
 * smallest weight, keeping each row as square as possible. The result is deterministic and
 * pure, so the layout can be tested without Android.
 */
object Treemap {

    private class Cell(val id: String, val value: Double, val area: Double)

    fun layout(
        values: List<Pair<String, Double>>,
        width: Double = 1.0,
        height: Double = 1.0,
    ): List<TreemapTile> {
        if (width <= 0.0 || height <= 0.0) return emptyList()
        val positive = values.filter { it.second.isFinite() && it.second > 0.0 }
        if (positive.isEmpty()) return emptyList()
        val total = positive.sumOf { it.second }
        if (total <= 0.0) return emptyList()
        val scale = width * height / total
        // Largest first gives the classic squarified look; ties keep the caller's order.
        val cells = positive
            .map { (id, value) -> Cell(id, value, value * scale) }
            .sortedByDescending { it.area }

        val out = ArrayList<TreemapTile>(cells.size)
        var x = 0.0
        var y = 0.0
        var w = width
        var h = height
        var start = 0
        while (start < cells.size) {
            val shortSide = min(w, h)
            if (shortSide <= 0.0) break
            var end = start + 1
            var rowArea = cells[start].area
            var best = worst(cells, start, end, rowArea, shortSide)
            while (end < cells.size) {
                val candidateArea = rowArea + cells[end].area
                val ratio = worst(cells, start, end + 1, candidateArea, shortSide)
                if (ratio <= best) {
                    rowArea = candidateArea
                    best = ratio
                    end++
                } else {
                    break
                }
            }
            val rowThickness = rowArea / shortSide
            if (w >= h) {
                // A vertical column of this width, tiles stacked top to bottom.
                var top = y
                for (i in start until end) {
                    val tileHeight = if (rowThickness > 0.0) cells[i].area / rowThickness else 0.0
                    out += TreemapTile(cells[i].id, cells[i].value, x, top, rowThickness, tileHeight)
                    top += tileHeight
                }
                x += rowThickness
                w -= rowThickness
            } else {
                // A horizontal row of this height, tiles stacked left to right.
                var left = x
                for (i in start until end) {
                    val tileWidth = if (rowThickness > 0.0) cells[i].area / rowThickness else 0.0
                    out += TreemapTile(cells[i].id, cells[i].value, left, y, tileWidth, rowThickness)
                    left += tileWidth
                }
                y += rowThickness
                h -= rowThickness
            }
            start = end
        }
        return out
    }

    /** The worst (largest) aspect ratio of tiles start until end in a row of [sum] area. */
    private fun worst(cells: List<Cell>, start: Int, end: Int, sum: Double, shortSide: Double): Double {
        var smallest = Double.MAX_VALUE
        var largest = 0.0
        for (i in start until end) {
            val area = cells[i].area
            if (area < smallest) smallest = area
            if (area > largest) largest = area
        }
        if (smallest <= 0.0 || sum <= 0.0) return Double.MAX_VALUE
        val side2 = shortSide * shortSide
        val sum2 = sum * sum
        return max(side2 * largest / sum2, sum2 / (side2 * smallest))
    }
}

/**
 * Diverging green/red heat colours for the heatmap. Kept as plain ARGB integers so the scale
 * is testable on the JVM; the UI converts them to Compose colors.
 */
object HeatColors {

    /** The move that reaches full colour strength. */
    const val FULL_SCALE_PERCENT = 3.0

    /** -1 (full red) to +1 (full green); 0 for an unknown or unchanged move. */
    fun level(changePercent: Double?): Float {
        if (changePercent == null || !changePercent.isFinite()) return 0f
        return (changePercent / FULL_SCALE_PERCENT).coerceIn(-1.0, 1.0).toFloat()
    }

    /** [neutral] for null/unknown, otherwise a blend toward [up] or [down]. */
    fun argb(changePercent: Double?, neutral: Int, up: Int, down: Int): Int {
        val level = level(changePercent)
        val strength = abs(level)
        if (strength == 0f) return neutral
        // Even a small move is visible, while the strongest move stays readable.
        val blend = 0.18f + 0.62f * strength
        return blend(neutral, if (level > 0f) up else down, blend)
    }

    /**
     * Label text (black or white) that contrasts with [fill]. A strong move can take a cell
     * all the way to the theme's up/down colour, so a fixed onSurface label becomes unreadable.
     */
    fun labelColor(fill: Int): Int {
        val l = luminance(fill)
        // WCAG contrast ratios against black and white; black wins above L ~= 0.179.
        val blackContrast = (l + 0.05) / 0.05
        val whiteContrast = 1.05 / (l + 0.05)
        return if (blackContrast >= whiteContrast) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }

    /** Relative luminance (WCAG) of an ARGB colour, ignoring alpha. */
    private fun luminance(argb: Int): Double {
        fun linear(shift: Int): Double {
            val c = (argb ushr shift and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }

    /** Linear ARGB blend where [t] is 0 (from) to 1 (to), alpha included. */
    fun blend(from: Int, to: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val a = channel(from, to, f, 24)
        val r = channel(from, to, f, 16)
        val g = channel(from, to, f, 8)
        val b = channel(from, to, f, 0)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun channel(from: Int, to: Int, t: Float, shift: Int): Int {
        val start = from ushr shift and 0xFF
        val end = to ushr shift and 0xFF
        return (start + (end - start) * t).toInt().coerceIn(0, 255)
    }
}
