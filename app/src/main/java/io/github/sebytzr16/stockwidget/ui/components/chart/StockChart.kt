package io.github.sebytzr16.stockwidget.ui.components.chart

import android.content.Context
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.chart.ChartBar
import io.github.sebytzr16.stockwidget.core.chart.ChartLabels
import io.github.sebytzr16.stockwidget.core.chart.ChartMath
import io.github.sebytzr16.stockwidget.core.chart.CompareLine
import io.github.sebytzr16.stockwidget.core.chart.DayWindow
import io.github.sebytzr16.stockwidget.core.chart.chartBars
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlin.math.abs

/** How the price series is drawn: a filled line, or one candle per bar. */
enum class ChartMode { LINE, CANDLE }

/**
 * What the user chose to see. Held by the screen so the inline chart, its full-screen view and
 * a rotation all show the same thing.
 */
data class ChartSettings(
    val mode: ChartMode = ChartMode.LINE,
    val volume: Boolean = false,
    /** Moving-average windows drawn over the price, from [ChartMath.AVERAGES]. */
    val averages: Set<Int> = emptySet(),
    /** Whether a one-day chart includes its pre- and post-market bars; the regular session only by default. */
    val extended: Boolean = false,
)

/** Keeps the chart's choices across rotation without making them Parcelable. */
val ChartSettingsSaver: Saver<ChartSettings, Any> = listSaver(
    save = {
        listOf(it.mode.name, it.volume.toString(), it.averages.sorted().joinToString(","), it.extended.toString())
    },
    restore = { saved ->
        ChartSettings(
            mode = ChartMode.entries.firstOrNull { it.name == saved.getOrNull(0) } ?: ChartMode.LINE,
            volume = saved.getOrNull(1).toBoolean(),
            averages = saved.getOrNull(2).orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet(),
            // Saved before extended hours existed: a missing entry means regular session only.
            extended = saved.getOrNull(3).toBoolean(),
        )
    },
)

/** Colours of the comparison overlay: the stock itself, then each symbol added to it. */
private val COMPARE_COLORS = listOf(
    Color(0xFF12A5A0),
    Color(0xFFCE7C27),
    Color(0xFF7E6BD9),
    Color(0xFFD14FA0),
)

/** One colour per moving average, so the shortest and the longest are told apart. */
private val AVERAGE_COLORS = listOf(Color(0xFFE0A030), Color(0xFF3C8CE0), Color(0xFF9B59B6))

/** The plot's top padding and the inset of a segment label from its segment and the baseline. */
private val plotPaddingTop = 10.dp
private val segmentLabelInset = 2.dp

/** The room the chart-options button keeps free at the plot's top-right: its 48dp touch target and padding. */
private val optionsInset = 52.dp

/**
 * The detail chart: a line or candles, an optional volume band below, moving averages, a
 * comparison overlay of other symbols as percent change, and a drag-to-inspect crosshair.
 * Pre- and post-market bars of a one-day chart are shaded and labelled when the user shows them.
 */
