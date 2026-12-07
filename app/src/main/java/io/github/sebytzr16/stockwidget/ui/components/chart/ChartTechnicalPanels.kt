package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.chart.BollingerBands
import io.github.sebytzr16.stockwidget.core.chart.Macd
import kotlin.math.abs

internal val bollingerColor = Color(0xFF368CAE)
internal val rsiGuideLevels = listOf(70.0, 30.0)
private val rsiColor = Color(0xFF9974D1)
private val macdColor = Color(0xFF368CAE)
private val signalColor = Color(0xFFE09536)
private val positiveHistogram = Color(0xFF16A466)
private val negativeHistogram = Color(0xFFE34C55)

internal class ChartTechnicalSeries(
    val bollinger: List<BollingerBands?>?,
    val rsi: List<Double?>?,
    val macd: List<Macd?>?,
) {
    val panelCount: Int get() = (if (rsi != null) 1 else 0) + (if (macd != null) 1 else 0)
}

internal class ChartOscillatorPanel(
    val top: Float,
    val bottom: Float,
    val guides: FloatArray,
    val paths: List<Pair<Path, Color>>,
    val histogram: FloatArray = FloatArray(0),
)

internal fun buildRsiPanel(
    values: List<Double?>,
    xs: FloatArray,
    top: Float,
    bottom: Float,
    labelHeight: Float,
): ChartOscillatorPanel {
    val traceTop = minOf(top + labelHeight, (top + bottom) / 2)
    fun y(value: Double) = (bottom - (bottom - traceTop) * value / 100.0).toFloat()
    return ChartOscillatorPanel(
        top, bottom, rsiGuideLevels.map(::y).toFloatArray(),
        listOfNotNull(pathThrough(xs, values, ::y)?.let { it to rsiColor }),
    )
}

internal fun buildMacdPanel(
    values: List<Macd?>,
    xs: FloatArray,
    top: Float,
    bottom: Float,
    labelHeight: Float,
): ChartOscillatorPanel {
    // Center the zero guide and use the same scale for the two lines and histogram.
    val limit = (values.maxOfOrNull {
        maxOf(abs(it?.line ?: 0.0), abs(it?.signal ?: 0.0), abs(it?.histogram ?: 0.0))
    } ?: 0.0).coerceAtLeast(1e-12) * 1.08
    val traceTop = minOf(top + labelHeight, (top + bottom) / 2)
    val zero = (traceTop + bottom) / 2
    fun y(value: Double) = (zero - (bottom - zero) * (value / limit)).toFloat()
    return ChartOscillatorPanel(
        top, bottom, floatArrayOf(zero),
        listOfNotNull(
            pathThrough(xs, values.map { it?.line }, ::y)?.let { it to macdColor },
            pathThrough(xs, values.map { it?.signal }, ::y)?.let { it to signalColor },
        ),
        FloatArray(xs.size) { i -> values[i]?.histogram?.let(::y) ?: Float.NaN },
    )
}

internal fun DrawScope.drawOscillator(
    panel: ChartOscillatorPanel,
    left: Float,
    right: Float,
    xs: FloatArray,
    panPx: Float,
    candleWidth: Float,
    grid: Color,
    stroke: Stroke,
    guideDash: PathEffect? = null,
) {
    val guide = grid.copy(alpha = 0.3f)
    val hairline = 1.dp.toPx()
    drawLine(guide, Offset(left, panel.top), Offset(right, panel.top), hairline)
    for (y in panel.guides) {
        drawLine(guide, Offset(left, y), Offset(right, y), hairline, pathEffect = guideDash)
    }
    clipRect(left, panel.top, right, panel.bottom) {
        translate(left = panPx) {
            if (panel.histogram.isNotEmpty()) {
                val zero = panel.guides[0]
                val width = candleWidth.coerceAtMost(6.dp.toPx())
                for (i in panel.histogram.indices) {
                    val y = panel.histogram[i]
                    if (y.isFinite() && y != zero) {
                        val color = if (y < zero) positiveHistogram else negativeHistogram
                        drawLine(color, Offset(xs[i], zero), Offset(xs[i], y), width)
                    }
                }
            }
            for ((path, color) in panel.paths) drawPath(path, color, style = stroke)
        }
    }
}

@Composable
internal fun OscillatorLabel(
    technicals: ChartTechnicalSeries,
    selected: Int?,
    macd: Boolean,
    background: Color,
    modifier: Modifier,
) {
    val text = if (macd) {
        if (selected == null) stringResource(R.string.chart_macd) else {
            val value = technicals.macd?.getOrNull(selected)
            stringResource(
                R.string.chart_macd_readout,
                Fmt.price(value?.line, ""), Fmt.price(value?.signal, ""), Fmt.price(value?.histogram, ""),
            )
        }
    } else {
        if (selected == null) stringResource(R.string.chart_rsi) else {
            val value = technicals.rsi?.getOrNull(selected)
            stringResource(R.string.chart_rsi_readout, Fmt.available(value) { Fmt.number(it, 2) })
        }
    }
    Text(
        text,
        modifier.background(background).padding(horizontal = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = if (macd) macdColor else rsiColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
