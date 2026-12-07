package io.github.sebytzr16.stockwidget.ui.portfolio

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.PORTFOLIO_SYMBOL
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.portfolio.AllocationDimension
import io.github.sebytzr16.stockwidget.core.portfolio.AllocationResult
import io.github.sebytzr16.stockwidget.core.portfolio.AllocationSlice
import io.github.sebytzr16.stockwidget.core.portfolio.HoldingAnalytics
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioAnalytics
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioAnalyticsSummary
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioHistory
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioComparison
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioPerformance
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioReturnIssue
import io.github.sebytzr16.stockwidget.core.recurring.recurringReviews
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.Routes
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.CardTitle
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.detail.AlertSheet
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import io.github.sebytzr16.stockwidget.ui.tools.InfoTerm
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.min

/** Colors for allocation slices, chosen to stay distinguishable in light and dark themes. */
private val SliceColors = listOf(
    Color(0xFF0F6E6E), Color(0xFF3A7BD5), Color(0xFF8A5CF6), Color(0xFFD97706),
    Color(0xFFC42B2F), Color(0xFF12783A), Color(0xFF0891B2), Color(0xFFDB2777),
    Color(0xFF65A30D), Color(0xFF7C3AED), Color(0xFFEA580C), Color(0xFF475569),
)

private sealed interface HistoryLoad {
    data object Loading : HistoryLoad
    data object Empty : HistoryLoad
    data object Failed : HistoryLoad
    data class Ready(val history: PortfolioHistory) : HistoryLoad
}

