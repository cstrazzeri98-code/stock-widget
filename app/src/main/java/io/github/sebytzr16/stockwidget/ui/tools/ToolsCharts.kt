package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One line on [MultiLineChart]; without [times] the points are evenly spaced left to right. */
data class ChartLine(val points: List<Double>, val color: Color, val times: List<Long>? = null)

/**
 * Draws up to a few series on one scale. Lines with matching [ChartLine.times] are placed on
 * one shared time axis, so series that start on different dates still compare the same dates.
 * A dashed zero line appears when the data spans it (normalized performance charts); otherwise
 * only the data range is used.
 */
@Composable
fun MultiLineChart(lines: List<ChartLine>, modifier: Modifier = Modifier) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val valid = lines.filter { it.points.size >= 2 && it.points.all { p -> p.isFinite() } }
        if (valid.isEmpty()) return@Canvas
        val all = valid.flatMap { it.points }
        var min = all.min()
        var max = all.max()
        if (max - min < 1e-9) {
            min -= 1.0
            max += 1.0
        }
        val pad = 6.dp.toPx()
        val width = size.width - 2 * pad
        val height = size.height - 2 * pad
        fun y(value: Double): Float = (pad + height * (1.0 - (value - min) / (max - min))).toFloat()

        val timed = valid.filter { line ->
            line.times != null && line.times.size == line.points.size
        }.flatMap { it.times.orEmpty() }
        val timeMin = timed.minOrNull()
        val timeMax = timed.maxOrNull()

        if (min < 0.0 && max > 0.0) {
            drawLine(
                color = grid,
                start = Offset(pad, y(0.0)),
                end = Offset(size.width - pad, y(0.0)),
                strokeWidth = 1.dp.toPx(),
            )
        }
        for (line in valid) {
            val times = line.times
            val xs = if (times != null && times.size == line.points.size &&
                timeMin != null && timeMax != null && timeMax > timeMin
            ) {
                times.map { time ->
                    pad + width * (((time - timeMin).toDouble() / (timeMax - timeMin).toDouble()).toFloat())
                }
            } else {
                List(line.points.size) { i -> pad + width * i / (line.points.size - 1) }
            }
            val path = Path().apply {
                moveTo(xs[0], y(line.points[0]))
                for (i in 1 until line.points.size) {
                    lineTo(xs[i], y(line.points[i]))
                }
            }
            drawPath(
                path = path,
                color = line.color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

/** A labelled 0..1 share with a bar, used for concentration and category breakdowns. */
@Composable
fun WeightBar(label: String, weight: Double, valueText: String, modifier: Modifier = Modifier) {
    val fraction = weight.toFloat().coerceIn(0f, 1f)
    Column(modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier.fillMaxWidth(fraction).fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}
