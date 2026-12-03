package io.github.sebytzr16.stockwidget.ui.settings

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/** Result of validating a typed symbol through a quote lookup. */
sealed interface IndexLookupResult {
    data class Valid(val name: String) : IndexLookupResult
    data object Invalid : IndexLookupResult
    data object Failed : IndexLookupResult
}

/** Moves [symbol] by [step] positions in [list], for the drag handle's TalkBack actions. */
private fun moveInPicked(list: MutableList<String>, symbol: String, step: Int) {
    val from = list.indexOf(symbol)
    if (from < 0) return
    val to = (from + step).coerceIn(0, list.lastIndex)
    if (to == from) return
    list.add(to, list.removeAt(from))
}

/**
 * The "Default indices" editor for the home strip. The saved list is exactly [current]'s order.
 * Any Yahoo symbol can be added once a quote lookup confirms it; the chosen cards can be dragged
 * to reorder and long-pressed to remove, up to [Settings.MAX_INDICES].
 *
 * [nameFor] supplies a display name for a symbol already in the list, [lookup] validates and names
 * a typed one. Both are injected so the dialog has no repository dependency of its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IndexPickerDialog(
    current: List<String>,
    nameFor: (String) -> String,
    lookup: suspend (String) -> IndexLookupResult,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val picked = remember(current) {
        mutableStateListOf<String>().apply { addAll(current.take(Settings.MAX_INDICES)) }
    }
    val latestPicked by rememberUpdatedState(picked)
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val full = picked.size >= Settings.MAX_INDICES

    fun add(symbol: String) {
        if (symbol.isBlank() || symbol in picked || full) return
        picked.add(symbol)
    }

    fun commitQuery() {
        val symbol = query.trim().uppercase(Locale.ROOT)
        if (symbol.isEmpty() || busy) return
        if (symbol in picked) {
            query = ""
            return
        }
        if (full) {
            problem = R.string.indices_full
            return
        }
        busy = true
        problem = null
        scope.launch {
            try {
                when (val result = lookup(symbol)) {
                    is IndexLookupResult.Valid -> {
                        if (symbol !in latestPicked && latestPicked.size < Settings.MAX_INDICES) latestPicked.add(symbol)
                        query = ""
                    }
                    IndexLookupResult.Invalid -> problem = R.string.indices_symbol_invalid
                    IndexLookupResult.Failed -> problem = R.string.indices_symbol_failed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = R.string.indices_symbol_failed
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.default_indices)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.indices_dialog_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it; problem = null },
                        singleLine = true,
                        enabled = !busy && !full,
                        placeholder = { Text(stringResource(R.string.indices_search_hint)) },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { commitQuery() }),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = { commitQuery() }, enabled = query.isNotBlank() && !full) {
                            Text(stringResource(R.string.add))
                        }
                    }
                }
                problem?.let {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    stringResource(R.string.indices_count, picked.size, Settings.MAX_INDICES),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                LazyColumn(state = listState, modifier = Modifier.heightIn(max = 320.dp)) {
                    items(picked, key = { it }) { symbol ->
                        val isDragging = symbol == dragging
                        PickerRow(
                            symbol = symbol,
                            name = nameFor(symbol),
                            dragging = isDragging,
                            onRemove = {
                                picked.remove(symbol)
                                if (picked.size < Settings.MAX_INDICES) problem = null
                            },
                            onMoveUp = { moveInPicked(picked, symbol, -1) },
                            onMoveDown = { moveInPicked(picked, symbol, 1) },
                            handle = Modifier.pointerInput(symbol) {
                                detectDragGestures(
                                    onDragStart = { dragging = symbol; offset = 0f },
                                    onDragEnd = { dragging = null; offset = 0f },
                                    onDragCancel = { dragging = null; offset = 0f },
                                ) { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                    val visible = listState.layoutInfo.visibleItemsInfo
                                    val currentInfo = visible.firstOrNull { it.key == symbol } ?: return@detectDragGestures
                                    val center = currentInfo.offset + currentInfo.size / 2f + offset
                                    val target = visible.firstOrNull {
                                        it.key != symbol && center > it.offset && center < it.offset + it.size
                                    } ?: return@detectDragGestures
                                    val from = latestPicked.indexOf(symbol)
                                    val to = latestPicked.indexOfFirst { it == target.key }
                                    if (from < 0 || to < 0) return@detectDragGestures
                                    latestPicked.add(to, latestPicked.removeAt(from))
                                    offset += currentInfo.offset - target.offset
                                }
                            },
                            modifier = Modifier
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer { translationY = if (isDragging) offset else 0f }
                                .padding(vertical = 2.dp),
                        )
                    }
                }
                val more = Indices.POPULAR.map { it.symbol }.filterNot { it in picked }
                if (more.isNotEmpty()) {
                    Text(
                        stringResource(R.string.indices_more),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        more.forEach { symbol ->
                            AssistChip(
                                onClick = { add(symbol) },
                                enabled = !full,
                                label = { Text(Indices.short(symbol) ?: displaySymbol(symbol)) },
                                leadingIcon = { AppIcon(R.drawable.ic_add, null, Modifier.size(16.dp), tint = LocalContentColor.current) },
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

/**
 * One chosen index: a drag handle, its name and symbol. A long press on the row removes it, the
 * same as the remove button, so the list stays touch-friendly without a visible delete on each row.
 * The drag handle carries its own "drag to reorder" description and move actions, so TalkBack does
 * not announce it as the row's remove button.
 */
@Composable
private fun PickerRow(
    symbol: String,
    name: String,
    dragging: Boolean,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    handle: Modifier,
    modifier: Modifier = Modifier,
) {
    val remove = stringResource(R.string.remove_symbol, displaySymbol(symbol))
    val dragDescription = stringResource(R.string.drag_to_reorder, displaySymbol(symbol))
    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = if (dragging) 8.dp else 0.dp,
    ) {
        Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                handle.size(44.dp, 52.dp).semantics {
                    contentDescription = dragDescription
                    customActions = listOf(
                        CustomAccessibilityAction(moveUp) { onMoveUp(); true },
                        CustomAccessibilityAction(moveDown) { onMoveDown(); true },
                    )
                },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_grip, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                Modifier.weight(1f)
                    .height(52.dp)
                    .pointerInput(symbol) { detectTapGestures(onLongPress = { onRemove() }) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(displaySymbol(symbol), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            IconButton(onClick = onRemove) {
                AppIcon(R.drawable.ic_remove, remove, tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}
