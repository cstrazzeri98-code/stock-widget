package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.tools.DividendHistory
import io.github.sebytzr16.stockwidget.core.tools.IncomeCalendar
import io.github.sebytzr16.stockwidget.core.tools.PlanEntry
import io.github.sebytzr16.stockwidget.core.tools.UpcomingDividend
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * Dividend estimates and provisional plan dates on a month grid. Income is projected from
 * the trailing twelve months of dividends and today's share count; every amount is labelled
 * as an estimate and converted with today's FX rate.
 */
@Composable
fun CalendarScreen(vm: AppViewModel, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val home = user.settings.homeCurrency
    val shares = remember(user.holdings) {
        user.holdings.mapNotNull { (symbol, holding) ->
            val quantity = holding.quantityExact ?: BigDecimal.valueOf(holding.shares)
            quantity.takeIf { it.signum() > 0 }?.let { symbol to it }
        }.toMap()
    }
    val symbols = remember(shares, market.quotes, market.events) {
        shares.keys
            .filter { market.quotes.containsKey(it) || market.events.containsKey(it) }
            .sorted()
            .take(MAX_EVENTS_PER_OPEN)
    }
    var histories by remember { mutableStateOf<Map<String, DividendHistory>>(emptyMap()) }
    var loading by remember { mutableStateOf(symbols.isNotEmpty()) }

    LaunchedEffect(symbols) {
        if (symbols.isEmpty()) {
            histories = emptyMap()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val loaded = LinkedHashMap<String, DividendHistory>()
        for (symbol in symbols) {
            val snapshot = try {
                vm.data.events(symbol)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (snapshot != null) loaded[symbol] = DividendHistory(symbol, snapshot.currency, snapshot.dividends)
        }
        histories = loaded
        loading = false
    }

    val today = remember { LocalDate.now() }
    val projection = remember(histories, shares, home, market.fx) {
        IncomeCalendar.project(histories, shares, home, market.fx, today)
    }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    val month = remember(monthOffset) { YearMonth.now().plusMonths(monthOffset.toLong()) }
    val upcoming = remember(histories, shares, home, market.fx, month) {
        IncomeCalendar.upcoming(histories, shares, home, market.fx, month.atDay(1), 1)
    }
    val plans = remember(vm, month) { vm.data.ledgerSnapshot()?.plans.orEmpty() }
    val planEntries = remember(plans, month) {
        IncomeCalendar.planEntries(plans, month.atDay(1), month.atEndOfMonth())
    }

    ToolsScaffold(stringResource(R.string.tools_calendar), onBack) { padding ->
        ToolsPage(padding) {
            if (symbols.isEmpty()) {
                ToolsMessage(stringResource(R.string.calendar_no_holdings))
            }

            GroupLabel(stringResource(R.string.calendar_income))
            SectionCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.calendar_annual),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(Fmt.money(projection.annualTotal?.toDouble(), home), style = MaterialTheme.typography.titleMedium)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.calendar_monthly),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(Fmt.money(projection.monthlyTotal?.toDouble(), home), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text(
                    stringResource(R.string.calendar_estimated),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalPalette.current.text3,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (!projection.complete && projection.missingFx.isNotEmpty()) {
                    Text(
                        stringResource(R.string.calendar_missing_fx, projection.missingFx.joinToString(", ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalPalette.current.text3,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (!loading && projection.missingHistory.isNotEmpty()) {
                    Text(
                        stringResource(R.string.calendar_missing_history, projection.missingHistory.joinToString(", ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalPalette.current.text3,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                projection.lines.forEach { line ->
                    RowDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(line.symbol, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.calendar_line_detail, line.samples, Fmt.quantity(line.shares.toDouble())),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            Fmt.money(line.annual?.toDouble(), home),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Text(
                    stringResource(R.string.calendar_fx_note, home),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalPalette.current.text3,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (loading) {
                    ToolsMessage(stringResource(R.string.loading))
                }
            }

            GroupLabel(stringResource(R.string.calendar_month))
            SectionCard {
                MonthHeader(month, onPrev = { monthOffset-- }, onNext = { monthOffset++ })
                MonthGrid(
                    month = month,
                    dividends = upcoming,
                    plans = planEntries,
                    home = home,
                )
            }

            GroupLabel(stringResource(R.string.calendar_entries))
            SectionCard {
                if (upcoming.isEmpty() && planEntries.isEmpty()) {
                    ToolsMessage(stringResource(R.string.calendar_month_empty))
                }
                upcoming.forEach { entry ->
                    DividendRow(entry)
                    RowDivider()
                }
                planEntries.forEach { entry ->
                    PlanRow(entry)
                    RowDivider()
                }
            }

            ToolsFootnote(stringResource(R.string.calendar_disclaimer))
        }
    }
}

@Composable
private fun MonthHeader(month: YearMonth, onPrev: () -> Unit, onNext: () -> Unit) {
    val title = remember(month) {
        month.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev) {
            AppIcon(R.drawable.ic_back, stringResource(R.string.calendar_prev))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext) {
            AppIcon(R.drawable.ic_back, stringResource(R.string.calendar_next), Modifier.rotate(180f))
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    dividends: List<UpcomingDividend>,
    plans: List<PlanEntry>,
    home: String,
) {
    val today = remember { LocalDate.now() }
    val cells = remember(month) { IncomeCalendar.monthGrid(month) }
    val dividendDays = remember(dividends) { dividends.map { it.date.dayOfMonth }.toSet() }
    val planDays = remember(plans) { plans.map { it.date.dayOfMonth }.toSet() }
    val accent = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val todayColor = MaterialTheme.colorScheme.surfaceVariant
    val weekdays = remember {
        (0..6).map { i ->
            DayOfWeek.of(if (i == 0) 7 else i).getDisplayName(TextStyle.NARROW, Locale.getDefault())
        }
    }

    Row(Modifier.fillMaxWidth()) {
        weekdays.forEach { label ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
        }
    }
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            week.forEach { day ->
                val isToday = day == today
                Column(
                    Modifier.weight(1f).aspectRatio(1f).padding(2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isToday) todayColor else MaterialTheme.colorScheme.surfaceContainer),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        day?.dayOfMonth?.toString().orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isToday) accent else MaterialTheme.colorScheme.onSurface,
                    )
                    if (day != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 2.dp)) {
                            if (day.dayOfMonth in dividendDays) Dot(accent)
                            if (day.dayOfMonth in planDays) Dot(secondary)
                        }
                    }
                }
            }
        }
    }
    Text(
        stringResource(R.string.calendar_legend, home),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(6.dp).clip(CircleShape).background(color))
}

@Composable
private fun DividendRow(entry: UpcomingDividend) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.calendar_dividend_row, entry.symbol, entry.date.toString()),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.calendar_estimated),
                style = MaterialTheme.typography.labelSmall,
                color = LocalPalette.current.text3,
            )
        }
        Text(
            Fmt.money(entry.amount?.toDouble(), entry.currency),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun PlanRow(entry: PlanEntry) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.calendar_plan_row, entry.symbol, entry.date.toString()),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.calendar_provisional),
                style = MaterialTheme.typography.labelSmall,
                color = LocalPalette.current.text3,
            )
        }
        Text(
            Fmt.money(entry.amount?.toDouble(), entry.currency),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Bound the events requests one calendar open may start, so a 429 cannot stall the app. */
private const val MAX_EVENTS_PER_OPEN = 12
