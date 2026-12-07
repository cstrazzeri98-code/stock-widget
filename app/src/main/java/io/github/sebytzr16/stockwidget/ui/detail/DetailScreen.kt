package io.github.sebytzr16.stockwidget.ui.detail

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.DataStatus
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.MarketPhase
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.chart.ChartMath
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle
import io.github.sebytzr16.stockwidget.core.chart.CompareLine
import io.github.sebytzr16.stockwidget.core.chart.chartBars
import io.github.sebytzr16.stockwidget.core.chart.chartPrices
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.dividends.DividendMetrics
import io.github.sebytzr16.stockwidget.ui.detail.cards.DividendGrowthCard
import io.github.sebytzr16.stockwidget.system.Notifier
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.AlertUi
import io.github.sebytzr16.stockwidget.ui.ChartLoad
import io.github.sebytzr16.stockwidget.ui.ChartRequest
import io.github.sebytzr16.stockwidget.ui.DetailUi
import io.github.sebytzr16.stockwidget.ui.FundamentalsLoad
import io.github.sebytzr16.stockwidget.ui.NewsLoad
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.CardTitle
import io.github.sebytzr16.stockwidget.ui.components.LabeledValue
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.components.chart.ChartSettings
import io.github.sebytzr16.stockwidget.ui.components.chart.ChartSettingsSaver
import io.github.sebytzr16.stockwidget.ui.components.chart.ComparePickerSheet
import io.github.sebytzr16.stockwidget.ui.components.chart.FullscreenChart
import io.github.sebytzr16.stockwidget.ui.components.chart.ChartAlertActions
import io.github.sebytzr16.stockwidget.ui.components.chart.StockChart
import io.github.sebytzr16.stockwidget.ui.components.chart.chartCandidate
import io.github.sebytzr16.stockwidget.ui.components.marketDotColor
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.detail.cards.FundamentalsSection
import io.github.sebytzr16.stockwidget.ui.detail.cards.KeyStatisticsCard
import io.github.sebytzr16.stockwidget.ui.news.NewsSectionContent
import io.github.sebytzr16.stockwidget.ui.news.WhyMovingCard
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import io.github.sebytzr16.stockwidget.ui.transactions.TransactionEditor
import java.time.LocalDate
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    vm: AppViewModel,
    symbol: String,
    showBack: Boolean,
    onBack: () -> Unit,
    onTransactions: (String) -> Unit = {},
) {
    LaunchedEffect(symbol) { vm.select(symbol) }
    // One stock is on screen at a time; closing it drops it from the Live loop's visible set.
    DisposableEffect(symbol) { onDispose { vm.clearDetail(symbol) } }
    val detail by vm.detail.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val request = selection?.takeIf { it.symbol == symbol } ?: ChartRequest(symbol)
    val range = request.range
    val chartLoad by vm.chart.collectAsStateWithLifecycle()
    val newsLoad by vm.news.collectAsStateWithLifecycle()
    val fundamentalsLoad by vm.fundamentals.collectAsStateWithLifecycle()
    val compareLoad by vm.compare.collectAsStateWithLifecycle()
    val chart = chartLoad?.takeIf { it.request == request }?.value ?: ChartLoad.Loading
    val news = newsLoad?.takeIf { it.request == symbol }?.value ?: NewsLoad.Loading
    val fundamentals = fundamentalsLoad?.takeIf { it.request == symbol }?.value ?: FundamentalsLoad.Loading
    val compare = compareLoad?.takeIf { it.request == request }?.value.orEmpty()
    val user by vm.user.collectAsStateWithLifecycle()
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val compareSymbols by vm.compareSymbols.collectAsStateWithLifecycle()
    // The cash-dividend history for the growth card; cached for a day by the repository.
    val dividendHistory by produceState<List<io.github.sebytzr16.stockwidget.core.tools.DividendEvent>>(
        emptyList(), symbol,
    ) {
        value = try {
            vm.data.events(symbol)?.dividends.orEmpty()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    var sheet by rememberSaveable(symbol) { mutableStateOf<String?>(null) }
    // Remember the id, not the alert object: a rotation restores the sheet, so the alert it edits
    // is resolved from the current list instead of being lost and creating a duplicate on save.
    var editingAlertId by rememberSaveable(symbol) { mutableStateOf<Long?>(null) }
    var chartAlertId by rememberSaveable(symbol) { mutableStateOf<Long?>(null) }
    var deletingAlert by remember { mutableStateOf<AlertUi?>(null) }
    var fullscreen by rememberSaveable(symbol) { mutableStateOf(false) }
    var chartSettings by rememberSaveable(symbol, stateSaver = ChartSettingsSaver) { mutableStateOf(ChartSettings()) }
    var scrub by remember(symbol, range, chart) { mutableStateOf<PricePoint?>(null) }
    val d = detail?.takeIf { it.symbol == symbol }
    val editingAlert = editingAlertId?.let { id -> d?.alerts?.firstOrNull { it.id == id }?.alert }
    val background = MaterialTheme.colorScheme.background
    val context = LocalContext.current
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.message(R.string.msg_notifications_denied)
    }
    fun saveAlert(alert: PriceAlert, creating: Boolean) {
        vm.saveAlert(alert)
        if (creating && Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(context)) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = { Text(d?.display ?: displaySymbol(symbol), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = onBack) {
                            AppIcon(R.drawable.ic_back, stringResource(R.string.back), tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                },
                actions = {
                    if (d?.quote != null) {
                        IconButton(onClick = { editingAlertId = null; sheet = "alert" }) {
                            AppIcon(R.drawable.ic_bell, stringResource(R.string.price_alerts))
                        }
                        IconButton(onClick = { sheet = "share" }) { AppIcon(R.drawable.ic_share, stringResource(R.string.share)) }
                    }
                    if (d != null) {
                        if (d.inList) {
                            IconButton(onClick = { vm.togglePin(symbol) }) {
                                AppIcon(
                                    if (d.pinned) R.drawable.ic_pin_filled else R.drawable.ic_pin,
                                    stringResource(if (d.pinned) R.string.unpin else R.string.pin, d.display),
                                    tint = if (d.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            IconButton(onClick = { vm.add(SearchResult(symbol, d.quote?.name ?: d.display, "", "")) }) {
                                AppIcon(R.drawable.ic_add, stringResource(R.string.add_symbol, d.display))
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background, scrolledContainerColor = background),
            )
        },
    ) { padding ->
        if (d == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Header(d, chart, range, scrub, user.settings.chartStyle.adjustedPrices && compare.size < 2)
            ChartSection(
                d = d,
                chart = chart,
                range = range,
                settings = chartSettings,
                style = user.settings.chartStyle,
                onStyle = { style -> vm.updateSettings { it.copy(chartStyle = style) } },
                onSettings = { chartSettings = it },
                compare = compare,
                onScrub = { scrub = it },
                onCompare = { sheet = "compare" },
                onClearCompare = { vm.clearCompare() },
                onFullscreen = { fullscreen = true },
            )
            RangePicker(range, vm::setRange)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // One key-statistics card, then the type-specific fundamentals cards.
                (news as? NewsLoad.Ready)?.let { ready ->
                    WhyMovingCard(
                        quote = d.quote,
                        news = ready.items,
                        now = System.currentTimeMillis(),
                        onOpen = { openLink(context, it) },
                    )
                }
                KeyStatisticsCard(d, fundamentals)
                FundamentalsSection(d, fundamentals)
                val dividendGrowth = remember(dividendHistory, symbol) {
                    DividendMetrics.growth(dividendHistory, LocalDate.now())
                }
                if (dividendGrowth != null) DividendGrowthCard(dividendGrowth)
                val yieldOnCost = remember(dividendHistory, d.holding, d.quote) {
                    val quoteCurrency = d.quote?.currency.orEmpty()
                    val annual = DividendMetrics.trailingPerShareMajor(dividendHistory, quoteCurrency, LocalDate.now())
                    // Both figures must be in the major unit: the dividend is converted, so the
                    // average cost is too (older snapshots may store it in the quote's minor unit).
                    val cost = d.holding?.let { holding ->
                        val major = Currencies.unit(quoteCurrency).major
                        val raw = holding.averageCostExact ?: holding.avgCost.toBigDecimal()
                        if (holding.costCurrency.isNotBlank() && holding.costCurrency == major) raw
                        else holding.costInQuoteUnits(quoteCurrency).multiply(java.math.BigDecimal.valueOf(Currencies.unit(quoteCurrency).factor))
                    }
                    DividendMetrics.yieldOnCostPercent(annual, cost)?.let { Fmt.percentValue(it.toDouble()) }
                }
                if (d.canHold && d.quote != null) PositionCard(
                    d,
                    onEdit = { sheet = "hold" },
                    onAddTransaction = { sheet = "tx" },
                    onHistory = { onTransactions(symbol) },
                    yieldOnCost = yieldOnCost,
                )
                else d.positionWarning?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AlertsCard(
                    d,
                    alertsOn = user.settings.alertsEnabled,
                    onAdd = { editingAlertId = null; sheet = "alert" },
                    onEdit = { editingAlertId = it.id; sheet = "alert" },
                    onToggle = vm::setAlertEnabled,
                    onDelete = { deletingAlert = it },
                )
                NotesCard(d.note, onSave = { vm.setNote(symbol, it) })
            }
            NewsSection(news)
            Text(
                stringResource(R.string.disclaimer_short),
                style = MaterialTheme.typography.labelSmall,
                color = LocalPalette.current.text3,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
            )
        }
    }

    val q = d?.quote
    when (sheet) {
        "hold" -> if (d != null && q != null) {
            HoldingSheet(d, q, onSave = { vm.setHolding(symbol, it); sheet = null }, onDismiss = { sheet = null })
        }
        "alert" -> if (q != null && (editingAlertId == null || editingAlert != null)) {
            AlertSheet(
                q,
                initial = editingAlert,
                onSave = {
                    saveAlert(it, creating = editingAlert == null)
                    editingAlertId = null
                    sheet = null
                },
                onDelete = editingAlert?.let { alert -> { vm.deleteAlert(alert.id); editingAlertId = null; sheet = null } },
                onDismiss = { editingAlertId = null; sheet = null },
            )
        }
        "share" -> if (q != null) {
            ShareSheet(q, onCopied = { if (Build.VERSION.SDK_INT < 33) vm.message(R.string.msg_copied) }, onDismiss = { sheet = null })
        }
        "tx" -> if (q != null) {
            TransactionEditor(
                history = ledger?.transactions.orEmpty().filter { it.symbol == symbol },
                initial = null,
                defaultSymbol = symbol,
                defaultCurrency = q.currency,
                readOnly = ledger == null || ledger?.isReadOnly == true,
                onSave = { draft ->
                    vm.saveTransaction(draft, null)
                    sheet = null
                },
                onDismiss = { sheet = null },
            )
        }
        "compare" -> ComparePickerSheet(
            base = symbol,
            watchlist = user.items.map { chartCandidate(it.symbol, it.name) },
            indices = Indices.POPULAR.map { chartCandidate(it.symbol, it.short) },
            selected = compareSymbols,
            max = AppViewModel.MAX_COMPARE,
            onToggle = { vm.toggleCompare(it) },
            onClear = { vm.clearCompare() },
            onDismiss = { sheet = null },
        )
    }
    deletingAlert?.let { alert ->
        AlertDialog(
            onDismissRequest = { deletingAlert = null },
            title = { Text(stringResource(R.string.delete_alert)) },
            text = { Text(stringResource(R.string.delete_alert_message, alert.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteAlert(alert.id)
                    deletingAlert = null
                }) { Text(stringResource(R.string.delete_alert)) }
            },
            dismissButton = { TextButton(onClick = { deletingAlert = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    // Kept open across range changes: the dialog shows the load itself instead of closing.
    if (fullscreen && d != null) {
        val alerts = remember(d.alerts) { d.alerts.map { it.alert } }
        FullscreenChart(
            display = d.display,
            chart = chart,
            symbol = symbol,
            quote = q,
            range = range,
            settings = chartSettings,
            onSettings = { chartSettings = it },
            compare = compare,
            onScrub = { scrub = it },
            // Stacks one window at a time, so the picker never fights the full-screen view.
            onCompare = { fullscreen = false; sheet = "compare" },
            onClearCompare = { vm.clearCompare() },
            onDismiss = { fullscreen = false; chartAlertId = null; scrub = null },
            style = user.settings.chartStyle,
            onStyle = { style -> vm.updateSettings { it.copy(chartStyle = style) } },
            loadCandles = if (vm.data.supportsCandleHistory) ({ size, period -> vm.data.candles(symbol, size, period) }) else null,
            alerts = alerts,
            alertActions = ChartAlertActions(
                onCreate = { price, kind -> saveAlert(PriceAlert(NEW_ALERT_ID, symbol, kind, price), creating = true) },
                onEdit = { chartAlertId = it.id },
                onMove = { alert, price -> vm.saveAlert(alert.copy(value = price), expected = alert) },
                onDelete = {
                    vm.deleteAlert(it.id)
                    if (chartAlertId == it.id) chartAlertId = null
                },
            ),
            rangeChips = { RangePicker(range, vm::setRange) },
            alertEditor = {
                alerts.firstOrNull { it.id == chartAlertId }?.let { alert ->
                    AlertSheet(
                        q ?: Quote(symbol),
                        initial = alert,
                        onSave = { saveAlert(it, creating = false); chartAlertId = null },
                        onDelete = { vm.deleteAlert(alert.id); chartAlertId = null },
                        onDismiss = { chartAlertId = null },
                    )
                }
            },
        )
    }
}

@Composable
private fun Header(d: DetailUi, chart: ChartLoad, range: ChartRange, point: PricePoint?, adjustedPrices: Boolean) {
    val context = LocalContext.current
    val q = d.quote
    val series = (chart as? ChartLoad.Ready)?.series
    val prices = remember(series, adjustedPrices) { series?.chartPrices(adjustedPrices) }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text(d.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(d.source, style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (q == null) {
            Text(Fmt.UNAVAILABLE, style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 6.dp))
            Text(stringResource(R.string.no_data), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        // Until a range has loaded, the header keeps showing today's move.
        val price = when {
            point != null -> point.price
            prices != null -> prices.livePrice(q.price)
            else -> q.price
        }?.takeIf { it.isFinite() }
        val reference = (if (prices == null) q.previousClose else prices.reference)?.takeIf { it > 0.0 }
        val delta = if (price != null && reference != null) price - reference else null
        val pct = if (delta != null && reference != null) delta / reference * 100.0 else null
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        val color = if (delta == null) secondary else trendColor(delta >= 0.0)
        val lastTime = series?.points?.lastOrNull()?.time
        val suffix = when {
            point != null -> pointLabel(context, point.time, range, axis = false)
            series == null -> stringResource(R.string.range_today)
            // Before the open the 1D chart is the last session: name its day.
            range == ChartRange.D1 && lastTime != null && !DateUtils.isToday(lastTime) -> DateUtils.formatDateTime(
                context, lastTime,
                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
                    DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
            )
            else -> stringResource(rangeCaption(range))
        }
        Text(Fmt.price(price, q.currency, q.priceHint), style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 6.dp))
        val arrow = if (delta == null) null else stringResource(if (delta >= 0.0) R.string.trend_up else R.string.trend_down)
        Text(
            buildAnnotatedString {
                if (delta == null || arrow == null) {
                    withStyle(SpanStyle(color = secondary)) { append(Fmt.UNAVAILABLE) }
                } else {
                    withStyle(SpanStyle(color = color, fontWeight = FontWeight.Medium)) {
                        append(arrow)
                        append(" ")
                        append(Fmt.amountAndPercent(Fmt.signedPrice(delta, q.currency, Fmt.priceDecimals(q.price, q.priceHint)), pct))
                    }
                }
                withStyle(SpanStyle(color = secondary)) { append("  $suffix") }
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        if (point == null && range == ChartRange.D1) {
            d.ext?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = secondary, modifier = Modifier.padding(top = 2.dp)) }
        }
        if (d.dataStatus == DataStatus.STALE) {
            Text(stringResource(R.string.quote_stale), style = MaterialTheme.typography.labelSmall, color = secondary)
        }
        d.status?.let { StatusChip(it, d.statusPhase) }
        if (d.holidayHint) {
            Text(
                stringResource(R.string.holiday_calendar_missing),
                style = MaterialTheme.typography.labelSmall,
                color = secondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // The quote's own timestamp, so a delayed price is never mistaken for a live one.
        val stamp = q.marketTime.takeIf { it > 0L } ?: q.fetchedAt.takeIf { it > 0L }
        if (stamp != null) {
            Text(
                stringResource(
                    R.string.detail_data_time,
                    DateUtils.formatDateTime(
                        context,
                        stamp,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
                    ),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = secondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun StatusChip(text: String, phase: MarketPhase?) {
    val dot = marketDotColor(phase)
    Surface(shape = RoundedCornerShape(13.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.padding(top = 10.dp)) {
        Row(Modifier.height(26.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChartSection(
    d: DetailUi,
    chart: ChartLoad,
    range: ChartRange,
    settings: ChartSettings,
    style: ChartStyle,
    onStyle: (ChartStyle) -> Unit,
    onSettings: (ChartSettings) -> Unit,
    compare: List<CompareLine>,
    onScrub: (PricePoint?) -> Unit,
    onCompare: () -> Unit,
    onClearCompare: () -> Unit,
    onFullscreen: () -> Unit,
) {
    val context = LocalContext.current
    val q = d.quote
    val text3 = LocalPalette.current.text3
    val alerts = remember(d.alerts) { d.alerts.map { it.alert } }
    // The controls take a row of their own, so the plot is a little taller than it used to be.
    val panelCount = if (chart is ChartLoad.Ready && compare.size < 2) listOf(style.rsi, style.macd).count { it } else 0
    Box(Modifier.fillMaxWidth().padding(top = 2.dp).height(262.dp + 72.dp * panelCount), contentAlignment = Alignment.Center) {
        when (chart) {
            is ChartLoad.Ready -> StockChart(
                series = chart.series,
                symbol = d.symbol,
                quote = q,
                range = range,
                settings = settings,
                onSettings = onSettings,
                compare = compare,
                onScrub = onScrub,
                modifier = Modifier.fillMaxSize(),
                onCompare = onCompare,
                onClearCompare = onClearCompare,
                onFullscreen = onFullscreen,
                style = style,
                onStyle = onStyle,
                alerts = alerts,
            )
            ChartLoad.Loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
            ChartLoad.Failed -> Text(stringResource(R.string.chart_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            ChartLoad.Empty -> Text(stringResource(R.string.chart_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
    val series = (chart as? ChartLoad.Ready)?.series
    if (series != null && series.points.size >= 2) {
        val points = series.points
        // A one-day chart spans its whole session, extended hours included only when it draws them.
        // The inline chart ends its window on the last bar, so the labels follow the same window.
        val window = remember(series, range, q?.regular, q?.pre, q?.post, settings.extended) {
            if (range == ChartRange.D1) {
                val bars = series.chartBars().let { if (settings.extended) it else ChartMath.regularOnly(it) }
                ChartMath.dayWindow(bars, q?.regular, q?.pre, q?.post, endAtLastBar = true)
            } else {
                null
            }
        }
        val times = if (window != null) listOf(window.start, (window.start + window.end) / 2, window.end)
        else listOf(points.first().time, points[points.size / 2].time, points.last().time)
        // The inline plot insets both sides by 16dp and draws its last-price tag inside the plot,
        // so the labels use the same insets and the final tick stays under its bar.
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            times.forEachIndexed { i, t ->
                if (i > 0) Spacer(Modifier.weight(1f))
                Text(pointLabel(context, t, range, axis = true), style = MaterialTheme.typography.labelSmall, color = text3)
            }
        }
    }
}

@Composable
private fun RangePicker(selected: ChartRange, onPick: (ChartRange) -> Unit) {
    Row(
        Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ChartRange.entries.forEach { r ->
            val on = r == selected
            Box(
                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(selected = on, onClick = { onPick(r) }, role = Role.Tab),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    r.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PositionCard(
    d: DetailUi,
    onEdit: () -> Unit,
    onAddTransaction: () -> Unit,
    onHistory: () -> Unit,
    yieldOnCost: String? = null,
) {
    val p = d.position
    SectionCard {
        CardTitle(stringResource(R.string.your_position)) {
            if (p != null) TextButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
        }
        d.positionWarning?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (p == null) {
            Text(
                stringResource(R.string.position_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            FilledTonalButton(onClick = onEdit) {
                AppIcon(R.drawable.ic_add, null, Modifier.size(18.dp), tint = LocalContentColor.current)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.add_position))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onAddTransaction) { Text(stringResource(R.string.add_transaction)) }
                TextButton(onClick = onHistory) { Text(stringResource(R.string.transaction_history)) }
            }
        } else {
            Row(Modifier.padding(top = 4.dp)) {
                LabeledValue(stringResource(R.string.holding), p.holding, Modifier.weight(1f))
                LabeledValue(stringResource(R.string.avg_cost), p.avgCost, Modifier.weight(1f))
            }
            Row(Modifier.padding(top = 12.dp)) {
                LabeledValue(stringResource(R.string.market_value), p.value, Modifier.weight(1f))
                LabeledValue(stringResource(R.string.today), p.day, Modifier.weight(1f), valueColor = trendColor(p.dayUp))
            }
            LabeledValue(stringResource(R.string.total_return), p.total, Modifier.padding(top = 12.dp), valueColor = trendColor(p.totalUp))
            if (yieldOnCost != null) {
                LabeledValue(stringResource(R.string.yield_on_cost), yieldOnCost, Modifier.padding(top = 12.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onAddTransaction) { Text(stringResource(R.string.add_transaction)) }
                TextButton(onClick = onHistory) { Text(stringResource(R.string.transaction_history)) }
            }
        }
    }
}

/** Price alerts with their re-arm state, plus the background-refresh note. */
@Composable
private fun AlertsCard(
    d: DetailUi,
    alertsOn: Boolean,
    onAdd: () -> Unit,
    onEdit: (PriceAlert) -> Unit,
    onToggle: (Long, Boolean) -> Unit,
    onDelete: (AlertUi) -> Unit,
) {
    val text3 = LocalPalette.current.text3
    SectionCard {
        CardTitle(stringResource(R.string.price_alerts)) {
            if (d.quote != null) {
                TextButton(onClick = onAdd) {
                    AppIcon(R.drawable.ic_add, null, Modifier.size(18.dp), tint = LocalContentColor.current)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.add))
                }
            }
        }
        if (!alertsOn) {
            Text(stringResource(R.string.alerts_off_hint), style = MaterialTheme.typography.bodySmall, color = text3, modifier = Modifier.padding(bottom = 6.dp))
        }
        if (d.alerts.isEmpty()) {
            Text(stringResource(R.string.alerts_empty, d.display), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        d.alerts.forEach { a ->
            RowDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(enabled = d.quote != null) { onEdit(a.alert) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(a.title, style = MaterialTheme.typography.bodyLarge)
                    Text(a.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onDelete(a) }) { AppIcon(R.drawable.ic_trash, stringResource(R.string.delete_alert), Modifier.size(20.dp), tint = text3) }
                Switch(checked = a.enabled, onCheckedChange = { onToggle(a.id, it) })
            }
        }
        Text(
            stringResource(R.string.alert_background_note),
            style = MaterialTheme.typography.labelSmall,
            color = text3,
            modifier = Modifier.padding(top = if (d.alerts.isEmpty()) 8.dp else 12.dp),
        )
    }
}

@Composable
private fun NotesCard(note: String, onSave: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable(note) { mutableStateOf(note) }
    SectionCard {
        CardTitle(stringResource(R.string.notes)) {
            TextButton(onClick = {
                if (editing) onSave(text)
                editing = !editing
            }) {
                Text(stringResource(if (editing) R.string.done else if (note.isBlank()) R.string.add else R.string.edit))
            }
        }
        if (editing) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.note_hint)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp),
            )
        } else {
            Text(
                note.ifBlank { stringResource(R.string.note_hint) },
                style = MaterialTheme.typography.bodyLarge,
                color = if (note.isBlank()) LocalPalette.current.text3 else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun NewsSection(news: NewsLoad) {
    val context = LocalContext.current
    NewsSectionContent(news, onOpen = { openLink(context, it) })
}

private fun openLink(context: Context, link: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
}

private fun rangeCaption(range: ChartRange): Int = when (range) {
    ChartRange.D1 -> R.string.range_today
    ChartRange.W1 -> R.string.range_week
    ChartRange.M1 -> R.string.range_month
    ChartRange.M3 -> R.string.range_3_months
    ChartRange.M6 -> R.string.range_6_months
    ChartRange.YTD -> R.string.range_ytd
    ChartRange.Y1 -> R.string.range_year
    ChartRange.Y5 -> R.string.range_5_years
    ChartRange.MAX -> R.string.range_max
}

/** Time or date of a chart point, detailed for the header and short for the axis. */
private fun pointLabel(context: Context, time: Long, range: ChartRange, axis: Boolean): String {
    if (axis && (range == ChartRange.Y5 || range == ChartRange.MAX)) {
        return Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.YEAR).toString()
    }
    val flags = when (range) {
        ChartRange.D1 -> DateUtils.FORMAT_SHOW_TIME
        ChartRange.W1 -> if (axis) DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
        else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME
        ChartRange.M1, ChartRange.M3, ChartRange.M6, ChartRange.YTD ->
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
        ChartRange.Y1 -> if (axis) DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_SHOW_YEAR
        else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR
        ChartRange.Y5, ChartRange.MAX -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR
    }
    return DateUtils.formatDateTime(context, time, flags)
}
