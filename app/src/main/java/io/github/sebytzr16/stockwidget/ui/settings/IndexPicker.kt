package io.github.sebytzr16.stockwidget.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.ui.components.AppIcon

/**
 * The catalogue picker for the home index ticker: every catalog entry can be shown or hidden,
 * and the shown ones can be reordered. The saved list is exactly the order in [current].
 *
 * Rows are rendered in the saved order first, so the arrows visibly move them; the rest of the
 * catalog follows and can be added with its checkbox.
 */
@Composable
fun IndexPickerDialog(current: List<String>, onSave: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val picked = remember(current) { mutableStateListOf<String>().apply { addAll(current) } }
    val catalog = remember { Indices.POPULAR.associateBy { it.symbol } }
    val shown = picked.toList()
    val more = Indices.POPULAR.map { it.symbol }.filterNot { it in picked }

    fun move(symbol: String, delta: Int) {
        val from = picked.indexOf(symbol)
        val to = from + delta
        if (from < 0 || to !in picked.indices) return
        picked.add(to, picked.removeAt(from))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.indices)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.indices_dialog_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    if (shown.isNotEmpty()) {
                        item(key = "shown-header") { PickerSection(stringResource(R.string.indices_shown)) }
                        items(shown, key = { "shown:$it" }) { symbol ->
                            val position = picked.indexOf(symbol)
                            PickerRow(
                                name = catalog[symbol]?.name ?: symbol.removePrefix("^"),
                                symbol = symbol,
                                checked = true,
                                canUp = position > 0,
                                canDown = position >= 0 && position < picked.lastIndex,
                                onToggle = { picked.remove(symbol) },
                                onMoveUp = { move(symbol, -1) },
                                onMoveDown = { move(symbol, 1) },
                            )
                        }
                    }
                    if (more.isNotEmpty()) {
                        item(key = "more-header") { PickerSection(stringResource(R.string.indices_more)) }
                        items(more, key = { "more:$it" }) { symbol ->
                            PickerRow(
                                name = catalog[symbol]?.name ?: symbol.removePrefix("^"),
                                symbol = symbol,
                                checked = false,
                                onToggle = { picked.add(symbol) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(picked.toList()) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PickerSection(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun PickerRow(
    name: String,
    symbol: String,
    checked: Boolean,
    canUp: Boolean = false,
    canDown: Boolean = false,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onToggle)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                symbol.removePrefix("^"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (checked) {
            IconButton(onClick = onMoveUp, enabled = canUp) {
                AppIcon(R.drawable.ic_arrow_up, stringResource(R.string.move_up), tint = LocalContentColor.current)
            }
            IconButton(onClick = onMoveDown, enabled = canDown) {
                AppIcon(R.drawable.ic_arrow_down, stringResource(R.string.move_down), tint = LocalContentColor.current)
            }
        }
    }
}
