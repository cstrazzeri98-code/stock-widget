package io.github.sebytzr16.stockwidget.ui.components.chart

import android.content.Context
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.chart.ChartBar
import io.github.sebytzr16.stockwidget.core.chart.AlertTagCache
import io.github.sebytzr16.stockwidget.core.chart.ChartAlertLevel
import io.github.sebytzr16.stockwidget.core.chart.ChartAlerts
import io.github.sebytzr16.stockwidget.core.chart.AlertTagLayout
import io.github.sebytzr16.stockwidget.core.chart.ChartGrid
import io.github.sebytzr16.stockwidget.core.chart.ChartIndicators
import io.github.sebytzr16.stockwidget.core.chart.BollingerBands
import io.github.sebytzr16.stockwidget.core.chart.ChartLabels
import io.github.sebytzr16.stockwidget.core.chart.ChartMath
import io.github.sebytzr16.stockwidget.core.chart.ChartPriceRange
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle
import io.github.sebytzr16.stockwidget.core.chart.ChartViewport
import io.github.sebytzr16.stockwidget.core.chart.CompareLine
import io.github.sebytzr16.stockwidget.core.chart.DayWindow
import io.github.sebytzr16.stockwidget.core.chart.chartPrices
import io.github.sebytzr16.stockwidget.core.chart.chartAlertAbove
import io.github.sebytzr16.stockwidget.core.chart.chartAlertKind
import io.github.sebytzr16.stockwidget.core.chart.chartAlertPrice
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlin.math.abs
import kotlin.math.roundToInt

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

/** The room the chart-options button keeps free at the plot's top-right: its 48dp touch target and padding. */
private val optionsInset = 52.dp
private val priceAxisWidth = 76.dp

