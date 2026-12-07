package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.chart.CandleInterval
import io.github.sebytzr16.stockwidget.core.chart.CandlePages
import io.github.sebytzr16.stockwidget.core.chart.ChartPriceRange
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle
import io.github.sebytzr16.stockwidget.core.chart.ChartViewport
import io.github.sebytzr16.stockwidget.core.chart.CompareLine
import io.github.sebytzr16.stockwidget.core.chart.chartBars
import io.github.sebytzr16.stockwidget.ui.ChartLoad
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The chart on its own, full screen, so a phone held sideways shows the whole range. It keeps
 * the inline overlays and offers a separate candle interval and navigation controls.
 */
@Composable
fun FullscreenChart(
    display: String,
    chart: ChartLoad,
    symbol: String,
    quote: Quote?,
    range: ChartRange,
    settings: ChartSettings,
    onSettings: (ChartSettings) -> Unit,
    compare: List<CompareLine>,
    onScrub: (PricePoint?) -> Unit,
    onCompare: (() -> Unit)?,
    onClearCompare: (() -> Unit)?,
    onDismiss: () -> Unit,
    style: ChartStyle,
    onStyle: (ChartStyle) -> Unit,
    loadCandles: (suspend (CandleInterval, String) -> RangeSeries?)?,
    alerts: List<PriceAlert>,
    alertActions: ChartAlertActions,
    rangeChips: (@Composable () -> Unit)? = null,
    alertEditor: (@Composable () -> Unit)? = null,
) {
    val canLoad = loadCandles != null
    var interval by rememberSaveable(symbol) {
        mutableStateOf(CandleInterval.forRange(range).takeIf { canLoad && compare.size < 2 })
    }
    var styleOpen by rememberSaveable { mutableStateOf(false) }
    var scrubMode by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(ChartMode.CANDLE) }
    val active = interval.takeIf { canLoad }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        AppIcon(R.drawable.ic_close, stringResource(R.string.chart_close))
                    }
                    Text(
                        stringResource(R.string.chart_trading_title, display, active?.let { stringResource(it.labelResource()) } ?: range.label),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (canLoad) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        FilterChip(
                            selected = active == null,
                            onClick = { interval = null },
                            label = { Text(stringResource(if (compare.size >= 2) R.string.chart_compare else R.string.chart_range)) },
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        CandleInterval.entries.forEach { size ->
                            FilterChip(
                                selected = active == size,
                                onClick = {
                                    onScrub(null)
                                    interval = size
                                    mode = ChartMode.CANDLE
                                },
                                label = { Text(stringResource(size.labelResource())) },
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                    }
                }
                key(symbol, active, range.takeIf { active == null }) {
                    TradingChart(
                        inline = chart,
                        symbol = symbol,
                        quote = quote,
                        range = range,
                        interval = active,
                        loadCandles = loadCandles,
                        settings = if (active == null) settings else settings.copy(mode = mode, extended = false),
                        onSettings = {
                            if (active == null) onSettings(it)
                            else {
                                mode = it.mode
                                onSettings(settings.copy(volume = it.volume, averages = it.averages))
                            }
                        },
                        compare = if (active == null) compare else emptyList(),
                        onCompare = onCompare,
                        onClearCompare = onClearCompare,
                        style = style,
                        onStyle = onStyle,
                        onScrub = if (active == null) onScrub else { _ -> },
                        scrubMode = scrubMode,
                        onToggleScrub = { scrubMode = !scrubMode },
                        onStyleOpen = { styleOpen = true },
                        alerts = alerts,
                        alertActions = alertActions,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (active == null) rangeChips?.invoke()
            }
        }
        if (styleOpen) {
            ChartStyleSheet(style, comparing = active == null && compare.size >= 2, onSave = onStyle, onDismiss = { styleOpen = false })
        }
        alertEditor?.invoke()
    }
}

