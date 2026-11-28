package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.tools.ConcentrationNoteKind
import io.github.sebytzr16.stockwidget.core.tools.Diversification
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.components.SectionCard

/**
 * Concentration and mix of the current holdings, valued in the home currency. It reports
 * measurements only (top weights, Herfindahl index, counts by currency/type/exchange) with
 * plain-language notes; it makes no recommendations.
 */
@Composable
fun DiversificationScreen(vm: AppViewModel, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val home = user.settings.homeCurrency
    val analysis = remember(user.holdings, market.quotes, market.fx, home) {
        Diversification.analyze(user.holdings, market.quotes, market.fx, home)
    }

    ToolsScaffold(stringResource(R.string.tools_diversification), onBack) { padding ->
        ToolsPage(padding) {
            if (analysis == null) {
                ToolsMessage(stringResource(R.string.div_empty))
            } else {
                SectionCard {
                    Text(
                        stringResource(R.string.div_value, Fmt.money(analysis.total, home)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatBlock(
                            label = stringResource(R.string.div_top1),
                            value = Fmt.percent(analysis.top1?.times(100.0), signed = false),
                            term = null,
                            modifier = Modifier.weight(1f),
                        )
                        StatBlock(
                            label = stringResource(R.string.div_top3),
                            value = Fmt.percent(analysis.top3?.times(100.0), signed = false),
                            term = null,
                            modifier = Modifier.weight(1f),
                        )
                        StatBlock(
                            label = stringResource(R.string.div_hhi),
                            value = analysis.herfindahl?.let { Fmt.number(it, 2) } ?: Fmt.UNAVAILABLE,
                            term = "herfindahl",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    analysis.notes.forEach { note ->
                        val text = when (note.kind) {
                            ConcentrationNoteKind.TOP_HOLDING -> stringResource(
                                R.string.div_note_top_holding,
                                Fmt.percent(note.value * 100.0, signed = false),
                                analysis.weights.firstOrNull()?.symbol.orEmpty(),
                            )
                            ConcentrationNoteKind.TOP_THREE ->
                                stringResource(R.string.div_note_top_three, Fmt.percent(note.value * 100.0, signed = false))
                            ConcentrationNoteKind.HERFINDAHL ->
                                stringResource(R.string.div_note_herfindahl, Fmt.number(note.value, 2))
                            ConcentrationNoteKind.SINGLE_CURRENCY ->
                                stringResource(
                                    R.string.div_note_currency,
                                    note.currency,
                                    Fmt.percent(note.value * 100.0, signed = false),
                                )
                        }
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }

                GroupLabel(stringResource(R.string.div_holdings))
                SectionCard {
                    analysis.weights.forEach { weight ->
                        WeightBar(
                            label = weight.symbol,
                            weight = weight.weight,
                            valueText = Fmt.percent(weight.weight * 100.0, signed = false),
                        )
                    }
                }

                CategoryCard(stringResource(R.string.div_currency), analysis.byCurrency)
                CategoryCard(stringResource(R.string.div_type), analysis.byType)
                CategoryCard(stringResource(R.string.div_exchange), analysis.byExchange)

                if (analysis.missing.isNotEmpty()) {
                    Text(
                        stringResource(R.string.div_missing, analysis.missing.joinToString(", ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                ToolsFootnote(stringResource(R.string.div_disclaimer))
            }
        }
    }
}

@Composable
private fun StatBlock(label: String, value: String, term: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            term?.let { InfoTerm(it) }
        }
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun CategoryCard(title: String, weights: Map<String, Double>) {
    if (weights.isEmpty()) return
    GroupLabel(title)
    SectionCard {
        weights.entries.forEachIndexed { index, entry ->
            WeightBar(
                label = entry.key,
                weight = entry.value,
                valueText = Fmt.percent(entry.value * 100.0, signed = false),
            )
            if (index < weights.size - 1) RowDivider()
        }
    }
}
