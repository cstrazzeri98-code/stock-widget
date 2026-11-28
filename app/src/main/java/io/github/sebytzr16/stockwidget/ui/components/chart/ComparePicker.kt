package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import java.util.Locale

/** One symbol the comparison picker offers: what to send to Yahoo and what to show. */
data class ChartCandidate(val symbol: String, val label: String)

/**
 * Picks the symbols drawn over the chart, from the watchlist, the indices or a typed ticker.
 * At most [max] fit next to the stock itself before the overlay stops being readable.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ComparePickerSheet(
    base: String,
    watchlist: List<ChartCandidate>,
    indices: List<ChartCandidate>,
    selected: List<String>,
    max: Int,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    val full = selected.size >= max
    val hint = stringResource(R.string.chart_compare_hint, max)
    fun add(text: String) {
        val symbol = text.trim().uppercase(Locale.ROOT)
        if (symbol.isEmpty() || symbol == base.uppercase(Locale.ROOT)) return
        onToggle(symbol)
        typed = ""
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LocalPalette.current.sheet,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(stringResource(R.string.chart_compare_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (full) stringResource(R.string.chart_compare_full) else hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(stringResource(R.string.chart_compare_field)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { add(typed) }),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { add(typed) }, enabled = typed.isNotBlank() && !full) {
                    Text(stringResource(R.string.add))
                }
            }
            if (watchlist.any { it.symbol != base }) {
                Text(
                    stringResource(R.string.chart_compare_watchlist),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                CandidateChips(watchlist, base, selected, full, onToggle)
            }
            if (indices.any { it.symbol != base }) {
                Text(
                    stringResource(R.string.chart_compare_indices),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                CandidateChips(indices, base, selected, full, onToggle)
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected.isNotEmpty()) {
                    TextButton(onClick = onClear) { Text(stringResource(R.string.chart_compare_clear)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.chart_compare_done)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateChips(
    candidates: List<ChartCandidate>,
    base: String,
    selected: List<String>,
    full: Boolean,
    onToggle: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        candidates.filterNot { it.symbol == base }.distinctBy { it.symbol }.forEach { candidate ->
            val on = candidate.symbol in selected
            FilterChip(
                selected = on,
                onClick = { onToggle(candidate.symbol) },
                enabled = on || !full,
                label = { Text(candidate.label, maxLines = 1) },
            )
        }
    }
}

/** The label a symbol gets in the picker: its name when known, its ticker otherwise. */
fun chartCandidate(symbol: String, name: String?): ChartCandidate =
    ChartCandidate(symbol, name?.takeIf { it.isNotBlank() } ?: displaySymbol(symbol))