@Composable
fun StockChart(
    series: RangeSeries,
    symbol: String,
    quote: Quote?,
    range: ChartRange,
    settings: ChartSettings,
    onSettings: (ChartSettings) -> Unit,
    compare: List<CompareLine>,
    onScrub: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    controls: Boolean = true,
    onCompare: (() -> Unit)? = null,
    onClearCompare: (() -> Unit)? = null,
    onFullscreen: (() -> Unit)? = null,
) {
    // Pre- and post-market bars are dropped unless the user asked for them, so the default
    // one-day chart is a plain line of the regular session.
    val bars = remember(series, settings.extended) {
        val all = series.chartBars()
        if (settings.extended) all else ChartMath.regularOnly(all)
    }
    // A comparison needs the stock itself plus at least one other symbol.
    val comparing = compare.size >= 2
    var selected by remember(bars) { mutableStateOf<Int?>(null) }
    val scrubbed by rememberUpdatedState(onScrub)
    val description = stringResource(R.string.chart_description, displaySymbol(symbol), range.label)
    val context = LocalContext.current
    val up = (quote?.price ?: bars.lastOrNull()?.close ?: 0.0) >= (series.reference ?: bars.firstOrNull()?.close ?: 0.0)
    // The option is offered for a one-day chart and when the series carries such bars at all.
    val extendedAvailable = range == ChartRange.D1 || series.bars.any { it.extended }

    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = description }) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
            // Bars much denser than the screen are merged, so one frame stays cheap to draw.
            val shown = remember(bars, widthPx) {
                ChartMath.downsampleBars(bars, (widthPx / 2f).toInt().coerceAtLeast(2))
            }
            // A comparison is measured on the points, so its values follow the merged bars by time.
            val overlays = remember(series.points, compare, shown) {
                if (comparing) ChartMath.alignCompare(series.points, compare, shown) else compare
            }
            val day = remember(shown, range, quote?.pre, quote?.regular, quote?.post) {
                if (range == ChartRange.D1) ChartMath.dayWindow(shown, quote?.regular, quote?.pre, quote?.post) else null
            }
            // The one after-hours label that is drawn: the latest post-market price and its time
            // when the provider reports them, else the canvas names the segment and its start.
            val regularStart = day?.regularStart ?: quote?.regular?.start
            val extPrice = series.extPrice
            val afterHoursLabel = if (
                range == ChartRange.D1 && !comparing && shown.any { it.extended } && extPrice != null &&
                regularStart != null && series.extTime >= regularStart
            ) {
                stringResource(
                    R.string.chart_ext_readout,
                    stringResource(R.string.after_hours),
                    Fmt.price(extPrice, quote?.currency.orEmpty(), quote?.priceHint ?: -1),
                    DateUtils.formatDateTime(context, series.extTime, DateUtils.FORMAT_SHOW_TIME),
                )
            } else {
                null
            }
            ChartCanvas(
                bars = shown,
                day = day,
                settings = settings,
                compare = overlays,
                up = up,
                reference = series.reference,
                showReference = range == ChartRange.D1,
                selected = selected,
                onSelect = { index ->
                    selected = index
                    scrubbed(index?.let { shown.getOrNull(it)?.time })
                },
                afterHoursLabel = afterHoursLabel,
                labelInsetEnd = if (controls) optionsInset else 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
            val bar = selected?.let { shown.getOrNull(it) }
            // The options button sits at the top-right of the plot; the readout stops short of it.
            val readoutEnd = if (controls) optionsInset else 0.dp
            when {
                bar != null -> ChartReadout(
                    bar = bar,
                    range = range,
                    currency = quote?.currency.orEmpty(),
                    priceHint = quote?.priceHint ?: -1,
                    modifier = Modifier.align(Alignment.TopStart).padding(end = readoutEnd),
                )
                comparing -> CompareLegend(compare, Modifier.align(Alignment.TopStart).padding(end = readoutEnd))
            }
            if (controls) {
                ChartOptions(
                    settings = settings,
                    onSettings = onSettings,
                    comparing = comparing,
                    onCompare = onCompare,
                    onClearCompare = onClearCompare,
                    onFullscreen = onFullscreen,
                    extendedAvailable = extendedAvailable,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ChartOptions(
    settings: ChartSettings,
    onSettings: (ChartSettings) -> Unit,
    comparing: Boolean,
    onCompare: (() -> Unit)?,
    onClearCompare: (() -> Unit)?,
    onFullscreen: (() -> Unit)?,
    extendedAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    // Every choice closes the menu before it takes effect.
    fun pick(change: () -> Unit) {
        open = false
        change()
    }
    Box(modifier) {
        // The default IconButton keeps a 48dp touch target around its small glyph.
        IconButton(onClick = { open = true }) {
            AppIcon(R.drawable.ic_more_vert, stringResource(R.string.chart_options), Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Pre- and post-market bars only exist on a one-day chart.
            if (extendedAvailable) {
                ChartOption(stringResource(R.string.chart_extended), settings.extended) {
                    pick { onSettings(settings.copy(extended = !settings.extended)) }
                }
                HorizontalDivider()
            }
            // Candle, volume and average controls describe prices, which a percent overlay hides.
            if (!comparing) {
                ChartOption(stringResource(R.string.chart_mode_line), settings.mode == ChartMode.LINE) {
                    pick { onSettings(settings.copy(mode = ChartMode.LINE)) }
                }
                ChartOption(stringResource(R.string.chart_mode_candle), settings.mode == ChartMode.CANDLE) {
                    pick { onSettings(settings.copy(mode = ChartMode.CANDLE)) }
                }
                ChartOption(stringResource(R.string.chart_volume_toggle), settings.volume) {
                    pick { onSettings(settings.copy(volume = !settings.volume)) }
                }
                ChartMath.AVERAGES.forEach { period ->
                    ChartOption(stringResource(R.string.chart_average, period), period in settings.averages) {
                        pick {
                            val averages = if (period in settings.averages) settings.averages - period else settings.averages + period
                            onSettings(settings.copy(averages = averages))
                        }
                    }
                }
                HorizontalDivider()
            }
            if (onCompare != null) ChartOption(stringResource(R.string.chart_compare), comparing) { pick { onCompare() } }
            if (comparing && onClearCompare != null) {
                ChartOption(stringResource(R.string.chart_compare_clear), false) { pick { onClearCompare() } }
            }
            if (onFullscreen != null) ChartOption(stringResource(R.string.chart_fullscreen), false) { pick { onFullscreen() } }
        }
    }
}

/** One checkable row of the chart's options menu: a check icon marks the choice in force. */
@Composable
private fun ChartOption(label: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1) },
        leadingIcon = if (checked) {
            { AppIcon(R.drawable.ic_check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
        onClick = onClick,
    )
}

/** The open, high, low, close and volume of the bar being inspected, with its time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartReadout(bar: ChartBar, range: ChartRange, currency: String, priceHint: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val text3 = LocalPalette.current.text3
    FlowRow(
        modifier.padding(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Text(chartTimeLabel(context, bar.time, range), style = MaterialTheme.typography.labelSmall, color = text3)
        Text(
            stringResource(
                R.string.chart_readout_prices,
                Fmt.price(bar.open, currency, priceHint),
                Fmt.price(bar.high, currency, priceHint),
                Fmt.price(bar.low, currency, priceHint),
                Fmt.price(bar.close, currency, priceHint),
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.chart_readout_volume, Fmt.compact(bar.volume)),
            style = MaterialTheme.typography.labelSmall,
            color = text3,
        )
    }
}

/** The compared symbols with their change so far, each next to the colour of its line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompareLegend(lines: List<CompareLine>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.padding(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        lines.forEachIndexed { i, line ->
            val color = COMPARE_COLORS[i % COMPARE_COLORS.size]
            val label = displaySymbol(line.symbol) + " " + Fmt.percent(line.latest)
            Row(Modifier.clearAndSetSemantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(4.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
            }
        }
    }
}

/** The canvas itself: everything it draws is measured and built once per size or data change. */
@Composable
private fun ChartCanvas(
    bars: List<ChartBar>,
    day: DayWindow?,
    settings: ChartSettings,
    compare: List<CompareLine>,
    up: Boolean,
    reference: Double?,
    showReference: Boolean,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    /** The single after-hours label, with its price and time, when the provider reports them. */
    afterHoursLabel: String?,
    /** Room kept clear at the plot's right edge for the options button, so a label never hides under it. */
    labelInsetEnd: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val view = LocalView.current
    val cursorColor = MaterialTheme.colorScheme.onSurfaceVariant
    val background = MaterialTheme.colorScheme.background
    // A segment label is drawn over the price line, so it needs its own surface behind it.
    val labelBackground = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
    val upColor = palette.upLine
    val downColor = palette.downLine
    val segmentColor = palette.text3.copy(alpha = 0.12f)
    val gridColor = palette.text3
    val picked by rememberUpdatedState(onSelect)
    val context = LocalContext.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = palette.text3, fontSize = 10.sp)
    val preMarket = stringResource(R.string.pre_market)
    val afterHours = stringResource(R.string.after_hours)
    val volumeText = stringResource(R.string.chart_volume_label)
    val lineColor = if (up) upColor else downColor
    // The brush, the pens and the dashed baseline are reused, so a frame only paints.
    val areaBrush = remember(lineColor) { Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.22f), Color.Transparent)) }
    val dash = remember(density) {
        val on = with(density) { 3.dp.toPx() }
        PathEffect.dashPathEffect(floatArrayOf(on, on))
    }
    val lineStroke = remember(density) {
        Stroke(width = with(density) { 2.25.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val compareStroke = remember(density) {
        Stroke(width = with(density) { 2.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val averageStroke = remember(density) {
        Stroke(width = with(density) { 1.5.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    BoxWithConstraints(modifier) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val padX = with(density) { 16.dp.toPx() }
        val padY = with(density) { plotPaddingTop.toPx() }
        val volumeLabel = remember(measurer, labelStyle, volumeText) {
            measurer.measure(AnnotatedString(volumeText), labelStyle)
        }
        val drawing = remember(bars, day, settings, compare, reference, showReference, widthPx, heightPx, padX, padY) {
            buildChartDrawing(bars, day, settings, compare, reference, showReference, widthPx, heightPx, padX, padY)
        }
        // Each shaded run is labelled once: the pre-market one with its name and start time, the
        // after-hours one with the latest post-market price and time when they are known.
        val segmentLabels = remember(drawing, measurer, labelStyle, preMarket, afterHours, afterHoursLabel) {
            drawing.segments.map { run ->
                val text = when {
                    run.preMarket -> "$preMarket ${DateUtils.formatDateTime(context, run.startTime, DateUtils.FORMAT_SHOW_TIME)}"
                    afterHoursLabel != null -> afterHoursLabel
                    else -> "$afterHours ${DateUtils.formatDateTime(context, run.startTime, DateUtils.FORMAT_SHOW_TIME)}"
                }
                measurer.measure(AnnotatedString(text), labelStyle)
            }
        }
        // Labels stop before the options button at the plot's right edge.
        val labelRight = drawing.plotRight - with(density) { labelInsetEnd.toPx() }
        Canvas(
            Modifier.fillMaxSize().pointerInput(drawing) {
                if (drawing.count < 2) return@pointerInput
                fun indexAt(x: Float): Int {
                    var best = 0
                    var bestDistance = Float.MAX_VALUE
                    for (i in 0 until drawing.count) {
                        val distance = abs(drawing.xs[i] - x)
                        if (distance < bestDistance) {
                            bestDistance = distance
                            best = i
                        }
                    }
                    return best
                }
                fun pick(i: Int) {
                    picked(i)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                detectHorizontalDragGestures(
                    onDragStart = { pick(indexAt(it.x)) },
                    onDragEnd = { picked(null) },
                    onDragCancel = { picked(null) },
                ) { change, _ ->
                    change.consume()
                    pick(indexAt(change.position.x))
                }
            }
        ) {
            drawChart(
                drawing = drawing,
                volumeLabel = volumeLabel,
                segmentLabels = segmentLabels,
                labelRight = labelRight,
                lineColor = lineColor,
                areaBrush = areaBrush,
                dash = dash,
                lineStroke = lineStroke,
                compareStroke = compareStroke,
                averageStroke = averageStroke,
                up = upColor,
                down = downColor,
                segment = segmentColor,
                grid = gridColor,
                cursor = cursorColor,
                background = background,
                labelBackground = labelBackground,
                selected = selected,
            )
        }
    }
}

/** A shaded run of pre- or post-market bars, from the time its first bar covers. */
private class ChartSegment(val startX: Float, val endX: Float, val startTime: Long, val preMarket: Boolean)

private class AveragePath(val period: Int, val path: Path, val color: Color)

private class ComparePath(val symbol: String, val path: Path, val color: Color)

/** Everything the canvas paints, in device pixels, computed once per size or data change. */
private class ChartDrawing(
    val bars: List<ChartBar>,
    val count: Int,
    val comparing: Boolean,
    /** Whether one candle per bar is drawn; false draws a close line instead. */
    val candles: Boolean,
    val xs: FloatArray,
    val highY: FloatArray,
    val lowY: FloatArray,
    val openY: FloatArray,
    val closeY: FloatArray,
    val candleWidth: Float,
    val plotLeft: Float,
    val plotRight: Float,
    val plotTop: Float,
    val plotBottom: Float,
    val volumeTop: Float,
    val volumeBottom: Float,
    val volumeY: FloatArray,
    val line: Path?,
    val area: Path?,
    val averages: List<AveragePath>,
    val compares: List<ComparePath>,
    val referenceY: Float?,
    val zeroY: Float?,
    val segments: List<ChartSegment>,
)

private fun buildChartDrawing(
    bars: List<ChartBar>,
    day: DayWindow?,
    settings: ChartSettings,
    compare: List<CompareLine>,
    reference: Double?,
    showReference: Boolean,
    width: Float,
    height: Float,
    padX: Float,
    padY: Float,
): ChartDrawing {
    val count = bars.size
    // A comparison replaces the price chart with percent change, which has its own scale.
    val comparing = compare.size >= 2
    // Candles need an open, high and low per bar; a close-only series still draws as a line.
    val candles = !comparing && settings.mode == ChartMode.CANDLE && ChartMath.hasOhlc(bars)
    val plotLeft = padX
    val plotWidth = ((width - padX).coerceAtLeast(plotLeft + 1f)) - plotLeft
    val plotRight = plotLeft + plotWidth
    val plotTop = padY
    val plotBottom = (height - padY).coerceAtLeast(plotTop + 1f)
    val showVolume = settings.volume && !comparing
    val bandHeight = (plotBottom - plotTop) * 0.18f
    val gap = (plotBottom - plotTop) * 0.03f
    val volumeBottom = plotBottom
    val volumeTop = plotBottom - bandHeight
    val priceBottom = if (showVolume) volumeTop - gap else plotBottom

    val values = if (comparing) compare.flatMap { it.values.filterNotNull() }
    else bars.flatMap { listOfNotNull(it.high, it.low, it.close) }
    var min = values.minOrNull() ?: 0.0
    var max = values.maxOrNull() ?: 1.0
    if (!comparing && showReference && reference != null && reference > 0.0) {
        min = minOf(min, reference)
        max = maxOf(max, reference)
    }
    if (max - min < 1e-9) {
        max += 1.0
        min -= 1.0
    }
    val margin = (max - min) * 0.06
    min -= margin
    max += margin
    val span = max - min
    val priceHeight = priceBottom - plotTop
    fun y(value: Double): Float = (plotTop + priceHeight * (1.0 - (value - min) / span)).toFloat()

    val xs = FloatArray(count) { i ->
        val f = day?.positions?.getOrNull(i) ?: if (count > 1) i.toFloat() / (count - 1) else 0f
        plotLeft + plotWidth * f
    }
    val candleWidth = (plotWidth / count.coerceAtLeast(1) * 0.62f).coerceIn(1f, 12f)

    val openY = FloatArray(count) { y(bars[it].open ?: bars[it].close) }
    val closeY = FloatArray(count) { y(bars[it].close) }
    val highY = FloatArray(count) { y(bars[it].high ?: bars[it].close) }
    val lowY = FloatArray(count) { y(bars[it].low ?: bars[it].close) }

    val maxVolume = bars.mapNotNull { it.volume }.maxOrNull() ?: 0L
    val volumeY = if (showVolume && maxVolume > 0L) {
        FloatArray(count) { i ->
            val volume = bars[i].volume
            if (volume == null) volumeBottom else (volumeBottom - bandHeight * (volume.toDouble() / maxVolume)).toFloat()
        }
    } else {
        FloatArray(0)
    }

    val line = if (!comparing && !candles && count >= 2) {
        Path().apply {
            moveTo(xs[0], closeY[0])
            for (i in 1 until count) lineTo(xs[i], closeY[i])
        }
    } else null
    val area = line?.let { path ->
        Path().apply {
            addPath(path)
            lineTo(xs[count - 1], priceBottom)
            lineTo(xs[0], priceBottom)
            close()
        }
    }

    val averages = if (comparing) emptyList() else settings.averages.sorted().mapNotNull { period ->
        val path = pathThrough(xs, ChartMath.movingAverage(bars.map { it.close }, period)) { y(it) } ?: return@mapNotNull null
        AveragePath(period, path, AVERAGE_COLORS[ChartMath.AVERAGES.indexOf(period).coerceAtLeast(0) % AVERAGE_COLORS.size])
    }

    val compares = if (!comparing) emptyList() else compare.mapIndexedNotNull { i, line ->
        val path = pathThrough(xs, line.values) { y(it) } ?: return@mapIndexedNotNull null
        ComparePath(line.symbol, path, COMPARE_COLORS[i % COMPARE_COLORS.size])
    }

    val referenceY = if (!comparing && showReference && reference != null && reference > 0.0) y(reference) else null
    val zeroY = if (comparing) y(0.0) else null

    val segments = ArrayList<ChartSegment>(2)
    var runStart = -1
    var runPreMarket = true
    for (i in 0..count) {
        val bar = if (i < count) bars[i] else null
        if (bar != null && bar.extended) {
            if (runStart < 0) {
                runStart = i
                runPreMarket = day == null || bar.time < day.regularStart
            }
        } else if (runStart >= 0) {
            segments += ChartSegment(xs[runStart], xs[i - 1], bars[runStart].time, runPreMarket)
            runStart = -1
        }
    }

    return ChartDrawing(
        bars = bars,
        count = count,
        comparing = comparing,
        candles = candles,
        xs = xs,
        highY = highY,
        lowY = lowY,
        openY = openY,
        closeY = closeY,
        candleWidth = candleWidth,
        plotLeft = plotLeft,
        plotRight = plotRight,
        plotTop = plotTop,
        plotBottom = plotBottom,
        volumeTop = volumeTop,
        volumeBottom = volumeBottom,
        volumeY = volumeY,
        line = line,
        area = area,
        averages = averages,
        compares = compares,
        referenceY = referenceY,
        zeroY = zeroY,
        segments = segments,
    )
}

/** A path through the known values of a series, broken where a value is missing. */
private fun pathThrough(xs: FloatArray, values: List<Double?>, y: (Double) -> Float): Path? {
    val path = Path()
    var penDown = false
    var drawn = false
    for (i in xs.indices) {
        val value = values.getOrNull(i)
        if (value == null || !value.isFinite()) {
            penDown = false
            continue
        }
        val py = y(value)
        if (penDown) path.lineTo(xs[i], py) else path.moveTo(xs[i], py)
        penDown = true
        drawn = true
    }
    return if (drawn) path else null
}

private fun DrawScope.drawChart(
    drawing: ChartDrawing,
    volumeLabel: TextLayoutResult,
    segmentLabels: List<TextLayoutResult>,
    /** The right edge a segment label may reach, clear of the options button when there is one. */
    labelRight: Float,
    lineColor: Color,
    areaBrush: Brush,
    dash: PathEffect,
    lineStroke: Stroke,
    compareStroke: Stroke,
    averageStroke: Stroke,
    up: Color,
    down: Color,
    segment: Color,
    grid: Color,
    cursor: Color,
    background: Color,
    labelBackground: Color,
    selected: Int?,
) {
    val right = drawing.xs.lastOrNull() ?: drawing.plotLeft

    // Pre- and post-market bars: a shaded band with its label, across the price area.
    drawing.segments.forEach { run ->
        val left = run.startX - drawing.candleWidth
        val end = run.endX + drawing.candleWidth
        drawRect(
            color = segment,
            topLeft = Offset(left, drawing.plotTop),
            size = Size((end - left).coerceAtLeast(1f), drawing.plotBottom - drawing.plotTop),
        )
        drawLine(grid.copy(alpha = 0.3f), Offset(end, drawing.plotTop), Offset(end, drawing.plotBottom), strokeWidth = 1.dp.toPx())
    }

    drawing.referenceY?.let { y ->
        drawLine(grid.copy(alpha = 0.6f), Offset(drawing.plotLeft, y), Offset(right, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
    }
    drawing.zeroY?.let { y ->
        drawLine(grid.copy(alpha = 0.6f), Offset(drawing.plotLeft, y), Offset(right, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
    }

    drawing.compares.forEach { line ->
        drawPath(line.path, line.color, style = compareStroke)
    }

    if (drawing.line != null && drawing.area != null) {
        drawPath(drawing.area, areaBrush)
        drawPath(drawing.line, lineColor, style = lineStroke)
    }

    if (!drawing.comparing && drawing.candles) {
        val half = drawing.candleWidth / 2f
        for (i in 0 until drawing.count) {
            val bar = drawing.bars[i]
            val color = if (bar.close >= (bar.open ?: bar.close)) up else down
            drawLine(color, Offset(drawing.xs[i], drawing.highY[i]), Offset(drawing.xs[i], drawing.lowY[i]), strokeWidth = 1.dp.toPx())
            val top = minOf(drawing.openY[i], drawing.closeY[i])
            val bottom = maxOf(drawing.openY[i], drawing.closeY[i])
            drawRect(color, Offset(drawing.xs[i] - half, top), Size(drawing.candleWidth, (bottom - top).coerceAtLeast(1f)))
        }
    }

    drawing.averages.forEach { average ->
        drawPath(average.path, average.color, style = averageStroke)
    }

    if (drawing.volumeY.isNotEmpty()) {
        val half = (drawing.candleWidth / 2f).coerceAtLeast(0.5f)
        for (i in 0 until drawing.count) {
            if (drawing.bars[i].volume == null) continue
            val top = drawing.volumeY[i]
            drawRect(grid.copy(alpha = 0.45f), Offset(drawing.xs[i] - half, top), Size(half * 2f, (drawing.volumeBottom - top).coerceAtLeast(0f)))
        }
        drawText(volumeLabel, topLeft = Offset(drawing.plotLeft + 2.dp.toPx(), drawing.volumeTop + 2.dp.toPx()))
    }

    // A segment carries one label inside its own shaded band: pre-market at its top-left,
    // after-hours right-aligned at its segment's right edge, clamped to the plot. An after-hours
    // label that would cover the pre-market one moves to the bottom of the plot instead.
    val placed = ArrayList<ChartLabels.Box>(drawing.segments.size)
    val labelPad = 2.dp.toPx()
    val labelCorner = CornerRadius(3.dp.toPx())
    // Keep the whole label left of the options button when one is shown.
    val labelEdge = labelRight.coerceAtLeast(drawing.plotLeft + 1f)
    drawing.segments.forEachIndexed { i, run ->
        val label = segmentLabels.getOrNull(i) ?: return@forEachIndexed
        val box = ChartLabels.segmentLabel(
            segmentLeft = run.startX - drawing.candleWidth,
            segmentRight = run.endX + drawing.candleWidth,
            preMarket = run.preMarket,
            labelWidth = label.size.width.toFloat(),
            labelHeight = label.size.height.toFloat(),
            top = drawing.plotTop + segmentLabelInset.toPx(),
            plotLeft = drawing.plotLeft,
            plotRight = labelEdge,
            plotBottom = drawing.plotBottom,
            placed = placed,
            inset = 3.dp.toPx(),
            bottomInset = segmentLabelInset.toPx(),
        )
        placed += box
        // A rounded surface behind the text keeps it readable over the price line.
        val backgroundLeft = (box.left - labelPad).coerceAtLeast(drawing.plotLeft)
        val backgroundRight = (box.right + labelPad).coerceAtMost(labelEdge)
        drawRoundRect(
            color = labelBackground,
            topLeft = Offset(backgroundLeft, box.top),
            size = Size((backgroundRight - backgroundLeft).coerceAtLeast(1f), box.height),
            cornerRadius = labelCorner,
        )
        drawText(label, topLeft = Offset(box.left, box.top))
    }

    selected?.let { index ->
        if (index in 0 until drawing.count) {
            val x = drawing.xs[index]
            drawLine(cursor, Offset(x, drawing.plotTop), Offset(x, drawing.plotBottom), strokeWidth = 1.dp.toPx())
            val center = Offset(x, drawing.closeY[index])
            drawCircle(background, radius = 7.dp.toPx(), center = center)
            drawCircle(cursor, radius = 4.dp.toPx(), center = center)
        }
    }
}

/** The moment a bar covers: a time for intraday ranges, a date for the longer ones. */
private fun chartTimeLabel(context: Context, time: Long, range: ChartRange): String = when (range) {
    ChartRange.D1 -> DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME)
    ChartRange.W1 -> DateUtils.formatDateTime(
        context, time,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME,
    )
    ChartRange.M1, ChartRange.M3, ChartRange.M6, ChartRange.YTD, ChartRange.Y1 -> DateUtils.formatDateTime(
        context, time,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
    )
    ChartRange.Y5, ChartRange.MAX -> DateUtils.formatDateTime(
        context, time,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR,
    )
}