/** What the per-holding bottom sheet shows: the action list or the edit form. */
private sealed interface HoldingSheetState {
    data class Actions(val holding: HoldingAnalytics) : HoldingSheetState
    data class Edit(val holding: HoldingAnalytics) : HoldingSheetState
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PortfolioScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onTransactions: () -> Unit = {},
    onPlans: () -> Unit = {},
    onNavigate: (String) -> Unit = {},
    onBackup: () -> Unit = {},
) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val currentLedger by vm.ledger.collectAsStateWithLifecycle()
    val inboxCount = remember(currentLedger) {
        currentLedger?.recurringReviews(promptOnly = false)?.size ?: 0
    }
    val mask = user.settings.privacyMask
    val home = user.settings.homeCurrency
    // A missing or read-only ledger must not look like an empty portfolio: Home still shows the
    // legacy holdings, so say the dashboard cannot be computed instead of printing zeroes.
    val ledgerUnavailable = currentLedger?.isReadOnly != false
    val transactions = currentLedger?.transactions.orEmpty()
    val summary = remember(transactions, market.quotes, market.fx, home, market.fundamentals) {
        PortfolioAnalytics.summary(transactions, market.quotes, market.fx, home, market.fundamentals)
    }
    var dimension by remember { mutableStateOf(AllocationDimension.ASSET) }
    val hasCountry = summary.holdings.any { it.country.isNotBlank() }
    LaunchedEffect(hasCountry) {
        // Do not keep a selection that is no longer offered; otherwise it silently
        // reappears when country data returns.
        if (!hasCountry && dimension == AllocationDimension.COUNTRY) dimension = AllocationDimension.ASSET
    }
    val activeDimension = if (!hasCountry && dimension == AllocationDimension.COUNTRY) {
        AllocationDimension.ASSET
    } else dimension
    val allocation = remember(summary.holdings, activeDimension) {
        PortfolioAnalytics.allocation(summary.holdings, activeDimension)
    }
    var range by rememberSaveable { mutableStateOf(ChartRange.M3) }
    var history by remember(range, currentLedger, home, market.lastSuccess, market.fx, market.quotes) {
        mutableStateOf<HistoryLoad>(HistoryLoad.Loading)
    }
    var historyGeneration by remember { mutableStateOf(0) }
    LaunchedEffect(range, currentLedger, home, market.lastSuccess, market.fx, market.quotes) {
        history = try {
            vm.portfolioHistory(range)?.let { HistoryLoad.Ready(it) } ?: HistoryLoad.Empty
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            HistoryLoad.Failed
        }
        historyGeneration++
    }
    val background = MaterialTheme.colorScheme.background
    var holdingSheet by remember { mutableStateOf<HoldingSheetState?>(null) }
    var deleteTarget by remember { mutableStateOf<HoldingAnalytics?>(null) }
    var rebalanceOpen by rememberSaveable { mutableStateOf(false) }
    val readyHistory = (history as? HistoryLoad.Ready)?.history
    val benchmark = user.portfolioBenchmark
    var comparison by remember(benchmark, historyGeneration) { mutableStateOf<PortfolioComparison?>(null) }
    var comparisonFinished by remember(benchmark, historyGeneration) { mutableStateOf(false) }
    LaunchedEffect(benchmark, historyGeneration) {
        if (benchmark == null || readyHistory == null) return@LaunchedEffect
        val points = readyHistory.points
        comparison = try {
            if (points.size < 2) null else {
                val closes = vm.data.portfolioDailySeries(benchmark, points.first().date, points.last().date)
                withContext(Dispatchers.Default) { PortfolioComparison.normalize(points, closes?.points.orEmpty()) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        comparisonFinished = true
    }
    // A portfolio alert sheet: `adding` for a new one, `editing` for an existing alert.
    var alertAdding by remember { mutableStateOf(false) }
    var alertEditing by remember { mutableStateOf<PriceAlert?>(null) }
    val portfolioAlerts = remember(user.alerts) { user.alerts.filter { it.kind.isPortfolio } }
    // A synthetic quote carrying the current total, so the sheet can show it and validate.
    val portfolioValue = summary.marketValue?.toDouble()
    val portfolioQuote = Quote(
        symbol = PORTFOLIO_SYMBOL,
        price = portfolioValue ?: 0.0,
        currency = home,
        marketTime = System.currentTimeMillis(),
        fetchedAt = System.currentTimeMillis(),
    )

    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.portfolio), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(R.drawable.ic_back, stringResource(R.string.portfolio_back), tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                actions = {
                    IconButton(onClick = { vm.updateSettings { it.copy(privacyMask = !it.privacyMask) } }) {
                        AppIcon(
                            if (mask) R.drawable.ic_eye_off else R.drawable.ic_eye,
                            stringResource(if (mask) R.string.privacy_show else R.string.privacy_hide),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background, scrolledContainerColor = background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") { SummaryCard(summary, mask, ledgerUnavailable) }
            if (!ledgerUnavailable) {
                item(key = "returns") {
                    ReturnCards(history, range, { range = it }, mask)
                }
            }
            item(key = "alerts") {
                PortfolioAlertsCard(
                    alerts = portfolioAlerts,
                    home = home,
                    enabled = user.settings.alertsEnabled,
                    canAdd = !ledgerUnavailable,
                    onAdd = { alertAdding = true },
                    onEdit = { alertEditing = it },
                    onToggle = { id, on -> vm.setAlertEnabled(id, on) },
                    onDelete = { vm.deleteAlert(it.id) },
                )
            }
            item(key = "actions") {
                PortfolioActions(
                    inboxCount = inboxCount,
                    onTransactions = onTransactions,
                    onPlans = onPlans,
                    onNavigate = onNavigate,
                    onBackup = onBackup,
                    onShareSnapshot = rememberPortfolioShare(summary, mask) { vm.message(R.string.share_snapshot_empty) },
                )
            }
            item(key = "performance") {
                PerformanceCard(
                    load = history,
                    mask = mask,
                    home = home,
                    unavailable = ledgerUnavailable,
                    benchmark = benchmark,
                    onBenchmark = vm.data::setPortfolioBenchmark,
                    comparison = comparison,
                    comparisonFinished = comparisonFinished,
                )
            }
            item(key = "allocation") {
                AllocationCard(
                    allocation = allocation,
                    dimension = activeDimension,
                    hasCountry = hasCountry,
                    onDimension = { dimension = it },
                    mask = mask,
                    home = home,
                    unavailable = ledgerUnavailable,
                )
            }
            if (!ledgerUnavailable && summary.holdings.isNotEmpty()) {
                item(key = "rebalance") {
                    RebalanceCard(summary, user.portfolioTargets, mask, rebalanceOpen,
                        { rebalanceOpen = !rebalanceOpen }, vm.data::setPortfolioTarget)
                }
            }
            item(key = "holdings-title") {
                CardTitle(stringResource(R.string.portfolio_holdings)) {
                    Text(
                        summary.holdings.size.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (summary.holdings.isEmpty()) {
                item(key = "holdings-empty") {
                    Text(
                        stringResource(if (ledgerUnavailable) R.string.portfolio_ledger_unavailable else R.string.portfolio_holdings_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(summary.holdings, key = { it.symbol }) { holding ->
                    HoldingRow(
                        holding,
                        mask,
                        home,
                        onClick = { onOpen(holding.symbol) },
                        onActions = { holdingSheet = HoldingSheetState.Actions(holding) },
                    )
                }
            }
            item(key = "activity-title") { CardTitle(stringResource(R.string.portfolio_activity)) }
            val recent = transactions.sortedByDescending { it.tradeTime }.take(10)
            if (recent.isEmpty()) {
                item(key = "activity-empty") {
                    Text(
                        stringResource(if (ledgerUnavailable) R.string.portfolio_ledger_unavailable else R.string.portfolio_activity_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(recent) { trade -> ActivityRow(trade, mask) }
            }
        }
    }

    val sheet = holdingSheet
    if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = { holdingSheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = LocalPalette.current.sheet,
        ) {
            when (sheet) {
                is HoldingSheetState.Actions -> HoldingActionsSheet(
                    holding = sheet.holding,
                    dripEnabled = sheet.holding.symbol in user.dripSymbols,
                    onDrip = { vm.setDrip(sheet.holding.symbol, it) },
                    onEdit = { holdingSheet = HoldingSheetState.Edit(sheet.holding) },
                    onDelete = {
                        deleteTarget = sheet.holding
                        holdingSheet = null
                    },
                    onTransactions = {
                        holdingSheet = null
                        onTransactions()
                    },
                )
                is HoldingSheetState.Edit -> PortfolioHoldingSheet(
                    holding = sheet.holding,
                    onSave = { input ->
                        vm.setHolding(sheet.holding.symbol, input)
                        holdingSheet = null
                    },
                    onDismiss = { holdingSheet = null },
                )
            }
        }
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.delete_position)) },
            text = { Text(stringResource(R.string.delete_position_message, displaySymbol(target.symbol))) },
            confirmButton = {
                TextButton(onClick = {
                    vm.setHolding(target.symbol, null)
                    deleteTarget = null
                }) { Text(stringResource(R.string.delete_position), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (alertAdding || alertEditing != null) {
        val editing = alertEditing
        AlertSheet(
            q = portfolioQuote,
            initial = editing,
            // Portfolio alerts run after each refresh; they need no chart line.
            kinds = listOf(AlertKind.PORTFOLIO_ABOVE, AlertKind.PORTFOLIO_BELOW, AlertKind.PORTFOLIO_MOVE),
            privacyMask = mask,
            onSave = {
                vm.saveAlert(it)
                alertAdding = false
                alertEditing = null
            },
            onDismiss = { alertAdding = false; alertEditing = null },
            onDelete = editing?.let { alert -> { vm.deleteAlert(alert.id); alertEditing = null } },
        )
    }
}

/** The portfolio hub: one compact overflow menu keeps every ledger and analytics entry point. */
@Composable
private fun PortfolioActions(
    inboxCount: Int,
    onTransactions: () -> Unit,
    onPlans: () -> Unit,
    onNavigate: (String) -> Unit,
    onBackup: () -> Unit,
    onShareSnapshot: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // The whole row opens the menu, and the "Open" button makes that obvious.
        Row(
            Modifier.fillMaxWidth()
                .clickable { expanded = true }
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.group_portfolio_tools),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // Purchases waiting for review stay visible without opening the menu.
                if (inboxCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.recurring_review_count, inboxCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text(stringResource(R.string.portfolio_tools_open), style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(4.dp))
                    AppIcon(R.drawable.ic_arrow_down, null, Modifier.size(20.dp))
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    fun pick(action: () -> Unit) {
                        expanded = false
                        action()
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.transactions)) },
                        onClick = { pick(onTransactions) },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (inboxCount > 0) {
                                    stringResource(R.string.recurring_plans_count, inboxCount)
                                } else {
                                    stringResource(R.string.recurring_plans)
                                },
                            )
                        },
                        onClick = { pick(onPlans) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tools_scenario)) },
                        onClick = { pick { onNavigate(Routes.SCENARIO) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tools_backtest)) },
                        onClick = { pick { onNavigate(Routes.BACKTEST) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tools_calendar)) },
                        onClick = { pick { onNavigate(Routes.CALENDAR) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tools_compare)) },
                        onClick = { pick { onNavigate(Routes.COMPARE) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tools_diversification)) },
                        onClick = { pick { onNavigate(Routes.DIVERSIFICATION) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.backup_title)) },
                        onClick = { pick(onBackup) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.share_snapshot)) },
                        onClick = { pick(onShareSnapshot) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: PortfolioAnalyticsSummary, mask: Boolean, unavailable: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The hero card keeps only the market value and today's move.
        SectionCard {
            if (unavailable) {
                CardTitle(stringResource(R.string.portfolio_value))
                Text(
                    stringResource(R.string.portfolio_ledger_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.portfolio_value),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            Privacy.money(summary.marketValue?.toDouble(), summary.currency, enabled = mask),
                            style = MaterialTheme.typography.headlineLarge,
                            maxLines = 1,
                        )
                    }
                    Text(summary.currency, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val dayUp = (summary.dailyChange?.signum() ?: 0) >= 0
                Text(
                    stringResource(R.string.portfolio_day_change) + " " +
                        Privacy.money(summary.dailyChange?.toDouble(), summary.currency, signed = true, enabled = mask),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (summary.dailyChange == null) MaterialTheme.colorScheme.onSurfaceVariant else trendColor(dayUp),
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (!summary.complete) {
                    if (summary.missingPrices.isNotEmpty()) {
                        Text(stringResource(R.string.portfolio_partial_prices), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                    }
                    if (summary.missingFx.isNotEmpty() || !summary.contributionsComplete) {
                        Text(stringResource(R.string.portfolio_partial_fx), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                    }
                }
                if (summary.containsEstimates) {
                    Text(stringResource(R.string.portfolio_partial_estimates), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                }
                if (summary.hasInconsistencies) {
                    Text(stringResource(R.string.portfolio_partial_inconsistent), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                }
                if (!summary.dailyChangeComplete) {
                    Text(stringResource(R.string.portfolio_partial_day_change), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                }
            }
        }
        if (!unavailable) {
            val totalReturn = PortfolioAnalytics.totalReturn(summary)
            val upColor = trendColor(true)
            val downColor = trendColor(false)
            fun gainColor(value: BigDecimal?): Color? = value?.let { if (it.signum() >= 0) upColor else downColor }
            val labelTotal = stringResource(R.string.total_return)
            val labelCost = stringResource(R.string.portfolio_invested)
            val labelNet = stringResource(R.string.portfolio_net_contributions)
            val labelRealized = stringResource(R.string.portfolio_realized)
            val labelUnrealized = stringResource(R.string.portfolio_unrealized)
            val labelDividends = stringResource(R.string.portfolio_dividends)
            val labelFees = stringResource(R.string.portfolio_fees)
            val stats = buildList {
                // Both cards always render: a missing figure shows its own dash instead of
                // removing the card and shifting the grid.
                add(SummaryStat(labelTotal, Privacy.money(totalReturn?.toDouble(), summary.currency, signed = true, enabled = mask), gainColor(totalReturn)))
                add(SummaryStat(labelCost, Privacy.money(summary.invested?.toDouble(), summary.currency, enabled = mask), termId = "cost_basis"))
                add(SummaryStat(labelNet, Privacy.money(summary.netContributions?.toDouble(), summary.currency, enabled = mask), termId = "net_contributions"))
                add(SummaryStat(labelRealized, Privacy.money(summary.realizedGain?.toDouble(), summary.currency, signed = true, enabled = mask), gainColor(summary.realizedGain), "realized_gain"))
                add(SummaryStat(labelUnrealized, Privacy.money(summary.unrealizedGain?.toDouble(), summary.currency, signed = true, enabled = mask), gainColor(summary.unrealizedGain), "unrealized_gain"))
                add(SummaryStat(labelDividends, Privacy.money(summary.dividends?.toDouble(), summary.currency, enabled = mask)))
                add(SummaryStat(labelFees, Privacy.money(summary.fees?.toDouble(), summary.currency, enabled = mask)))
            }
            // Each figure gets its own card, two equal columns per row with equal heights.
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                stats.chunked(2).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { stat -> SummaryStatCard(stat, Modifier.weight(1f).fillMaxHeight()) }
                        if (row.size < 2) Spacer(Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

private data class SummaryStat(
    val label: String,
    val value: String,
    val color: Color? = null,
    val termId: String? = null,
)

@Composable
private fun SummaryStatCard(stat: SummaryStat, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            // Every card gives its header the same height, so a row with an info button is not
            // taller than one without; the button's width is reserved before the label is laid out.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stat.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                    if (stat.termId != null) InfoTerm(stat.termId, Modifier.size(36.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stat.value,
                style = MaterialTheme.typography.bodyLarge,
                color = stat.color ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(min = 24.dp),
            )
        }
    }
}

/** Portfolio-wide value and daily-move alerts, each with its own switch and delete action. */
@Composable
private fun PortfolioAlertsCard(
    alerts: List<PriceAlert>,
    home: String,
    enabled: Boolean,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onEdit: (PriceAlert) -> Unit,
    onToggle: (Long, Boolean) -> Unit,
    onDelete: (PriceAlert) -> Unit,
) {
    val text3 = LocalPalette.current.text3
    SectionCard {
        CardTitle(stringResource(R.string.portfolio_alerts)) {
            if (canAdd) {
                TextButton(onClick = onAdd) {
                    AppIcon(R.drawable.ic_add, null, Modifier.size(18.dp), tint = LocalContentColor.current)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.add))
                }
            }
        }
        if (!enabled) {
            Text(
                stringResource(R.string.alerts_off_hint),
                style = MaterialTheme.typography.bodySmall,
                color = text3,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        if (alerts.isEmpty()) {
            Text(
                stringResource(R.string.portfolio_alerts_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        alerts.forEach { a ->
            RowDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { onEdit(a) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(portfolioAlertTitle(a, home), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        portfolioAlertStatus(a),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onDelete(a) }) {
                    AppIcon(R.drawable.ic_trash, stringResource(R.string.delete_alert), Modifier.size(20.dp), tint = text3)
                }
                Switch(checked = a.enabled, onCheckedChange = { onToggle(a.id, it) })
            }
        }
    }
}

/** The list label for a portfolio alert, using the home currency for value thresholds. */
@Composable
private fun portfolioAlertTitle(a: PriceAlert, home: String): String = when (a.kind) {
    AlertKind.PORTFOLIO_ABOVE -> stringResource(R.string.alert_portfolio_above_label, Fmt.money(a.value, home))
    AlertKind.PORTFOLIO_BELOW -> stringResource(R.string.alert_portfolio_below_label, Fmt.money(a.value, home))
    else -> stringResource(R.string.alert_portfolio_move_label, Fmt.number(a.value, if (a.value % 1.0 == 0.0) 0 else 1))
}

/**
 * The live state of a portfolio alert: a fired crossing waits to re-arm, and a daily move that
 * already fired today is not "armed" again until the next session.
 */
@Composable
private fun portfolioAlertStatus(a: PriceAlert): String = when {
    !a.enabled -> stringResource(R.string.alert_off)
    a.kind == AlertKind.PORTFOLIO_MOVE ->
        if (a.lastFiredDay != null && a.lastFiredDay == java.time.LocalDate.now().toString()) {
            stringResource(R.string.portfolio_alert_fired_today)
        } else {
            stringResource(R.string.alert_armed_daily)
        }
    a.armed -> stringResource(R.string.alert_armed_crossing)
    else -> stringResource(R.string.alert_fired_rearm_short)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllocationCard(
    allocation: AllocationResult,
    dimension: AllocationDimension,
    hasCountry: Boolean,
    onDimension: (AllocationDimension) -> Unit,
    mask: Boolean,
    home: String,
    unavailable: Boolean,
) {
    var selected by remember(allocation.dimension, allocation.slices) {
        mutableStateOf(allocation.slices.firstOrNull()?.key)
    }
    SectionCard {
        CardTitle(stringResource(R.string.portfolio_allocation)) { InfoTerm("allocation") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AllocationDimension.entries.filter { it != AllocationDimension.COUNTRY || hasCountry }.forEach { value ->
                FilterChip(
                    selected = value == dimension,
                    onClick = { onDimension(value) },
                    label = { Text(allocationDimensionLabel(value), style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (unavailable) {
            Text(
                stringResource(R.string.portfolio_ledger_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (allocation.total == null || allocation.slices.isEmpty()) {
            Text(
                stringResource(R.string.portfolio_allocation_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Donut(
                    allocation = allocation,
                    selected = selected,
                    onSelect = { selected = it },
                    mask = mask,
                    home = home,
                    modifier = Modifier.size(132.dp),
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    val slice = allocation.slices.firstOrNull { it.key == selected }
                    if (slice != null) {
                        Text(
                            sliceLabel(slice, allocation.dimension),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            Privacy.percent(slice.percent.toDouble(), signed = false, enabled = mask),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            Privacy.money(slice.value.toDouble(), home, enabled = mask),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (slice.key == PortfolioAnalytics.OTHER_KEY && slice.symbols.isNotEmpty()) {
                            Text(
                                slice.symbols.joinToString(", ") { displaySymbol(it) },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Column(Modifier.padding(top = 8.dp)) {
                allocation.slices.forEach { slice ->
                    LegendRow(
                        slice = slice,
                        dimension = allocation.dimension,
                        mask = mask,
                        home = home,
                        selected = slice.key == selected,
                        onClick = { selected = slice.key },
                    )
                }
            }
            if (allocation.missingSymbols.isNotEmpty()) {
                Text(
                    stringResource(R.string.portfolio_partial_prices),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalPalette.current.text3,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun Donut(
    allocation: AllocationResult,
    selected: String?,
    onSelect: (String) -> Unit,
    mask: Boolean,
    home: String,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.portfolio_allocation)
    val total = allocation.total?.toDouble() ?: return
    val slices = allocation.slices
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = description }
                .pointerInput(allocation.dimension, slices) {
                    detectTapGestures { point ->
                        val radius = min(size.width, size.height) / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val dx = point.x - center.x
                        val dy = point.y - center.y
                        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                        if (distance < radius * 0.3f || distance > radius) return@detectTapGestures
                        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                        if (angle < 0f) angle += 360f
                        var start = 0f
                        for (slice in slices) {
                            val sweep = (slice.percent.toDouble() / 100.0 * 360.0).toFloat()
                            if (angle >= start && angle < start + sweep) {
                                onSelect(slice.key)
                                return@detectTapGestures
                            }
                            start += sweep
                        }
                    }
                },
        ) {
            val radius = min(size.width, size.height) / 2f
            val stroke = radius * 0.26f
            var start = -90f
            slices.forEach { slice ->
                val sweep = (slice.percent.toDouble() / 100.0 * 360.0).toFloat()
                drawArc(
                    color = SliceColors[slice.colorIndex % SliceColors.size].copy(alpha = if (selected == null || slice.key == selected) 1f else 0.35f),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    // Inset by half the widest stroke so the ring stays inside the canvas.
                    topLeft = Offset(size.width / 2f - radius + stroke * 0.56f, size.height / 2f - radius + stroke * 0.56f),
                    size = androidx.compose.ui.geometry.Size((radius - stroke * 0.56f) * 2f, (radius - stroke * 0.56f) * 2f),
                    style = Stroke(width = if (slice.key == selected) stroke * 1.12f else stroke, cap = StrokeCap.Butt),
                )
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                Privacy.money(total, home, enabled = mask),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(76.dp),
            )
            Text(
                stringResource(R.string.portfolio_value),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LegendRow(
    slice: AllocationSlice,
    dimension: AllocationDimension,
    mask: Boolean,
    home: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(SliceColors[slice.colorIndex % SliceColors.size]))
        Spacer(Modifier.width(8.dp))
        Text(
            sliceLabel(slice, dimension),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            Privacy.percent(slice.percent.toDouble(), signed = false, enabled = mask),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            Privacy.money(slice.value.toDouble(), home, enabled = mask),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(88.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReturnCards(
    load: HistoryLoad,
    range: ChartRange,
    onRange: (ChartRange) -> Unit,
    mask: Boolean,
) {
    val performance = (load as? HistoryLoad.Ready)?.history?.performance ?: PortfolioPerformance()
    val status = when (load) {
        HistoryLoad.Loading -> R.string.portfolio_return_loading
        HistoryLoad.Failed -> R.string.portfolio_return_load_failed
        else -> null
    }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ChartRange.M1 to R.string.portfolio_chip_1m,
                ChartRange.M3 to R.string.portfolio_chip_3m,
                ChartRange.YTD to R.string.portfolio_chip_ytd,
                ChartRange.Y1 to R.string.portfolio_chip_1y,
                ChartRange.MAX to R.string.portfolio_chip_all,
            ).forEach { (value, label) ->
                FilterChip(
                    selected = value == range,
                    onClick = { onRange(value) },
                    label = { Text(stringResource(label), style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReturnStat(
                R.string.portfolio_twr, "time_weighted_return", performance.twr?.toDouble(),
                status ?: returnIssueLabel(performance.twrIssue), mask, Modifier.weight(1f),
            )
            ReturnStat(
                R.string.portfolio_xirr, "money_weighted_return", performance.xirr,
                status ?: returnIssueLabel(performance.xirrIssue), mask, Modifier.weight(1f),
            )
        }
        val from = performance.from
        val to = performance.to
        if (performance.shortened && from != null && to != null && (performance.twr != null || performance.xirr != null)) {
            val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            Text(
                stringResource(R.string.portfolio_return_partial_period, from.format(formatter), to.format(formatter)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

private fun returnIssueLabel(issue: PortfolioReturnIssue?): Int = when (issue) {
    PortfolioReturnIssue.NOT_ENOUGH_HISTORY -> R.string.portfolio_return_insufficient_history
    PortfolioReturnIssue.MISSING_CASH_FLOWS -> R.string.portfolio_return_missing_flows
    PortfolioReturnIssue.NO_RETURN, null -> R.string.portfolio_return_no_solution
}

@Composable
private fun ReturnStat(label: Int, term: String, value: Double?, reason: Int, mask: Boolean, modifier: Modifier) {
    val percent = value?.times(100)?.takeIf(Double::isFinite)
    SectionCard(modifier) {
        CardTitle(stringResource(label)) { InfoTerm(term) }
        Text(
            Privacy.masked(
                mask,
                percent?.let { Fmt.percent(it) }
                    ?: stringResource(R.string.portfolio_return_unavailable),
            ),
            style = MaterialTheme.typography.titleMedium,
        )
        if (percent == null) {
            Text(
                stringResource(reason),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PerformanceCard(
    load: HistoryLoad,
    mask: Boolean,
    home: String,
    unavailable: Boolean,
    benchmark: String?,
    onBenchmark: (String?) -> Unit,
    comparison: PortfolioComparison?,
    comparisonFinished: Boolean,
) {
    SectionCard {
        CardTitle(stringResource(R.string.portfolio_performance))
        if (!unavailable) BenchmarkPicker(benchmark, onBenchmark)
        if (unavailable) {
            Text(
                stringResource(R.string.portfolio_ledger_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else when (load) {
            HistoryLoad.Loading -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            HistoryLoad.Empty -> Text(
                stringResource(R.string.portfolio_history_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            HistoryLoad.Failed -> Text(
                stringResource(R.string.chart_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            is HistoryLoad.Ready -> {
                HistoryChart(load.history, mask, home, benchmark, comparison)
                if (benchmark != null && comparison == null) {
                    Text(
                        stringResource(if (comparisonFinished) R.string.portfolio_benchmark_unavailable else R.string.portfolio_benchmark_loading),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalPalette.current.text3,
                    )
                }
                if (load.history.partial) {
                    Text(
                        stringResource(R.string.portfolio_history_partial),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalPalette.current.text3,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryChart(
    history: PortfolioHistory,
    mask: Boolean,
    home: String,
    benchmark: String?,
    comparison: PortfolioComparison?,
) {
    if (history.points.size < 2) return
    val valueColor = LocalPalette.current.upLine
    val overlayColor = if (comparison == null) LocalPalette.current.text3 else MaterialTheme.colorScheme.tertiary
    val values = comparison?.portfolio ?: history.points.map { it.marketValue?.toDouble()?.takeIf(Double::isFinite) }
    val overlay = comparison?.benchmark ?: aligned(history.points.map { it.contributions?.toDouble()?.takeIf(Double::isFinite) })
    val all = (values + overlay).filterNotNull()
    if (all.isEmpty()) return
    var min = all.minOrNull() ?: return
    var max = all.maxOrNull() ?: return
    if (max - min < 1e-9) {
        max += 1.0
        min -= 1.0
    }
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (comparison == null) {
            LegendDot(valueColor, stringResource(R.string.portfolio_value), mask, moneyOf(values.lastOrNull(), home))
            LegendDot(overlayColor, stringResource(R.string.portfolio_net_contributions), mask, moneyOf(overlay.lastOrNull(), home))
        } else {
            LegendDot(valueColor, stringResource(R.string.portfolio_value_change), mask, Fmt.percent(values.lastOrNull()))
            LegendDot(overlayColor, benchmark.orEmpty(), false, Fmt.percent(overlay.lastOrNull()))
        }
    }
    Canvas(Modifier.fillMaxWidth().height(150.dp).padding(top = 8.dp)) {
        fun x(i: Int): Float = size.width * i / (history.points.size - 1).coerceAtLeast(1)
        fun y(v: Double): Float = (size.height * (1 - (v - min) / (max - min))).toFloat()
        fun line(series: List<Double?>, color: Color, dashed: Boolean) {
            val path = Path()
            var started = false
            series.forEachIndexed { index, value ->
                if (value == null) {
                    // A gap is unknown data, not a value: break the line instead of bridging it.
                    started = false
                    return@forEachIndexed
                }
                if (!started) {
                    path.moveTo(x(index), y(value))
                    started = true
                } else path.lineTo(x(index), y(value))
            }
            if (started) {
                drawPath(
                    path,
                    color,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null,
                    ),
                )
            }
        }
        line(overlay, overlayColor, dashed = true)
        line(values, valueColor, dashed = false)
    }
}

@Composable
private fun LegendDot(color: Color, label: String, mask: Boolean, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(Privacy.masked(mask, value), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
    }
}

private fun aligned(values: List<Double?>): List<Double?> {
    var last: Double? = null
    return values.map { value ->
        if (value != null) last = value
        last
    }
}

private fun moneyOf(value: Double?, home: String): String = Fmt.money(value, home)

@Composable
private fun HoldingRow(
    holding: HoldingAnalytics,
    mask: Boolean,
    home: String,
    onClick: () -> Unit,
    onActions: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(displaySymbol(holding.symbol), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(
                        Privacy.quantity(holding.quantity.toDouble(), mask) + " · " +
                            Privacy.money(holding.averageCost?.toDouble(), holding.currency, enabled = mask),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        Privacy.money(holding.marketValue?.toDouble(), home, enabled = mask),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                    )
                    val gain = holding.unrealized
                    val percent = returnPercent(gain, holding.costBasis)
                    val text = if (gain == null) Fmt.UNAVAILABLE else
                        Privacy.money(gain.toDouble(), home, signed = true, enabled = mask) +
                            " (" + Privacy.percent(percent?.toDouble(), enabled = mask) + ")"
                    Text(
                        text,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            gain == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            gain.signum() >= 0 -> trendColor(true)
                            else -> trendColor(false)
                        },
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onActions) {
                    AppIcon(R.drawable.ic_more_vert, stringResource(R.string.portfolio_position_actions))
                }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.portfolio_allocation_percent) + " " +
                            Privacy.percent(holding.allocationPercent?.toDouble(), signed = false, enabled = mask),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    InfoTerm("allocation")
                }
                if (holding.containsEstimates) {
                    Text(stringResource(R.string.position_estimated), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                    InfoTerm("estimate")
                }
                if (holding.hasInconsistency) {
                    Text(stringResource(R.string.position_needs_review), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3)
                }
            }
        }
    }
}

/** What can be done with one holding: edit its position, close it, or open its transactions. */
@Composable
private fun HoldingActionsSheet(
    holding: HoldingAnalytics,
    dripEnabled: Boolean,
    onDrip: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTransactions: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Text(displaySymbol(holding.symbol), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.portfolio_position_actions),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        // Dividend reinvestment: a recorded dividend also buys the shares its cash would buy.
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.reinvest_dividends), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.reinvest_dividends_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.Switch(checked = dripEnabled, onCheckedChange = onDrip)
        }
        SheetAction(stringResource(R.string.edit_position), onClick = onEdit)
        SheetAction(stringResource(R.string.delete_position), color = MaterialTheme.colorScheme.error, onClick = onDelete)
        SheetAction(stringResource(R.string.transactions), onClick = onTransactions)
    }
}

@Composable
private fun SheetAction(label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

/**
 * Shares and average cost for an existing holding, prefilled and validated like the detail
 * screen's HoldingSheet without needing a loaded quote.
 */
@Composable
private fun PortfolioHoldingSheet(
    holding: HoldingAnalytics,
    onSave: (HoldingInput) -> Unit,
    onDismiss: () -> Unit,
) {
    val localeTag = rememberSaveable(holding.symbol) { Locale.getDefault().toLanguageTag() }
    val locale = Locale.forLanguageTag(localeTag)
    val initialShares = rememberSaveable(holding.symbol) { Fmt.plainDecimal(holding.quantity, locale) }
    val initialCost = rememberSaveable(holding.symbol) {
        holding.averageCost?.let { Fmt.plainDecimal(it, locale) }.orEmpty()
    }
    var shares by rememberSaveable(holding.symbol) { mutableStateOf(initialShares) }
    var cost by rememberSaveable(holding.symbol) { mutableStateOf(initialCost) }
    val sharesValue = Fmt.parseDecimal(shares, locale)?.takeIf { it.signum() > 0 && it.toDouble().isFinite() }
    val costValue = Fmt.parseDecimal(cost, locale)?.takeIf { it.signum() >= 0 && it.toDouble().isFinite() }
    val isCrypto = holding.assetType == "CRYPTOCURRENCY"

    Column(Modifier.fillMaxWidth().imePadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Text(stringResource(R.string.edit_position), style = MaterialTheme.typography.headlineSmall)
        Text(
            displaySymbol(holding.symbol),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
        )
        OutlinedTextField(
            value = shares,
            onValueChange = { shares = it },
            label = { Text(stringResource(R.string.field_shares)) },
            isError = shares.isNotBlank() && sharesValue == null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = cost,
            onValueChange = { cost = it },
            label = { Text(stringResource(if (isCrypto) R.string.field_avg_cost_coin else R.string.field_avg_cost)) },
            suffix = { Text(holding.currency) },
            isError = cost.isNotBlank() && costValue == null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = {
                    val quantity = sharesValue
                    val averageCost = costValue
                    if (quantity != null && averageCost != null) {
                        val originalQuantity = Fmt.parseDecimal(initialShares, locale)
                        val originalCost = Fmt.parseDecimal(initialCost, locale)
                        if (originalQuantity?.compareTo(quantity) == 0 && originalCost?.compareTo(averageCost) == 0) {
                            onDismiss()
                        } else {
                            onSave(HoldingInput(quantity, averageCost, holding.currency))
                        }
                    }
                },
                enabled = sharesValue != null && costValue != null,
                modifier = Modifier.padding(start = 8.dp),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

private fun returnPercent(gain: BigDecimal?, cost: BigDecimal?): BigDecimal? {
    if (gain == null || cost == null || cost.signum() <= 0) return null
    return gain.multiply(BigDecimal.valueOf(100)).divide(cost, 4, RoundingMode.HALF_UP)
}

@Composable
private fun ActivityRow(trade: Transaction, mask: Boolean) {
    val context = LocalContext.current
    val currency = trade.currency
    val quantity = trade.quantity?.let { Fmt.quantity(it.toDouble()) } ?: Fmt.UNAVAILABLE
    val price = trade.unitPrice?.let { Fmt.price(it.toDouble(), currency) } ?: Fmt.UNAVAILABLE
    val date = remember(trade.tradeTime) {
        DateUtils.formatDateTime(
            context, trade.tradeTime,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                context.getString(transactionTypeLabel(trade.type)) + " · " + displaySymbol(trade.symbol),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                context.getString(
                    R.string.portfolio_tx_status,
                    context.getString(transactionStatusLabel(trade.status)),
                    context.getString(transactionSourceLabel(trade.source)),
                ) + " · " + date,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            context.getString(
                R.string.portfolio_tx_meta,
                Privacy.masked(mask, quantity),
                Privacy.masked(mask, price),
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun allocationDimensionLabel(dimension: AllocationDimension): String = stringResource(
    when (dimension) {
        AllocationDimension.ASSET -> R.string.portfolio_dimension_asset
        AllocationDimension.CURRENCY -> R.string.portfolio_dimension_currency
        AllocationDimension.ASSET_TYPE -> R.string.portfolio_dimension_type
        AllocationDimension.EXCHANGE -> R.string.portfolio_dimension_exchange
        AllocationDimension.SECTOR -> R.string.portfolio_dimension_sector
        AllocationDimension.COUNTRY -> R.string.portfolio_dimension_country
    }
)

@Composable
private fun sliceLabel(slice: AllocationSlice, dimension: AllocationDimension): String = when {
    slice.key == PortfolioAnalytics.OTHER_KEY -> stringResource(R.string.portfolio_other)
    slice.key == PortfolioAnalytics.UNKNOWN_KEY -> stringResource(R.string.portfolio_unknown)
    dimension == AllocationDimension.ASSET -> displaySymbol(slice.key)
    dimension == AllocationDimension.ASSET_TYPE -> stringResource(assetTypeLabel(slice.key))
    else -> slice.key
}

private fun assetTypeLabel(type: String): Int = when (type) {
    "EQUITY" -> R.string.type_stock
    "ETF" -> R.string.type_etf
    "INDEX" -> R.string.type_index
    "CRYPTOCURRENCY" -> R.string.type_crypto
    "CURRENCY" -> R.string.type_currency
    "FUTURE" -> R.string.type_future
    "MUTUALFUND" -> R.string.type_fund
    else -> R.string.portfolio_unknown
}

private fun transactionTypeLabel(type: TransactionType): Int = when (type) {
    TransactionType.BUY -> R.string.tx_buy
    TransactionType.SELL -> R.string.tx_sell
    TransactionType.DIVIDEND -> R.string.tx_dividend
    TransactionType.FEE -> R.string.tx_fee
    TransactionType.SPLIT -> R.string.tx_split
    TransactionType.OPENING_BALANCE -> R.string.tx_opening
    TransactionType.CORRECTION -> R.string.tx_correction
    TransactionType.POSITION_ADJUSTMENT -> R.string.tx_adjustment
}

private fun transactionStatusLabel(status: TransactionStatus): Int = when (status) {
    TransactionStatus.CONFIRMED -> R.string.tx_status_confirmed
    TransactionStatus.ESTIMATED -> R.string.tx_status_estimated
    TransactionStatus.PENDING -> R.string.tx_status_pending
    TransactionStatus.SKIPPED -> R.string.tx_status_skipped
}

private fun transactionSourceLabel(source: TransactionSource): Int = when (source) {
    TransactionSource.MANUAL -> R.string.tx_source_manual
    TransactionSource.ESTIMATED -> R.string.tx_source_estimated
    TransactionSource.IMPORTED -> R.string.tx_source_imported
    TransactionSource.MIGRATED -> R.string.tx_source_migrated
    TransactionSource.DRIP -> R.string.tx_source_drip
}