private fun CandleInterval.labelResource(): Int = when (this) {
    CandleInterval.M1 -> R.string.candle_size_1m
    CandleInterval.M5 -> R.string.candle_size_5m
    CandleInterval.M15 -> R.string.candle_size_15m
    CandleInterval.M30 -> R.string.candle_size_30m
    CandleInterval.H1 -> R.string.candle_size_1h
    CandleInterval.H4 -> R.string.candle_size_4h
    CandleInterval.H8 -> R.string.candle_size_8h
    CandleInterval.DAY -> R.string.candle_size_day
    CandleInterval.WEEK -> R.string.candle_size_week
    CandleInterval.MONTH -> R.string.candle_size_month
}

@Composable
private fun TradingChart(
    inline: ChartLoad,
    symbol: String,
    quote: Quote?,
    range: ChartRange,
    interval: CandleInterval?,
    loadCandles: (suspend (CandleInterval, String) -> RangeSeries?)?,
    settings: ChartSettings,
    onSettings: (ChartSettings) -> Unit,
    compare: List<CompareLine>,
    onCompare: (() -> Unit)?,
    onClearCompare: (() -> Unit)?,
    style: ChartStyle,
    onStyle: (ChartStyle) -> Unit,
    onScrub: (PricePoint?) -> Unit,
    scrubMode: Boolean,
    onToggleScrub: () -> Unit,
    onStyleOpen: () -> Unit,
    alerts: List<PriceAlert>,
    alertActions: ChartAlertActions,
    modifier: Modifier = Modifier,
) {
    val intervalKey = interval?.name.orEmpty()
    var trading by remember { mutableStateOf<ChartLoad>(ChartLoad.Loading) }
    // The window and the pages loaded so far outlive a rotation, so the chart reopens as it was.
    var viewport by rememberSaveable(intervalKey, stateSaver = ChartViewportSaver) { mutableStateOf<ChartViewport?>(null) }
    var previousLogarithmic by rememberSaveable { mutableStateOf(style.logarithmic) }
    var previousAdjusted by rememberSaveable { mutableStateOf(style.adjustedPrices) }
    LaunchedEffect(style.logarithmic, style.adjustedPrices) {
        if (previousLogarithmic != style.logarithmic || previousAdjusted != style.adjustedPrices) {
            viewport = viewport?.copy(price = null)
            previousLogarithmic = style.logarithmic
            previousAdjusted = style.adjustedPrices
        }
    }
    var nextRange by rememberSaveable(intervalKey) { mutableIntStateOf(1) }
    var fetchingEarlier by remember { mutableStateOf(false) }
    // Set once a page fails, so a bad range is not requested again on every overscroll.
    var pagingFailed by remember(intervalKey) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(interval) {
        if (interval == null || loadCandles == null) return@LaunchedEffect
        trading = ChartLoad.Loading
        val loaded = fetchCandles(loadCandles, interval, interval.ranges.first())
        if (loaded !is ChartLoad.Ready) {
            trading = loaded
            return@LaunchedEffect
        }
        var merged = loaded.series
        // Reload every page already reached, so a rotation keeps the history paged in so far.
        val target = nextRange.coerceIn(1, interval.ranges.size)
        for (i in 1 until target) {
            val expanded = fetchCandles(loadCandles, interval, interval.ranges[i])
            if (expanded !is ChartLoad.Ready) break
            val page = expanded.series
            if (CandlePages.isOlder(page, merged)) {
                merged = withContext(Dispatchers.Default) { CandlePages.merge(page, merged) }
            }
        }
        trading = ChartLoad.Ready(merged)
    }
    val chart = if (interval == null) inline else trading
    val series = (chart as? ChartLoad.Ready)?.series
    val count = remember(series, settings.extended) {
        val bars = series?.chartBars().orEmpty()
        if (settings.extended) bars.size else bars.count { !it.extended }
    }
    val window = viewport?.zoom(1.0, 0.0, count) ?: ChartViewport.auto(count)
    val onEarlier: () -> Unit = {
        if (series != null && interval != null && loadCandles != null && !fetchingEarlier && !pagingFailed &&
            nextRange < interval.ranges.size
        ) {
            fetchingEarlier = true
            scope.launch {
                try {
                    // Skip ranges that return the same oldest bar, such as a recently listed stock.
                    while (nextRange < interval.ranges.size) {
                        when (val expanded = fetchCandles(loadCandles, interval, interval.ranges[nextRange])) {
                            is ChartLoad.Ready -> {
                                nextRange++
                                if (!CandlePages.isOlder(expanded.series, series)) continue
                                val combined = withContext(Dispatchers.Default) { CandlePages.merge(expanded.series, series) }
                                viewport = viewport?.rebase(series.bars, combined.bars)
                                trading = ChartLoad.Ready(combined)
                                return@launch
                            }
                            // Unavailable: keep this range, so the next overscroll retries it.
                            ChartLoad.Empty -> return@launch
                            // A failure stops paging for the session instead of retrying it forever.
                            else -> {
                                pagingFailed = true
                                return@launch
                            }
                        }
                    }
                } finally {
                    fetchingEarlier = false
                }
            }
        }
    }
    Column(modifier.fillMaxWidth()) {
        // The controls sit in their own compact row above the plot, so the chart keeps the full
        // screen width instead of losing a third of it to a side rail.
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { viewport = null; onScrub(null) }, enabled = series != null) {
                Text(stringResource(R.string.chart_auto))
            }
            TextButton(
                onClick = onToggleScrub,
                modifier = Modifier.semantics { selected = scrubMode },
                enabled = series != null,
            ) {
                Text(
                    stringResource(R.string.chart_inspect),
                    color = if (scrubMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onStyleOpen) {
                AppIcon(R.drawable.ic_settings, stringResource(R.string.chart_style))
            }
            if (fetchingEarlier) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when (chart) {
                is ChartLoad.Ready -> StockChart(
                    series = chart.series,
                    symbol = symbol,
                    quote = quote,
                    range = interval?.labelRange ?: range,
                    settings = settings,
                    onSettings = onSettings,
                    compare = compare,
                    onScrub = onScrub,
                    onCompare = onCompare,
                    onClearCompare = onClearCompare.takeIf { compare.size >= 2 },
                    modifier = Modifier.fillMaxSize(),
                    style = style,
                    onStyle = onStyle,
                    showSession = interval == null && range == ChartRange.D1,
                    alerts = alerts,
                    alertActions = alertActions,
                    navigation = ChartNavigation(
                        window, scrubMode, { update -> viewport = update(viewport?.zoom(1.0, 0.0, count) ?: window) }, onEarlier,
                    ),
                )
                ChartLoad.Loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                ChartLoad.Failed, ChartLoad.Empty -> Text(
                    stringResource(if (chart == ChartLoad.Failed) R.string.chart_failed else R.string.chart_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** One candle load: an unavailable range is empty, any failure is failed, and cancellation is not. */
private suspend fun fetchCandles(
    load: suspend (CandleInterval, String) -> RangeSeries?,
    interval: CandleInterval,
    range: String,
): ChartLoad = try {
    load(interval, range)?.let { ChartLoad.Ready(it) } ?: ChartLoad.Empty
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    ChartLoad.Failed
}

/** Keeps the full-screen window across rotation, including its vertical price range. */
private val ChartViewportSaver = listSaver<ChartViewport?, Any>(
    save = { viewport ->
        if (viewport == null) emptyList()
        else listOf(
            viewport.start, viewport.span, viewport.price?.low ?: Double.NaN, viewport.price?.high ?: Double.NaN,
            viewport.price?.logarithmic ?: false,
        )
    },
    restore = { saved ->
        val start = saved.getOrNull(0) as? Double ?: return@listSaver null
        val span = saved.getOrNull(1) as? Double ?: return@listSaver null
        val low = saved.getOrNull(2) as? Double
        val high = saved.getOrNull(3) as? Double
        val logarithmic = saved.getOrNull(4) == true
        val price = if (low != null && high != null && low.isFinite() && high.isFinite() && low < high &&
            (!logarithmic || low > 0.0)
        ) ChartPriceRange(low, high, logarithmic) else null
        ChartViewport(start, span, price)
    },
)
