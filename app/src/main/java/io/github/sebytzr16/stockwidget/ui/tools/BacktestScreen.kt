package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.tools.BacktestDca
import io.github.sebytzr16.stockwidget.core.tools.DcaCadence
import io.github.sebytzr16.stockwidget.core.tools.DcaInput
import io.github.sebytzr16.stockwidget.core.tools.DcaResult
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.components.Segmented
import io.github.sebytzr16.stockwidget.ui.components.ValueRow
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

/**
 * Historical recurring-investment simulator over Yahoo's five-year weekly closes. The data
 * source and the dividend caveat are stated on screen; nothing here is a forecast.
 */
@Composable
fun BacktestScreen(vm: AppViewModel, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val home = user.settings.homeCurrency
    val sourceSymbols = remember(user.items, user.holdings) {
        (user.items.map { it.symbol } + user.holdings.keys).distinct()
    }
    val candidates = remember(sourceSymbols, market.quotes, home) {
        BacktestDca.sameCurrencySymbols(
            symbols = sourceSymbols,
            currencyOf = market.quotes.mapValues { it.value.currency },
            home = home,
        )
    }
    var symbol by rememberSaveable { mutableStateOf(candidates.firstOrNull().orEmpty()) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var amount by rememberSaveable { mutableStateOf(100.0) }
    var cadence by rememberSaveable { mutableStateOf(DcaCadence.MONTHLY) }
    var startYears by rememberSaveable { mutableIntStateOf(3) }
    var series by remember { mutableStateOf<List<PricePoint>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(candidates) {
        if (symbol !in candidates) symbol = candidates.firstOrNull().orEmpty()
    }

    LaunchedEffect(symbol) {
        if (symbol.isBlank()) {
            series = emptyList()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        series = try {
            vm.data.range(symbol, ChartRange.Y5)?.points.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            emptyList()
        }
        loading = false
    }

    val startDate = remember(startYears) { LocalDate.now().minusYears(startYears.toLong()) }
    val result = remember(series, amount, cadence, startDate) {
        if (series.isEmpty() || amount <= 0.0) null
        else BacktestDca.run(
            DcaInput(
                amount = BigDecimal.valueOf(amount),
                cadence = cadence,
                startDate = startDate,
                series = series,
                dividendAdjusted = false,
            ),
        )
    }

    ToolsScaffold(stringResource(R.string.tools_backtest), onBack) { padding ->
        ToolsPage(padding) {
            GroupLabel(stringResource(R.string.backtest_setup))
            SectionCard {
                ValueRow(
                    title = stringResource(R.string.backtest_symbol),
                    subtitle = null,
                    value = symbol.ifBlank { null },
                    onClick = { picker = true },
                )
                if (candidates.isEmpty()) {
                    ToolsMessage(
                        if (sourceSymbols.isEmpty()) {
                            stringResource(R.string.backtest_no_symbols)
                        } else {
                            stringResource(R.string.backtest_no_matching_currency, home)
                        },
                    )
                } else {
                    Text(
                        stringResource(R.string.backtest_currency_note, home),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                NumberField(
                    label = stringResource(R.string.backtest_amount),
                    initial = Fmt.plain(amount),
                    modifier = Modifier.padding(top = 8.dp),
                ) { amount = it }
                Text(
                    stringResource(R.string.backtest_cadence),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                )
                Segmented(
                    options = listOf(
                        DcaCadence.WEEKLY to stringResource(R.string.backtest_weekly),
                        DcaCadence.MONTHLY to stringResource(R.string.backtest_monthly),
                    ),
                    selected = cadence,
                    onSelect = { cadence = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                SliderRow(
                    title = stringResource(R.string.backtest_start),
                    value = startYears.toDouble(),
                    range = 1.0..5.0,
                    display = stringResource(R.string.backtest_years_ago, startYears),
                ) { startYears = it.toInt().coerceIn(1, 5) }
            }

            GroupLabel(stringResource(R.string.backtest_result))
            when {
                loading -> ToolsMessage(stringResource(R.string.loading))
                failed -> ToolsMessage(stringResource(R.string.tools_load_failed))
                result == null -> ToolsMessage(stringResource(R.string.backtest_empty))
                result.empty -> ToolsMessage(stringResource(R.string.backtest_no_purchases))
                else -> ResultCard(result, home)
            }

            ToolsFootnote(stringResource(R.string.backtest_source))
        }
    }

    if (picker) {
        AlertDialog(
            onDismissRequest = { picker = false },
            title = { Text(stringResource(R.string.backtest_symbol)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(candidates, key = { it }) { candidate ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                symbol = candidate
                                picker = false
                            }.padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(candidate, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { picker = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun ResultCard(result: DcaResult, home: String) {
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.backtest_invested),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Fmt.money(result.invested.toDouble(), home), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.backtest_value),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Fmt.money(result.value?.toDouble(), home), style = MaterialTheme.typography.titleMedium)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.backtest_gain),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        Fmt.money(result.gain?.toDouble(), home, signed = true),
                        style = MaterialTheme.typography.bodyLarge,
                        color = trendColor((result.gain ?: BigDecimal.ZERO).signum() >= 0),
                    )
                    Text(
                        Fmt.percent(result.returnPercent),
                        style = MaterialTheme.typography.bodyLarge,
                        color = trendColor((result.gain ?: BigDecimal.ZERO).signum() >= 0),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.backtest_shares),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Fmt.plainDecimal(result.shares), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text(
            stringResource(
                R.string.backtest_purchases,
                result.purchases.size,
                result.purchases.firstOrNull()?.traded?.toString().orEmpty(),
                result.lastDate?.toString().orEmpty(),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
