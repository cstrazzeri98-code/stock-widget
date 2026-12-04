package io.github.sebytzr16.stockwidget.ui.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.DeepLinks
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioAnalyticsSummary
import io.github.sebytzr16.stockwidget.core.portfolio.Rebalance
import io.github.sebytzr16.stockwidget.ui.components.CardTitle
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

@Composable
internal fun BenchmarkPicker(symbol: String?, onSelect: (String?) -> Unit) {
    val presets = mapOf(
        "^GSPC" to R.string.portfolio_benchmark_sp500,
        "^GSPTSE" to R.string.portfolio_benchmark_tsx,
        "^IXIC" to R.string.portfolio_benchmark_nasdaq,
    )
    var menu by remember { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf(false) }
    val name = presets[symbol]?.let { stringResource(it) } ?: symbol ?: stringResource(R.string.chart_grid_none)
    Box {
        TextButton(onClick = { menu = true }) {
            Text(stringResource(R.string.portfolio_benchmark_selection, name))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.chart_grid_none)) }, onClick = {
                onSelect(null)
                menu = false
            })
            presets.forEach { (ticker, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                    onSelect(ticker)
                    menu = false
                })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.portfolio_benchmark_custom)) }, onClick = {
                custom = true
                menu = false
            })
        }
    }
    if (custom) {
        var input by rememberSaveable { mutableStateOf(symbol?.takeUnless { it in presets }.orEmpty()) }
        val ticker = input.trim().uppercase(Locale.ROOT)
        val valid = DeepLinks.isValidSymbol(ticker)
        AlertDialog(
            onDismissRequest = { custom = false },
            title = { Text(stringResource(R.string.portfolio_benchmark_custom)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.portfolio_benchmark_symbol)) },
                    isError = input.isNotBlank() && !valid,
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    onSelect(ticker)
                    custom = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { custom = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun RebalanceCard(
    summary: PortfolioAnalyticsSummary,
    targets: Map<String, BigDecimal>,
    mask: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onTarget: (String, BigDecimal?) -> Unit,
) {
    var contribution by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    SectionCard {
        CardTitle(stringResource(R.string.portfolio_rebalance)) {
            TextButton(onClick = onToggle) {
                Text(stringResource(if (expanded) R.string.portfolio_rebalance_hide else R.string.portfolio_rebalance_open))
            }
        }
        if (expanded) {
            val home = summary.currency
            val decimals = if (home in Currencies.ZERO_DECIMALS) 0 else 2
            val amount = Fmt.parseDecimal(contribution)?.takeIf { it.toDouble().isFinite() }
                ?.setScale(decimals, RoundingMode.DOWN)
            val activeTargets = targets.filterKeys { symbol -> summary.holdings.any { it.symbol == symbol } }
            val overallocated = activeTargets.values.fold(BigDecimal.ZERO, BigDecimal::add) > Rebalance.fullAllocation
            val values = summary.holdings.mapNotNull { holding -> holding.marketValue?.let { holding.symbol to it } }.toMap()
            val priced = values.size == summary.holdings.size &&
                values.values.all { it.signum() >= 0 }
            val budget = amount?.takeIf { priced && !overallocated && activeTargets.isNotEmpty() }
            val buys = remember(values, activeTargets, budget, decimals) {
                budget?.let { Rebalance.buys(values, activeTargets, it, decimals) }.orEmpty()
            }
            Text(stringResource(R.string.portfolio_rebalance_description), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = contribution,
                onValueChange = { contribution = it },
                label = { Text(stringResource(R.string.portfolio_rebalance_contribution, home)) },
                isError = contribution.isNotBlank() && amount == null,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            if (overallocated) {
                Text(stringResource(R.string.portfolio_rebalance_overallocated), color = MaterialTheme.colorScheme.error)
            }
            if (!priced) Text(stringResource(R.string.portfolio_rebalance_missing_values))
            for (holding in summary.holdings) {
                val target = activeTargets[holding.symbol]
                val current = holding.allocationPercent?.takeIf { priced }
                val drift = if (current == null || target == null) null else current - target
                val driftLabel = if (drift == null) Fmt.UNAVAILABLE else stringResource(
                    R.string.portfolio_rebalance_points, Fmt.percent(drift.toDouble()).removeSuffix("%"),
                )
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(displaySymbol(holding.symbol), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(
                                R.string.portfolio_rebalance_weights,
                                Privacy.masked(mask, Fmt.percentValue(current?.toDouble())),
                                Privacy.masked(mask, Fmt.percentValue(target?.toDouble())),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            stringResource(R.string.portfolio_rebalance_drift, Privacy.masked(mask, driftLabel)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (budget != null) {
                            Text(
                                stringResource(R.string.portfolio_rebalance_buy, Privacy.masked(mask,
                                    Fmt.moneyExact(buys[holding.symbol] ?: BigDecimal.ZERO, home))),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    TextButton(onClick = { editing = holding.symbol }) {
                        Text(stringResource(R.string.portfolio_rebalance_edit))
                    }
                }
            }
            if (budget != null) {
                val remainder = budget - buys.values.fold(BigDecimal.ZERO, BigDecimal::add)
                Text(stringResource(R.string.portfolio_rebalance_unspent, Privacy.masked(mask, Fmt.moneyExact(remainder, home))))
            }
        }
    }
    val symbol = editing
    if (symbol != null) {
        var input by rememberSaveable(symbol) { mutableStateOf(targets[symbol]?.let { Fmt.plainDecimal(it) }.orEmpty()) }
        val target = Fmt.parseDecimal(input)?.takeIf(Rebalance::isTarget)
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.portfolio_rebalance_target_title, displaySymbol(symbol))) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.portfolio_rebalance_target_label)) },
                    supportingText = { Text(stringResource(R.string.portfolio_rebalance_target_hint)) },
                    singleLine = true,
                    isError = input.isNotBlank() && target == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            },
            confirmButton = {
                TextButton(enabled = input.isBlank() || target != null, onClick = {
                    onTarget(symbol, target)
                    editing = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
