package io.github.sebytzr16.stockwidget.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.DEFAULT_WATCHLIST_ID
import io.github.sebytzr16.stockwidget.core.DEFAULT_WATCHLIST_NAME
import io.github.sebytzr16.stockwidget.core.Watchlist
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.AppIcon

/**
 * The compact selector at the top of the watchlist section: the active list's name opens a
 * menu to switch lists, create one, rename it or delete it. No extra screen or navigation.
 */
@Composable
fun WatchlistSelector(
    vm: AppViewModel,
    count: Int = 0,
    onConverter: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val user by vm.user.collectAsStateWithLifecycle()
    val lists = user.watchlists
    if (lists.isEmpty()) return
    val active = lists.firstOrNull { it.id == user.activeWatchlistId } ?: lists.first()
    val localizedDefault = stringResource(R.string.watchlist_default_name)
    val label: (Watchlist) -> String = { list ->
        if (list.id == DEFAULT_WATCHLIST_ID && list.name == DEFAULT_WATCHLIST_NAME) localizedDefault else list.name
    }
    var menuOpen by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) {
                TextButton(onClick = { menuOpen = true }) {
                    Text(
                        label(active),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).widthIn(max = 150.dp),
                    )
                    if (count > 0) Text("  $count", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    AppIcon(R.drawable.ic_arrow_down, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    lists.forEach { list ->
                        DropdownMenuItem(
                            text = { Text(label(list)) },
                            trailingIcon = if (list.id == active.id) {
                                { AppIcon(R.drawable.ic_check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
                            } else null,
                            onClick = {
                                menuOpen = false
                                vm.setActiveWatchlist(list.id)
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.watchlist_rename)) },
                        onClick = {
                            menuOpen = false
                            renaming = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.watchlist_delete)) },
                        enabled = active.id != DEFAULT_WATCHLIST_ID,
                        onClick = {
                            menuOpen = false
                            deleting = true
                        },
                    )
                    onConverter?.let { open ->
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.converter_title)) },
                            onClick = {
                                menuOpen = false
                                open()
                            },
                        )
                    }
                }
            }
        }
        // The new-list button sits with the other list actions, just left of sort.
        IconButton(onClick = { creating = true }, modifier = Modifier.size(40.dp)) {
            AppIcon(R.drawable.ic_add, stringResource(R.string.watchlist_new), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        trailing()
    }

    if (creating) {
        WatchlistNameDialog(
            title = stringResource(R.string.watchlist_new),
            initial = "",
            onConfirm = { name ->
                vm.createWatchlist(name)
                creating = false
            },
            onDismiss = { creating = false },
        )
    }
    if (renaming) {
        WatchlistNameDialog(
            title = stringResource(R.string.watchlist_rename),
            initial = label(active),
            onConfirm = { name ->
                vm.renameWatchlist(active.id, name)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.watchlist_delete_title, label(active))) },
            text = { Text(stringResource(R.string.watchlist_delete_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteWatchlist(active.id)
                        deleting = false
                    },
                ) { Text(stringResource(R.string.watchlist_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun WatchlistNameDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.watchlist_name_hint)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim()) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
