package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.tools.CompareSeries
import io.github.sebytzr16.stockwidget.core.tools.NormalizedSeries
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.components.Segmented
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Up to four instruments side by side: normalized percentage performance from cached or
 * lazily fetched history, plus a table of quote values. Missing values render "—", never 0.
 */
@Composable
fun CompareScreen(vm: AppViewModel, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val watchSymbols = remember(user.items) { user.items.map { it.symbol }.distinct() }
    var selectedCsv by rememberSaveable { mutableStateOf("") }
    val selected = remember(selectedCsv) { selectedCsv.split(',').filter { it.isNotBlank() } }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var range by rememberSaveable { mutableStateOf(ChartRange.Y1) }
    var performance by remember { mutableStateOf<Map<String, NormalizedSeries>>(emptyMap()) }
    val scope = rememberCoroutineScope()

    fun toggle(symbol: String) {
        val upper = symbol.uppercase()
        val next = when {
            upper in selected -> selected - upper
            selected.size >= MAX_SYMBOLS -> selected
            else -> selected + upper
        }
        selectedCsv = next.joinToString(",")
        if (upper in next && market.quotes[upper] == null) {
            scope.launch { vm.data.refresh(force = false, only = setOf(upper)) }
        }
    }

    LaunchedEffect(selectedCsv, range) {
        if (selected.isEmpty()) {
            performance = emptyMap()
            return@LaunchedEffect
        }
        val loaded = LinkedHashMap<String, NormalizedSeries>()
        for (symbol in selected) {
            val points = try {
                vm.data.range(symbol, range)?.points.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            CompareSeries.normalize(points)?.let { loaded[symbol] = it }
        }
        performance = loaded
    }

    val missing = remember(selected, performance) { selected.filter { performance[it] == null } }

    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
        LocalPalette.current.text3,
    )

    ToolsScaffold(stringResource(R.string.tools_compare), onBack) { padding ->
        ToolsPage(padding) {
            GroupLabel(stringResource(R.string.compare_pick))
            SectionCard {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    watchSymbols.forEach { symbol ->
                        FilterChip(
                            selected = symbol in selected,
                            onClick = { toggle(symbol) },
                            label = { Text(displaySymbol(symbol)) },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.compare_search)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            scope.launch {
                                searching = true
                                results = try {
                                    vm.data.search(query.trim())
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    emptyList()
                                }
                                searching = false
                            }
                        },
                    ) { Text(stringResource(R.string.compare_add)) }
                }
                if (searching) ToolsMessage(stringResource(R.string.loading))
                results.take(5).forEach { result ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            toggle(result.symbol)
                            query = ""
                            results = emptyList()
                        }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(result.symbol, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                result.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            result.exchange,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    stringResource(R.string.compare_limit, selected.size, MAX_SYMBOLS),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            if (selected.isEmpty()) {
                ToolsMessage(stringResource(R.string.compare_empty))
            } else {
                GroupLabel(stringResource(R.string.compare_range))
                SectionCard {
                    Segmented(
                        options = listOf(ChartRange.M3, ChartRange.Y1, ChartRange.Y5, ChartRange.MAX)
                            .map { it to it.label },
                        selected = range,
                        onSelect = { range = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (performance.isEmpty()) {
                        ToolsMessage(stringResource(R.string.tools_load_failed))
                    } else {
                        MultiLineChart(
                            lines = selected.mapNotNull { symbol ->
                                performance[symbol]?.let { series ->
                                    ChartLine(series.percent, colors[selected.indexOf(symbol) % colors.size], series.times)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(220.dp).padding(top = 8.dp),
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            selected.forEachIndexed { index, symbol ->
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("●", style = MaterialTheme.typography.labelSmall, color = colors[index % colors.size])
                                    Text(
                                        displaySymbol(symbol) + if (symbol in missing) " ${Fmt.UNAVAILABLE}" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                        if (missing.isNotEmpty()) {
                            Text(
                                stringResource(R.string.compare_missing, missing.joinToString(", ")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        Text(
                            stringResource(R.string.compare_normalized),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalPalette.current.text3,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }

                GroupLabel(stringResource(R.string.compare_table))
                selected.forEach { symbol ->
                    QuoteCard(symbol, market.quotes[symbol])
                }
                ToolsFootnote(stringResource(R.string.compare_disclaimer))
            }
        }
    }
}

@Composable
private fun QuoteCard(symbol: String, quote: Quote?) {
    SectionCard(Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(symbol, style = MaterialTheme.typography.titleSmall)
                Text(
                    quote?.name ?: Fmt.UNAVAILABLE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                Fmt.price(quote?.price, quote?.currency.orEmpty(), quote?.priceHint ?: -1),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ValueColumn(stringResource(R.string.compare_change), Fmt.percent(quote?.changePercent), Modifier.weight(1f))
            ValueColumn(stringResource(R.string.compare_day), dayRange(quote), Modifier.weight(1f))
            ValueColumn(stringResource(R.string.compare_year), yearRange(quote), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ValueColumn(stringResource(R.string.compare_volume), Fmt.compact(quote?.volume), Modifier.weight(1f))
            ValueColumn(stringResource(R.string.compare_currency), quote?.currency?.takeIf { it.isNotBlank() } ?: Fmt.UNAVAILABLE, Modifier.weight(1f))
            ValueColumn(stringResource(R.string.compare_exchange), quote?.exchange?.takeIf { it.isNotBlank() } ?: Fmt.UNAVAILABLE, Modifier.weight(1f))
        }
        if (quote == null) {
            Text(
                stringResource(R.string.compare_no_quote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
    RowDivider()
}

@Composable
private fun ValueColumn(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

private fun dayRange(quote: Quote?): String {
    val low = quote?.dayLow
    val high = quote?.dayHigh
    if (quote == null || low == null || high == null) return Fmt.UNAVAILABLE
    return Fmt.price(low, quote.currency, quote.priceHint) + " – " + Fmt.price(high, quote.currency, quote.priceHint)
}

private fun yearRange(quote: Quote?): String {
    val low = quote?.yearLow
    val high = quote?.yearHigh
    if (quote == null || low == null || high == null) return Fmt.UNAVAILABLE
    return Fmt.price(low, quote.currency, quote.priceHint) + " – " + Fmt.price(high, quote.currency, quote.priceHint)
}

private const val MAX_SYMBOLS = 4