data class ChartNavigation(
    val viewport: ChartViewport,
    val scrubMode: Boolean,
    val onViewport: ((ChartViewport) -> ChartViewport) -> Unit,
    val onEarlier: () -> Unit,
)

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
    onScrub: (PricePoint?) -> Unit,
    modifier: Modifier = Modifier,
    controls: Boolean = true,
    onCompare: (() -> Unit)? = null,
    onClearCompare: (() -> Unit)? = null,
    onFullscreen: (() -> Unit)? = null,
    style: ChartStyle = ChartStyle(),
    onStyle: (ChartStyle) -> Unit,
    navigation: ChartNavigation? = null,
    showSession: Boolean = range == ChartRange.D1,
    alerts: List<PriceAlert> = emptyList(),
    alertActions: ChartAlertActions? = null,
) {
    // A comparison needs the stock itself plus at least one other symbol.
    val comparing = compare.size >= 2
    val adjust = style.adjustedPrices && !comparing
    val prices = remember(series, adjust) { series.chartPrices(adjust) }
    // Pre- and post-market bars are dropped unless the user asked for them, so the default
    // one-day chart is a plain line of the regular session.
    val bars = remember(prices, settings.extended) {
        if (settings.extended) prices.bars else ChartMath.regularOnly(prices.bars)
    }
    val logPrices = remember(bars, style.logarithmic, comparing) {
        style.logarithmic && !comparing && bars.any { it.close.isFinite() } && bars.all { bar ->
            !bar.close.isFinite() ||
                minOf(bar.close, bar.low ?: bar.close, bar.open ?: bar.close, bar.high ?: bar.close) > 0.0
        }
    }
    val bollingerEnabled = style.bollinger && !comparing
    val rsiEnabled = style.rsi && !comparing
    val macdEnabled = style.macd && !comparing
    val closes = remember(bars, bollingerEnabled || rsiEnabled || macdEnabled) {
        if (bollingerEnabled || rsiEnabled || macdEnabled) bars.map { it.close } else emptyList()
    }
    val bollinger = remember(closes, bollingerEnabled) { if (bollingerEnabled) ChartIndicators.bollinger(closes) else null }
    val rsi = remember(closes, rsiEnabled) { if (rsiEnabled) ChartIndicators.rsi(closes) else null }
    val macd = remember(closes, macdEnabled) { if (macdEnabled) ChartIndicators.macd(closes) else null }
    val reference = prices.reference
    val chartAlerts = remember(symbol, alerts) { ChartAlerts(symbol, alerts) }
    // The full-screen chart keeps a price-axis gutter for its alert tags; the inline chart draws
    // them inside the plot, so only the full-screen options button needs room beside it.
    val axisGutter = navigation != null
    val alertAxis = axisGutter && !comparing && (!chartAlerts.isEmpty || alertActions != null)
    var selected by remember { mutableStateOf<Int?>(null) }
    val scrubbed by rememberUpdatedState(onScrub)
    val description = stringResource(R.string.chart_description, displaySymbol(symbol), range.label)
    val context = LocalContext.current
    val lastPrice = prices.livePrice(quote?.takeIf { it.hasPrice }?.price) ?: bars.lastOrNull()?.close?.takeIf { it.isFinite() }
    val up = (lastPrice ?: 0.0) >= (reference ?: bars.firstOrNull { it.close.isFinite() }?.close ?: 0.0)
    // The option is offered for a one-day chart and when the series carries such bars at all.
    val extendedAvailable = range == ChartRange.D1 || series.bars.any { it.extended }

    // The inline chart shows the scrub readout in its own strip above the plot, so the open,
    // high, low and close never sit on top of the line and grid.
    val readoutAbove = navigation == null
    var readoutBar by remember { mutableStateOf<ChartBar?>(null) }
    var readoutBands by remember { mutableStateOf<BollingerBands?>(null) }
    Column(modifier) {
        if (readoutAbove) {
            Box(Modifier.fillMaxWidth().height(30.dp)) {
                readoutBar?.let { b ->
                    ChartReadout(
                        bar = b,
                        range = range,
                        currency = quote?.currency.orEmpty(),
                        priceHint = quote?.priceHint ?: -1,
                        bands = readoutBands,
                        showBands = bollingerEnabled,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = description }) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val viewport = navigation?.viewport
            val showLastPrice = style.lastPriceLine || style.lastPriceLabel
            val first = viewport?.firstIndex(bars.size) ?: 0
            val end = viewport?.endIndex(bars.size) ?: bars.size
            val visible = remember(bars, first, end) { bars.subList(first, end) }
            // Bars much denser than the screen are merged, so one frame stays cheap to draw.
            val buckets = remember(visible, widthPx) {
                ChartMath.downsampleBarBuckets(visible, (widthPx / 3f).toInt().coerceAtLeast(2))
            }
            val shown = remember(buckets) { buckets.map { it.bar } }
            LaunchedEffect(buckets, adjust, comparing, navigation?.scrubMode) {
                if (selected != null) {
                    selected = null
                    scrubbed(null)
                }
            }
            val closingIndices = remember(buckets, first) {
                buckets.map { first + it.source.last }
            }
            val technicals = remember(bollinger, rsi, macd, closingIndices) {
                ChartTechnicalSeries(
                    bollinger?.let { values -> closingIndices.map(values::get) },
                    rsi?.let { values -> closingIndices.map(values::get) },
                    macd?.let { values -> closingIndices.map(values::get) },
                )
            }
            val fullAverages = remember(bars, settings.averages, comparing) {
                if (comparing || settings.averages.isEmpty()) emptyMap()
                else {
                    val closes = bars.map { it.close }
                    settings.averages.associateWith { ChartMath.movingAverage(closes, it) }
                }
            }
            val averages = remember(fullAverages, closingIndices) {
                fullAverages.mapValues { (_, values) ->
                    closingIndices.map(values::get)
                }
            }
            // A comparison is measured on the points, so its values follow the merged bars by time.
            val overlays = remember(series.points, compare, shown) {
                if (comparing) ChartMath.alignCompare(series.points, compare, shown) else compare
            }
            val day = remember(shown, showSession, quote?.pre, quote?.regular, quote?.post, viewport != null) {
                // The inline chart ends its window on the last bar so an open session fills the
                // width; the full-screen chart keeps the scheduled session for its axis.
                if (showSession) ChartMath.dayWindow(shown, quote?.regular, quote?.pre, quote?.post, endAtLastBar = navigation == null) else null
            }
            // Bar centers relative to the first visible index, so panning inside one bar only slides
            // the canvas instead of rebuilding the geometry. A one-day chart keeps its session
            // placement, so the viewport only places bars when there is no day window.
            val positions = remember(buckets, viewport?.span, day) {
                val span = viewport?.span
                if (viewport == null || day != null || span == null) null else FloatArray(shown.size) { index ->
                    ((buckets[index].source.first + 0.5) / span).toFloat()
                }
            }
            // The fraction of the plot the canvas is slid by because the viewport moved inside a bar.
            val panFraction = if (positions != null && viewport != null) {
                ((viewport.start - first) / viewport.span).toFloat()
            } else {
                0f
            }
            // The one after-hours label that is drawn: the latest post-market price and its time
            // when the provider reports them, else the canvas names the segment and its start.
            val regularStart = day?.regularStart ?: quote?.regular?.start
            val extPrice = series.extPrice
            val afterHoursLabel = if (
                showSession && !comparing && shown.any { it.extended } && extPrice != null &&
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
            val fitBars = if (viewport != null) visible else shown
            val fitLast = lastPrice.takeIf { showLastPrice && (viewport == null || end == bars.size) }
            val fitReference = reference.takeIf { showSession && viewport == null }
            val fitted = remember(fitBars, comparing, logPrices, technicals.bollinger, fitLast, fitReference) {
                if (comparing) null else {
                    var fit = ChartPriceRange.fit(fitBars, logarithmic = logPrices)
                    technicals.bollinger?.let { bands ->
                        val low = bands.minOfOrNull { it?.lower?.takeUnless { value -> logPrices && value <= 0.0 } ?: fit.low }
                        val high = bands.maxOfOrNull { it?.upper ?: fit.high }
                        if (low != null && high != null) fit = fit.include(low).include(high)
                    }
                    if (fitLast != null) fit = fit.include(fitLast)
                    if (fitReference != null && fitReference > 0.0) {
                        fit = fit.copy(low = minOf(fit.low, fitReference), high = maxOf(fit.high, fitReference))
                    }
                    fit
                }
            }
            val manualRange = viewport?.price?.takeIf { it.logarithmic == fitted?.logarithmic }
            ChartCanvas(
                bars = shown,
                day = day,
                settings = settings,
                compare = overlays,
                up = up,
                reference = reference,
                showReference = showSession,
                style = style,
                navigation = navigation,
                barCount = bars.size,
                positions = positions,
                panFraction = panFraction,
                priceRange = manualRange ?: fitted,
                averageValues = averages,
                technicals = technicals,
                lastPrice = lastPrice.takeIf { showLastPrice },
                currentPrice = quote?.takeIf { it.hasPrice }?.price,
                alerts = chartAlerts,
                alertActions = alertActions,
                range = range,
                currency = quote?.currency ?: series.currency,
                priceHint = quote?.priceHint ?: -1,
                selected = selected,
                onSelect = { index ->
                    selected = index
                    scrubbed(index?.let { shown.getOrNull(it)?.closingPoint })
                },
                afterHoursLabel = afterHoursLabel,
                labelInsetEnd = if (controls) optionsInset else 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
            val bar = selected?.let { shown.getOrNull(it) }
            // The options button sits at the top-right of the plot; the readout stops short of it.
            val readoutEnd = (if (controls) optionsInset else 0.dp) + (if (alertAxis) priceAxisWidth else 0.dp)
            val bands = selected?.let { technicals.bollinger?.getOrNull(it) }
            SideEffect {
                readoutBar = bar
                readoutBands = bands
            }
            when {
                bar != null && !readoutAbove -> ChartReadout(
                    bar = bar,
                    range = range,
                    currency = quote?.currency.orEmpty(),
                    priceHint = quote?.priceHint ?: -1,
                    bands = selected?.let { technicals.bollinger?.getOrNull(it) },
                    showBands = bollingerEnabled,
                    modifier = Modifier.align(Alignment.TopStart).padding(end = readoutEnd),
                )
                comparing -> CompareLegend(compare, Modifier.align(Alignment.TopStart).padding(end = readoutEnd))
            }
            if (controls) {
                ChartOptions(
                    settings = settings,
                    onSettings = onSettings,
                    style = style,
                    onStyle = onStyle,
                    comparing = comparing,
                    onCompare = onCompare,
                    onClearCompare = onClearCompare,
                    onFullscreen = onFullscreen,
                    extendedAvailable = extendedAvailable,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = if (alertAxis) priceAxisWidth else 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ChartOptions(
    settings: ChartSettings,
    onSettings: (ChartSettings) -> Unit,
    style: ChartStyle,
    onStyle: (ChartStyle) -> Unit,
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
                ChartOption(stringResource(R.string.chart_bollinger), style.bollinger) {
                    pick { onStyle(style.copy(bollinger = !style.bollinger)) }
                }
                ChartOption(stringResource(R.string.chart_rsi), style.rsi) {
                    pick { onStyle(style.copy(rsi = !style.rsi)) }
                }
                ChartOption(stringResource(R.string.chart_macd), style.macd) {
                    pick { onStyle(style.copy(macd = !style.macd)) }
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
private fun ChartReadout(
    bar: ChartBar,
    range: ChartRange,
    currency: String,
    priceHint: Int,
    bands: BollingerBands?,
    showBands: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val text3 = LocalPalette.current.text3
    FlowRow(
        modifier.padding(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Text(chartTimeLabel(context, bar.closeTime, range), style = MaterialTheme.typography.labelSmall, color = text3)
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
        if (showBands) {
            Text(
                stringResource(
                    R.string.chart_bollinger_readout,
                    Fmt.price(bands?.lower, currency, priceHint),
                    Fmt.price(bands?.middle, currency, priceHint),
                    Fmt.price(bands?.upper, currency, priceHint),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = bollingerColor,
            )
        }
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
    style: ChartStyle,
    navigation: ChartNavigation?,
    barCount: Int,
    positions: FloatArray?,
    /** How much of the plot the geometry slides by, so a pan inside a bar allocates nothing. */
    panFraction: Float,
    priceRange: ChartPriceRange?,
    averageValues: Map<Int, List<Double?>>,
    technicals: ChartTechnicalSeries,
    lastPrice: Double?,
    currentPrice: Double?,
    alerts: ChartAlerts,
    alertActions: ChartAlertActions?,
    range: ChartRange,
    currency: String,
    priceHint: Int,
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
    val cursorColor = style.crosshair?.let { Color(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    val background = style.background?.let { Color(it) } ?: MaterialTheme.colorScheme.background
    // A segment label is drawn over the price line, so it needs its own surface behind it.
    val labelBackground = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
    val upColor = palette.upLine
    val downColor = palette.downLine
    val segmentColor = palette.text3.copy(alpha = 0.12f)
    val gridColor = if (style.background == null) palette.text3
    else if (background.luminance() > 0.35f) Color.DarkGray else Color.LightGray
    val picked by rememberUpdatedState(onSelect)
    val context = LocalContext.current
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = gridColor, fontSize = 10.sp)
    val preMarket = stringResource(R.string.pre_market)
    val afterHours = stringResource(R.string.after_hours)
    val volumeText = stringResource(R.string.chart_volume_label)
    val lineColor = if (up) upColor else downColor
    val tagText = if (lineColor.luminance() > 0.35f) Color.Black else Color.White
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
        val axes = navigation != null
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val padX = with(density) { 16.dp.toPx() }
        val padY = with(density) { plotPaddingTop.toPx() }
        val padRight = with(density) {
            // Only the full-screen chart reserves a right price-axis gutter for its alert tags;
            // the inline chart draws them inside the plot, so its series reaches the right edge.
            if (axes) priceAxisWidth.toPx() else padX
        }
        val padBottom = with(density) { if (axes) 24.dp.toPx() else padY }
        val panelMaxHeight = with(density) { 88.dp.toPx() }
        val panelLabelHeight = with(density) { 16.dp.toPx() }
        val volumeLabel = remember(measurer, labelStyle, volumeText) {
            measurer.measure(AnnotatedString(volumeText), labelStyle)
        }
        val rsiGuideLabels = remember(measurer, labelStyle, labelBackground) {
            rsiGuideLevels.map { level ->
                measurer.measure(AnnotatedString(Fmt.number(level, 0)), labelStyle.copy(background = labelBackground))
            }
        }
        val drawing = remember(
            bars, day, settings, compare, reference, showReference, widthPx, heightPx, padX, padY,
            padRight, padBottom, positions, priceRange, averageValues, technicals, panelMaxHeight, panelLabelHeight,
        ) {
            buildChartDrawing(
                bars, day, settings, compare, reference, showReference, widthPx, heightPx, padX, padY,
                padRight, padBottom, positions, priceRange, averageValues, technicals, panelMaxHeight, panelLabelHeight,
            )
        }
        // The geometry is built with the window's first bar at the plot's left; panning inside a
        // bar only slides it, so no arrays or paths are allocated while a finger moves.
        val panPx = -panFraction * (drawing.plotRight - drawing.plotLeft)
        val candlePaint = remember(style.body, style.border, style.wick, style.hollowUp, drawing.candleWidth, density) {
            CandlePaint(style, Stroke(minOf(with(density) { 1.dp.toPx() }, drawing.candleWidth * 0.25f)))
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
        val placedSegments = remember(drawing, segmentLabels, labelRight, density) {
            placeSegmentLabels(drawing, segmentLabels, labelRight, with(density) { 1.dp.toPx() })
        }
        var preview by remember { mutableStateOf<ChartAlertLevel?>(null) }
        var pendingPrice by remember { mutableStateOf<Double?>(null) }
        // A pending alert is offered only while its level is still to be crossed, so the prompt
        // and its dashed preview come from the same validated value and hide together.
        val pending = pendingPrice?.takeIf { chartAlertKind(it, currentPrice) != null }
        val visibleAlerts = remember(drawing.priceRange, drawing.comparing, drawing.count > 0, alerts) {
            if (drawing.comparing || drawing.count == 0) emptyList() else alerts.visible(drawing.priceRange)
        }
        // Tag texts are measured once per alert, price and width; the cache outlives a frame so a
        // drag only measures the tag that moved.
        val tagCache = remember { AlertTagCache<TextLayoutResult>() }
        // A pan or zoom keeps the same visible levels, so the drawing itself is a key: without it
        // the marks would keep their old y while the price scale under them moved.
        val marks = remember(
            drawing, visibleAlerts, preview, widthPx, style.body, cursorColor, density, measurer,
            labelStyle, priceHint, tagCache, axes,
        ) {
            with(density) {
                buildAlertMarks(
                    drawing, visibleAlerts, preview, widthPx, measurer, labelStyle, priceHint, tagCache,
                    Color(style.body.up), Color(style.body.down), cursorColor, 1.dp.toPx(), 3.dp.toPx(),
                    inside = !axes,
                )
            }
        }
        // The options button owns the plot's top-right corner; an inline last-price tag that
        // reaches into it is nudged left by the button's inset, as segment labels already are.
        val controlsInset = with(density) { labelInsetEnd.toPx() }
        val axisLabels = remember(
            drawing, axes, lastPrice, style.lastPriceLabel, measurer, labelStyle, range, currency, priceHint, marks, controlsInset,
        ) {
            buildAxisLabels(
                drawing, axes, lastPrice.takeIf { style.lastPriceLabel }, range, currency, priceHint, context, measurer, labelStyle,
                controlsInset,
            ).filter { label ->
                // A tag is only suppressed by another tag it actually overlaps in both axes: an
                // inline alert sits over the plot's left while the last-price tag sits at its
                // right edge, but in the full-screen gutter both share the same x.
                label.center != null || marks.none { mark ->
                    val rect = mark.tag?.rect
                    rect != null &&
                        label.x < rect.right && label.x + label.text.size.width > rect.left &&
                        label.y < rect.bottom && label.y + label.text.size.height > rect.top
                }
            }
        }
        val lastPriceY = if (style.lastPriceLine && !drawing.comparing) lastPrice?.let(drawing::y) else null
        val currentDrawing by rememberUpdatedState(drawing)
        val gestureBounds = remember(drawing) {
            ChartGestureBounds(
                drawing.plotLeft, drawing.plotRight, drawing.plotTop, drawing.plotBottom,
                drawing.priceBottom, drawing.priceRange, !drawing.comparing,
            )
        }
        val currentBounds by rememberUpdatedState(gestureBounds)
        val currentNavigation by rememberUpdatedState(navigation)
        val currentBarCount by rememberUpdatedState(barCount)
        val currentPan by rememberUpdatedState(panPx)
        val scrubMode = navigation == null || navigation.scrubMode
        Canvas(
            Modifier.fillMaxSize().pointerInput(if (axes) null else drawing, scrubMode) {
                if (!scrubMode) {
                    detectChartNavigation(
                        navigation = { currentNavigation },
                        barCount = { currentBarCount },
                        bounds = { currentBounds },
                    )
                    return@pointerInput
                }
                fun indexAt(x: Float): Int {
                    val frame = currentDrawing
                    if (frame.count == 0) return -1
                    val shifted = x - currentPan
                    val found = frame.xs.binarySearch(shifted)
                    if (found >= 0) return found
                    val next = (-found - 1).coerceIn(0, frame.count - 1)
                    val previous = (next - 1).coerceAtLeast(0)
                    return if (abs(frame.xs[previous] - shifted) < abs(frame.xs[next] - shifted)) previous else next
                }
                if (currentDrawing.count == 0) return@pointerInput
                var lastIndex = -1
                fun pick(index: Int) {
                    if (lastIndex == index) return
                    lastIndex = index
                    picked(index.takeIf { it >= 0 })
                    if (index >= 0) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                detectHorizontalDragGestures(
                    onDragStart = { pick(indexAt(it.x)) },
                    onDragEnd = { pick(-1) },
                    onDragCancel = { pick(-1) },
                ) { change, _ ->
                    change.consume()
                    pick(indexAt(change.position.x))
                }
            }
        ) {
            drawChart(
                drawing = drawing,
                panPx = panPx,
                volumeLabel = volumeLabel,
                rsiGuideLabels = rsiGuideLabels,
                segmentLabels = placedSegments,
                lineColor = lineColor,
                areaBrush = areaBrush,
                dash = dash,
                lineStroke = lineStroke,
                compareStroke = compareStroke,
                averageStroke = averageStroke,
                candles = candlePaint,
                segment = segmentColor,
                grid = gridColor,
                gridMode = style.grid,
                cursor = cursorColor,
                background = background,
                labelBackground = labelBackground,
                selected = selected,
                lastPriceY = lastPriceY,
                axisLabels = axisLabels,
                tagText = tagText,
            )
            // The inline chart hangs its tags at the plot's left, so their leaders never run
            // across the whole width.
            drawChartAlerts(marks, drawing.plotLeft, drawing.plotRight, dash, inside = !axes)
            // A pending alert shows its level while the prompt waits for confirmation. It stays
            // in the price band, so a vertical pan cannot draw it over the volume bar.
            val pendingY = pending?.let { drawing.y(it) }?.takeIf { it in drawing.plotTop..drawing.priceBottom }
            if (pendingY != null) {
                drawLine(
                    cursorColor.copy(alpha = 0.7f),
                    Offset(drawing.plotLeft, pendingY),
                    Offset(drawing.plotRight, pendingY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash,
                )
            }
        }
        fun oscillatorLabelPosition(panel: ChartOscillatorPanel): Modifier = with(density) {
            Modifier.align(AbsoluteAlignment.TopLeft)
                .absoluteOffset { IntOffset(drawing.plotLeft.roundToInt(), panel.top.roundToInt()) }
                .widthIn(max = (drawing.plotRight - drawing.plotLeft).toDp())
        }
        drawing.rsiPanel?.let {
            OscillatorLabel(technicals, selected, macd = false, background, oscillatorLabelPosition(it))
        }
        drawing.macdPanel?.let {
            OscillatorLabel(technicals, selected, macd = true, background, oscillatorLabelPosition(it))
        }
        if (alertActions != null && !drawing.comparing && drawing.count > 0) {
            val currentMarks by rememberUpdatedState(marks)
            val actions by rememberUpdatedState(alertActions)
            val livePrice by rememberUpdatedState(currentPrice)
            val hint by rememberUpdatedState(priceHint)
            val scaleTop = drawing.plotTop.roundToInt()
            val currentScaleTop by rememberUpdatedState(scaleTop.toFloat())
            // One semantics node for the whole scale: TalkBack reads every visible alert and
            // offers edit, delete and add-at-price without needing to hit a drawn tag.
            Box(
                Modifier.align(AbsoluteAlignment.TopLeft)
                    .absoluteOffset { IntOffset(drawing.plotRight.roundToInt(), scaleTop) }
                    .size(
                        with(density) { (widthPx - drawing.plotRight).coerceAtLeast(0f).toDp() },
                        with(density) { (drawing.priceBottom - scaleTop).coerceAtLeast(0f).toDp() },
                    )
                    .alertScaleSemantics(marks, currentPrice, alertActions, currency, priceHint)
                    .pointerInput(Unit) {
                        fun priceAt(y: Float): Double {
                            val frame = currentBounds
                            val clamped = y.coerceIn(frame.top, frame.priceBottom)
                            val price = frame.prices.priceAtY(clamped, frame.top, frame.priceBottom)
                            return chartAlertPrice(price, hint).takeIf { it in frame.prices } ?: price
                        }
                        fun movedPrice(level: ChartAlertLevel, y: Float): Double? {
                            val price = priceAt(y)
                            val frame = currentBounds
                            if (price !in frame.prices || price <= 0.0) return null
                            val current = livePrice
                            return price.takeIf { current == null || chartAlertKind(it, current) == level.alert.kind }
                        }
                        detectAlertScaleGestures(
                            chartTop = { currentScaleTop },
                            bounds = { currentBounds },
                            marks = { currentMarks },
                            navigation = { currentNavigation },
                            onHold = { y ->
                                val price = priceAt(y)
                                pendingPrice = price.takeIf { chartAlertKind(it, livePrice) != null }
                            },
                            onTap = { pendingPrice = null; actions.onEdit(it) },
                            onDrag = { level, y ->
                                preview = movedPrice(level, y)?.let { ChartAlertLevel(level.alert, it) }
                            },
                            onRelease = { level, y ->
                                movedPrice(level, y)?.takeIf { it != level.price }?.let { actions.onMove(level.alert, it) }
                            },
                            onCancel = { preview = null },
                        )
                    },
            )
            val price = pending
            val kind = price?.let { chartAlertKind(it, currentPrice) }
            if (price != null && kind != null) {
                val tag = Fmt.price(price, currency, priceHint)
                // The prompt sits above the time axis instead of over the options button at the
                // plot's top right, so the two never overlap.
                Row(
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = 30.dp)
                        .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AssistChip(
                        onClick = { pendingPrice = null; alertActions.onCreate(price, kind) },
                        label = {
                            Text(stringResource(
                                if (kind == AlertKind.ABOVE) R.string.chart_create_alert_above else R.string.chart_create_alert_below,
                                tag,
                            ))
                        },
                    )
                    TextButton(onClick = { pendingPrice = null }) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}

/** A shaded run of pre- or post-market bars, from the time its first bar covers. */
private class ChartSegment(val startX: Float, val endX: Float, val startTime: Long, val preMarket: Boolean)

/**
 * The price scale as one accessibility node: it reads the visible alerts, each with the alert's
 * kind and price, and offers a custom action to edit or delete each of them plus a way to add an
 * alert at the current price. TalkBack can therefore work the overlay without touching a tag.
 */
@Composable
private fun Modifier.alertScaleSemantics(
    marks: List<ChartAlertMark>,
    currentPrice: Double?,
    actions: ChartAlertActions,
    currency: String,
    priceHint: Int,
): Modifier {
    // A ladder draws one line per rung; each distinct level answers for itself, once.
    val levels = marks.map { it.level }.distinctBy { it.alert.id to it.price }
    val labels = levels.map { level ->
        stringResource(
            R.string.chart_alert_level,
            stringResource(chartAlertKindResource(level.alert.kind)),
            Fmt.priceWithStep(level.price, level.alert.ladderStep, currency, priceHint),
        )
    }
    val description = if (labels.isEmpty()) {
        stringResource(R.string.chart_alert_scale_empty)
    } else {
        stringResource(R.string.chart_alert_scale, labels.joinToString(", "))
    }
    val addLabel = stringResource(R.string.chart_alert_add_action)
    // Resource lookups cannot run inside the semantics lambda, so each action's label is resolved here.
    val editLabels = labels.map { stringResource(R.string.chart_alert_edit_action, it) }
    val deleteLabels = labels.map { stringResource(R.string.chart_alert_delete_action, it) }
    val createPrice = currentPrice?.takeIf { it.isFinite() && it > 0.0 }
    return semantics {
        contentDescription = description
        customActions = buildList {
            labels.forEachIndexed { index, _ ->
                val alert = levels[index].alert
                add(CustomAccessibilityAction(editLabels[index]) {
                    actions.onEdit(alert)
                    true
                })
                add(CustomAccessibilityAction(deleteLabels[index]) {
                    actions.onDelete(alert)
                    true
                })
            }
            // An alert sits just above the live price, so it is a crossing still ahead of the quote.
            if (createPrice != null) {
                add(CustomAccessibilityAction(addLabel) {
                    actions.onCreate(chartAlertAbove(createPrice, priceHint), AlertKind.ABOVE)
                    true
                })
            }
        }
    }
}

private class AveragePath(val period: Int, val path: Path, val color: Color)

private class ComparePath(val symbol: String, val path: Path, val color: Color)

private class CandlePaint(style: ChartStyle, val stroke: Stroke) {
    val bodyUp = Color(style.body.up)
    val bodyDown = Color(style.body.down)
    val borderUp = Color(style.border.up)
    val borderDown = Color(style.border.down)
    val wickUp = Color(style.wick.up)
    val wickDown = Color(style.wick.down)
    val hollowUp = style.hollowUp
}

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
    val priceBottom: Float,
    val priceRange: ChartPriceRange,
    val clipCandlesAtAxis: Boolean,
    val volumeTop: Float,
    val volumeBottom: Float,
    val volumeY: FloatArray,
    val line: Path?,
    val area: Path?,
    val averages: List<AveragePath>,
    val bollinger: List<Path>,
    val rsiPanel: ChartOscillatorPanel?,
    val macdPanel: ChartOscillatorPanel?,
    val compares: List<ComparePath>,
    val referenceY: Float?,
    val zeroY: Float?,
    val segments: List<ChartSegment>,
) {
    fun y(value: Double): Float =
        priceRange.yAtPrice(value, plotTop, priceBottom)
}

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
    padRight: Float,
    padBottom: Float,
    positions: FloatArray?,
    priceRange: ChartPriceRange?,
    averageValues: Map<Int, List<Double?>>,
    technicals: ChartTechnicalSeries,
    panelMaxHeight: Float,
    panelLabelHeight: Float,
): ChartDrawing {
    val count = bars.size
    // A comparison replaces the price chart with percent change, which has its own scale.
    val comparing = compare.size >= 2
    // Candles need an open, high and low per bar; a close-only series still draws as a line.
    val candles = !comparing && settings.mode == ChartMode.CANDLE && ChartMath.hasOhlc(bars)
    val plotLeft = padX
    val plotWidth = (width - padRight - plotLeft).coerceAtLeast(1f)
    val plotRight = plotLeft + plotWidth
    val plotTop = padY
    val plotBottom = (height - padBottom).coerceAtLeast(plotTop + 1f)
    val showVolume = settings.volume && !comparing
    val panelHeight = minOf(panelMaxHeight, (plotBottom - plotTop) * 0.22f)
    val volumeBottom = plotBottom - panelHeight * technicals.panelCount
    val bandHeight = (volumeBottom - plotTop) * 0.18f
    val gap = (volumeBottom - plotTop) * 0.03f
    val volumeTop = volumeBottom - bandHeight
    val priceBottom = if (showVolume) volumeTop - gap else volumeBottom

    val scale = priceRange ?: if (comparing) {
        var low = 0.0
        var high = 0.0
        for (line in compare) for (value in line.values) {
            if (value == null) continue
            low = minOf(low, value)
            high = maxOf(high, value)
        }
        val margin = maxOf(high - low, 1.0) * 0.06
        ChartPriceRange(low - margin, high + margin)
    } else {
        ChartPriceRange.fit(bars)
    }
    fun y(value: Double): Float = scale.yAtPrice(value, plotTop, priceBottom)

    // A viewport supplies positions relative to the window's first bar, which the draw slides by
    // the pan; a one-day chart keeps the session placement of its day window.
    val xs = FloatArray(count) { i ->
        val f = positions?.get(i) ?: day?.positions?.getOrNull(i) ?: if (count > 1) i.toFloat() / (count - 1) else 0.5f
        plotLeft + plotWidth * f
    }
    val candleWidth = (plotWidth / count.coerceAtLeast(1) * 0.62f).coerceIn(1f, if (positions == null) 12f else 48f)

    val openY = FloatArray(count) { y(bars[it].open ?: bars[it].close) }
    val closeY = FloatArray(count) { y(bars[it].close) }
    val highY = FloatArray(count) { y(bars[it].high ?: bars[it].close) }
    val lowY = FloatArray(count) { y(bars[it].low ?: bars[it].close) }

    val maxVolume = bars.maxOfOrNull { it.volume ?: 0L } ?: 0L
    val volumeY = if (showVolume && maxVolume > 0L) {
        FloatArray(count) { i ->
            val volume = bars[i].volume
            if (volume == null) volumeBottom else (volumeBottom - bandHeight * (volume.toDouble() / maxVolume)).toFloat()
        }
    } else {
        FloatArray(0)
    }

    val line = if (!comparing && !candles && count >= 2) Path() else null
    val area = line?.let { Path() }
    if (line != null && area != null) {
        var start = -1
        for (i in 0..count) {
            if (i < count && closeY[i].isFinite()) {
                if (start < 0) {
                    start = i
                    line.moveTo(xs[i], closeY[i])
                    area.moveTo(xs[i], closeY[i])
                } else {
                    line.lineTo(xs[i], closeY[i])
                    area.lineTo(xs[i], closeY[i])
                }
            } else if (start >= 0) {
                area.lineTo(xs[i - 1], priceBottom)
                area.lineTo(xs[start], priceBottom)
                area.close()
                start = -1
            }
        }
    }

    val averages = if (comparing) emptyList() else settings.averages.sorted().mapNotNull { period ->
        val values = averageValues[period] ?: ChartMath.movingAverage(bars.map { it.close }, period)
        val path = pathThrough(xs, values) { y(it) } ?: return@mapNotNull null
        AveragePath(period, path, AVERAGE_COLORS[ChartMath.AVERAGES.indexOf(period).coerceAtLeast(0) % AVERAGE_COLORS.size])
    }
    val bollinger = technicals.bollinger?.let { values ->
        listOfNotNull(
            pathThrough(xs, values.map { it?.lower }, ::y),
            pathThrough(xs, values.map { it?.middle }, ::y),
            pathThrough(xs, values.map { it?.upper }, ::y),
        )
    }.orEmpty()
    val rsiPanel = technicals.rsi?.let {
        buildRsiPanel(it, xs, volumeBottom, volumeBottom + panelHeight, panelLabelHeight)
    }
    val macdPanel = technicals.macd?.let {
        buildMacdPanel(it, xs, plotBottom - panelHeight, plotBottom, panelLabelHeight)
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
        priceBottom = priceBottom,
        priceRange = scale,
        clipCandlesAtAxis = positions != null,
        volumeTop = volumeTop,
        volumeBottom = volumeBottom,
        volumeY = volumeY,
        line = line,
        area = area,
        averages = averages,
        bollinger = bollinger,
        rsiPanel = rsiPanel,
        macdPanel = macdPanel,
        compares = compares,
        referenceY = referenceY,
        zeroY = zeroY,
        segments = segments,
    )
}

/** A path through the known values of a series, broken where a value is missing. */
internal fun pathThrough(xs: FloatArray, values: List<Double?>, y: (Double) -> Float): Path? {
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
        if (!py.isFinite()) {
            penDown = false
            continue
        }
        if (penDown) path.lineTo(xs[i], py) else path.moveTo(xs[i], py)
        penDown = true
        drawn = true
    }
    return if (drawn) path else null
}

private class SegmentLabel(
    val text: TextLayoutResult,
    val box: ChartLabels.Box,
    val backgroundLeft: Float,
    val backgroundRight: Float,
)

private fun placeSegmentLabels(
    drawing: ChartDrawing,
    labels: List<TextLayoutResult>,
    labelRight: Float,
    dp: Float,
): List<SegmentLabel> {
    val placed = ArrayList<ChartLabels.Box>(labels.size)
    val edge = labelRight.coerceAtLeast(drawing.plotLeft + 1f)
    return drawing.segments.mapIndexed { i, run ->
        val label = labels[i]
        val box = ChartLabels.segmentLabel(
            segmentLeft = run.startX - drawing.candleWidth,
            segmentRight = run.endX + drawing.candleWidth,
            preMarket = run.preMarket,
            labelWidth = label.size.width.toFloat(),
            labelHeight = label.size.height.toFloat(),
            top = drawing.plotTop + 2 * dp,
            plotLeft = drawing.plotLeft,
            plotRight = edge,
            plotBottom = drawing.plotBottom,
            placed = placed,
            inset = 3 * dp,
            bottomInset = 2 * dp,
        )
        placed += box
        SegmentLabel(label, box, maxOf(box.left - 2 * dp, drawing.plotLeft), minOf(box.right + 2 * dp, edge))
    }
}

/**
 * A label on the axes. A time tick carries the bar [center] it belongs to, so the draw can slide
 * it with the bars' pan instead of re-measuring the text on every frame.
 */
private class AxisLabel(
    val text: TextLayoutResult,
    val x: Float,
    val y: Float,
    val tag: Boolean = false,
    val center: Float? = null,
)

private const val PRICE_DIVISIONS = 4
private const val TIME_DIVISIONS = 4

private fun buildAlertMarks(
    drawing: ChartDrawing,
    levels: List<ChartAlertLevel>,
    preview: ChartAlertLevel?,
    width: Float,
    measurer: TextMeasurer,
    style: TextStyle,
    priceHint: Int,
    cache: AlertTagCache<TextLayoutResult>,
    up: Color,
    down: Color,
    muted: Color,
    gap: Float,
    padding: Float,
    /** Whether tags sit over the plot; the full-screen chart puts them in its right gutter. */
    inside: Boolean = false,
): List<ChartAlertMark> {
    val left = if (inside) drawing.plotLeft + gap * 2 else drawing.plotRight + gap * 2
    val available = if (inside) drawing.plotRight - drawing.plotLeft - gap * 4 else width - left
    val maxTextWidth = (available - padding * 2).toInt()
    if (maxTextWidth < 1) return emptyList()
    // Every tag is one line of the same style, so one probe gives the height every tag needs.
    // Whether a tag fits is then decided before any of its text is measured.
    val probe = cache.get("h|$maxTextWidth") {
        measurer.measure(
            AnnotatedString("0"), style, maxLines = 1, overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = maxTextWidth),
        )
    }
    val height = probe.size.height + gap * 2
    val placed = mutableListOf<AlertTagLayout.Box>()
    val taggedLadders = mutableSetOf<Long>()
    return levels.map { level ->
        val shown = preview?.takeIf { it.alert.id == level.alert.id } ?: level
        val alert = shown.alert
        val ladder = alert.kind == AlertKind.LADDER
        val color = when (alert.kind) {
            AlertKind.ABOVE -> up
            AlertKind.BELOW -> down
            else -> muted
        }
        val arrow = when (alert.kind) {
            AlertKind.ABOVE -> "↑"
            AlertKind.BELOW -> "↓"
            else -> "↕"
        }
        val y = drawing.y(shown.price)
        val top = AlertTagLayout.tagTop(
            priceY = y, height = height, plotTop = drawing.plotTop, priceBottom = drawing.priceBottom,
            gap = gap, placed = placed, ladder = ladder, ladderTagged = alert.id in taggedLadders,
        )
        // Rungs that get no tag are never measured; their text would be thrown away.
        val text = top?.let {
            val price = Fmt.priceWithStep(shown.price, alert.ladderStep, "", priceHint)
            cache.get("${alert.id}|${shown.price}|$maxTextWidth") {
                measurer.measure(
                    AnnotatedString("$arrow $price"), style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = maxTextWidth),
                )
            }
        }
        val tag = if (text != null && top != null) {
            val box = Rect(left, top, left + text.size.width + padding * 2, top + height)
            placed += AlertTagLayout.Box(box.top, box.bottom)
            if (ladder) taggedLadders += alert.id
            ChartAlertTag(text, box, if (ladder) color.copy(alpha = 0.75f) else color)
        } else {
            null
        }
        ChartAlertMark(shown, y, color.copy(alpha = if (ladder) 0.35f else 0.9f), tag)
    }
}

private fun buildAxisLabels(
    drawing: ChartDrawing,
    axes: Boolean,
    lastPrice: Double?,
    range: ChartRange,
    currency: String,
    priceHint: Int,
    context: Context,
    measurer: TextMeasurer,
    style: TextStyle,
    /** Room kept clear at the plot's right edge for the options button, for an inline last-price tag. */
    endInset: Float = 0f,
): List<AxisLabel> = buildList {
    if (drawing.count == 0) return@buildList
    fun measure(text: String) = measurer.measure(AnnotatedString(text), style)
    val lastY = lastPrice?.takeUnless { drawing.comparing }?.let(drawing::y)
        ?.takeIf { it in drawing.plotTop..drawing.priceBottom }
    val priceX = drawing.plotRight + 5f
    if (axes) {
        for (i in 0..PRICE_DIVISIONS) {
            val price = drawing.priceRange.priceAtFraction(i.toDouble() / PRICE_DIVISIONS)
            val y = drawing.y(price)
            val label = measure(if (drawing.comparing) Fmt.percent(price) else Fmt.price(price, "", priceHint))
            if (lastY == null || abs(y - lastY) > label.size.height + 2f) {
                add(AxisLabel(label, priceX, y - label.size.height / 2f))
            }
        }
        // Choose a distinct, visible bar per tick. Drop labels that cannot fit between their neighbours.
        var lastIndex = -1
        var right = drawing.plotLeft - 6f
        for (i in 0..TIME_DIVISIONS) {
            val index = ((drawing.count - 1).toDouble() * i / TIME_DIVISIONS).roundToInt()
            if (index == lastIndex) continue
            val text = measure(chartTimeLabel(context, drawing.bars[index].time, range))
            val center = drawing.xs[index]
            val x = (center - text.size.width / 2f)
                .coerceIn(drawing.plotLeft, maxOf(drawing.plotLeft, drawing.plotRight - text.size.width))
            if (x >= right + 6f) {
                add(AxisLabel(text, x, drawing.plotBottom + 4f, center = center))
                right = x + text.size.width
                lastIndex = index
            }
        }
    }
    if (lastY != null && axes) {
        val label = measure(Fmt.price(lastPrice, currency, priceHint))
        // Plain trend-coloured text at the plot's top-right, left of the options button, so the
        // dashed last-price line stays fully visible.
        val x = (drawing.plotRight - label.size.width - 3f - endInset).coerceAtLeast(drawing.plotLeft)
        add(AxisLabel(label, x, drawing.plotTop + 2f, tag = true))
    }
}

private fun DrawScope.drawChart(
    drawing: ChartDrawing,
    // The geometry is built with the window's first bar at the plot's left; a pan inside a bar
    // only slides it, so a moving finger never rebuilds an array or a path.
    panPx: Float,
    volumeLabel: TextLayoutResult,
    rsiGuideLabels: List<TextLayoutResult>,
    segmentLabels: List<SegmentLabel>,
    lineColor: Color,
    areaBrush: Brush,
    dash: PathEffect,
    lineStroke: Stroke,
    compareStroke: Stroke,
    averageStroke: Stroke,
    candles: CandlePaint,
    segment: Color,
    grid: Color,
    gridMode: ChartGrid,
    cursor: Color,
    background: Color,
    labelBackground: Color,
    selected: Int?,
    lastPriceY: Float?,
    axisLabels: List<AxisLabel>,
    tagText: Color,
) {
    drawRect(background)
    val right = drawing.xs.lastOrNull() ?: drawing.plotLeft
    val hairline = 1.dp.toPx()
    if (gridMode != ChartGrid.NONE) {
        val color = grid.copy(alpha = 0.18f)
        for (i in 0..PRICE_DIVISIONS) {
            val y = drawing.plotTop + (drawing.priceBottom - drawing.plotTop) * i / PRICE_DIVISIONS
            drawLine(color, Offset(drawing.plotLeft, y), Offset(drawing.plotRight, y), hairline)
        }
        if (gridMode == ChartGrid.BOTH) for (i in 0..TIME_DIVISIONS) {
            val x = drawing.plotLeft + (drawing.plotRight - drawing.plotLeft) * i / TIME_DIVISIONS
            drawLine(color, Offset(x, drawing.plotTop), Offset(x, drawing.plotBottom), hairline)
        }
    }

    // Pre- and post-market bars: a shaded band with its label, across the price area.
    translate(left = panPx) {
        for (i in drawing.segments.indices) {
            val run = drawing.segments[i]
            val left = run.startX - drawing.candleWidth
            val end = run.endX + drawing.candleWidth
            drawRect(
                color = segment,
                topLeft = Offset(left, drawing.plotTop),
                size = Size((end - left).coerceAtLeast(1f), drawing.plotBottom - drawing.plotTop),
            )
            drawLine(grid.copy(alpha = 0.3f), Offset(end, drawing.plotTop), Offset(end, drawing.plotBottom), strokeWidth = 1.dp.toPx())
        }
    }

    drawing.referenceY?.let { y ->
        drawLine(grid.copy(alpha = 0.6f), Offset(drawing.plotLeft, y), Offset(right, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
    }
    drawing.zeroY?.let { y ->
        drawLine(grid.copy(alpha = 0.6f), Offset(drawing.plotLeft, y), Offset(right, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
    }

    val candleInset = if (drawing.clipCandlesAtAxis) 0f else minOf(drawing.candleWidth / 2, drawing.plotLeft)
    clipRect(drawing.plotLeft - candleInset, drawing.plotTop, drawing.plotRight + candleInset, drawing.priceBottom) {
        translate(left = panPx) {
            for (i in drawing.compares.indices) {
                val line = drawing.compares[i]
                drawPath(line.path, line.color, style = compareStroke)
            }

            if (drawing.line != null && drawing.area != null) {
                drawPath(drawing.area, areaBrush)
                drawPath(drawing.line, lineColor, style = lineStroke)
            }

            if (drawing.candles) {
                val half = drawing.candleWidth / 2f
                for (i in 0 until drawing.count) {
                    val bar = drawing.bars[i]
                    if (!bar.close.isFinite()) continue
                    val rising = bar.close >= (bar.open ?: bar.close)
                    val wick = if (rising) candles.wickUp else candles.wickDown
                    val x = drawing.xs[i]
                    val top = minOf(drawing.openY[i], drawing.closeY[i])
                    val bottom = maxOf(drawing.openY[i], drawing.closeY[i])
                    drawLine(wick, Offset(x, drawing.highY[i]), Offset(x, top), hairline)
                    drawLine(wick, Offset(x, bottom), Offset(x, drawing.lowY[i]), hairline)
                    val bodyStart = Offset(x - half, top)
                    val bodySize = Size(drawing.candleWidth, (bottom - top).coerceAtLeast(1f))
                    if (!rising || !candles.hollowUp) {
                        drawRect(if (rising) candles.bodyUp else candles.bodyDown, bodyStart, bodySize)
                    }
                    drawRect(if (rising) candles.borderUp else candles.borderDown, bodyStart, bodySize, style = candles.stroke)
                }
            }

            for (i in drawing.averages.indices) {
                val average = drawing.averages[i]
                drawPath(average.path, average.color, style = averageStroke)
            }
            for (path in drawing.bollinger) drawPath(path, bollingerColor, style = averageStroke)
        }
        // The last-price line spans the plot, so it stays put instead of following a pan.
        if (lastPriceY != null && lastPriceY >= drawing.plotTop && lastPriceY <= drawing.priceBottom) {
            drawLine(lineColor, Offset(drawing.plotLeft, lastPriceY), Offset(drawing.plotRight, lastPriceY), hairline, pathEffect = dash)
        }
    }

    if (drawing.volumeY.isNotEmpty()) {
        val half = (drawing.candleWidth / 2f).coerceAtLeast(0.5f)
        val volumeColor = grid.copy(alpha = 0.45f)
        translate(left = panPx) {
            for (i in 0 until drawing.count) {
                if (drawing.bars[i].volume == null) continue
                val left = maxOf(drawing.plotLeft - candleInset, drawing.xs[i] - half)
                val end = minOf(drawing.plotRight + candleInset, drawing.xs[i] + half)
                if (end <= left) continue
                val top = drawing.volumeY[i]
                drawRect(volumeColor, Offset(left, top), Size(end - left, (drawing.volumeBottom - top).coerceAtLeast(0f)))
            }
        }
        drawText(volumeLabel, topLeft = Offset(drawing.plotLeft + 2.dp.toPx(), drawing.volumeTop + 2.dp.toPx()))
    }

    drawing.rsiPanel?.let {
        drawOscillator(it, drawing.plotLeft, drawing.plotRight, drawing.xs, panPx, drawing.candleWidth, grid, averageStroke, dash)
        it.guides.forEachIndexed { index, y ->
            val label = rsiGuideLabels[index]
            drawText(label, topLeft = Offset(drawing.plotRight - label.size.width - 4.dp.toPx(), y - label.size.height / 2f))
        }
    }
    drawing.macdPanel?.let {
        drawOscillator(it, drawing.plotLeft, drawing.plotRight, drawing.xs, panPx, drawing.candleWidth, grid, averageStroke)
    }

    val labelCorner = CornerRadius(3.dp.toPx())
    translate(left = panPx) {
        for (i in segmentLabels.indices) {
            val label = segmentLabels[i]
            val box = label.box
            drawRoundRect(
                color = labelBackground,
                topLeft = Offset(label.backgroundLeft, box.top),
                size = Size((label.backgroundRight - label.backgroundLeft).coerceAtLeast(1f), box.height),
                cornerRadius = labelCorner,
            )
            drawText(label.text, topLeft = Offset(box.left, box.top))
        }
    }
    for (i in axisLabels.indices) {
        val label = axisLabels[i]
        when {
            label.tag -> {
                drawText(label.text, color = lineColor, topLeft = Offset(label.x, label.y))
            }
            // A time tick's own bar moves with the pan, so the tick slides with it, kept on the axis.
            label.center != null -> {
                val x = (label.center + panPx - label.text.size.width / 2f)
                    .coerceIn(drawing.plotLeft, maxOf(drawing.plotLeft, drawing.plotRight - label.text.size.width))
                drawText(label.text, topLeft = Offset(x, label.y))
            }
            else -> drawText(label.text, topLeft = Offset(label.x, label.y))
        }
    }

    selected?.let { index ->
        if (index in 0 until drawing.count) {
            val x = drawing.xs[index] + panPx
            drawLine(cursor, Offset(x, drawing.plotTop), Offset(x, drawing.plotBottom), strokeWidth = 1.dp.toPx())
            val y = drawing.closeY[index]
            if (y >= drawing.plotTop && y <= drawing.priceBottom && !drawing.comparing) {
                drawLine(cursor, Offset(drawing.plotLeft, y), Offset(drawing.plotRight, y), hairline)
                val center = Offset(x, y)
                drawCircle(background, radius = 7.dp.toPx(), center = center)
                drawCircle(cursor, radius = 4.dp.toPx(), center = center)
            }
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
