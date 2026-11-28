package io.github.sebytzr16.stockwidget.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.IndexTickerSpeed
import io.github.sebytzr16.stockwidget.ui.MoverItemUi
import io.github.sebytzr16.stockwidget.ui.MoversUi
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.AutoTicker
import io.github.sebytzr16.stockwidget.ui.components.MoversTickerHeight
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette

/**
 * The slim movers strip under the watchlist. It keeps a stable height (growing only with the font
 * scale, never with a refresh), hides itself when disabled or before the first list is cached, and
 * shows the data timestamp instead of an empty placeholder while offline. The chips scroll slowly
 * like the index ticker, and tapping the label cycles through the categories the user picked.
 */
@Composable
fun MoversStrip(
    movers: List<MoversUi>,
    enabled: Boolean,
    speedDpPerSec: Float = IndexTickerSpeed.SLOW.dpPerSecond,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!enabled || movers.isEmpty()) return
    var index by rememberSaveable(movers.map { it.key }) { mutableStateOf(0) }
    var info by rememberSaveable { mutableStateOf(false) }
    val current = movers[index.coerceIn(0, movers.lastIndex)]

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 0.dp, bottom = 4.dp)) {
            MoversHeader(
                label = label(current),
                canCycle = movers.size > 1,
                onCycle = { index = (index + 1) % movers.size },
                onInfo = { info = true },
            )
            AutoTicker(
                items = current.items,
                key = { it.symbol },
                speedDpPerSec = speedDpPerSec,
                enabled = enabled,
                onItemClick = { onOpen(it.symbol) },
                modifier = Modifier.fillMaxWidth(),
                height = MoversTickerHeight,
            ) { item -> MoverChip(item) }
        }
    }

    if (info) {
        AlertDialog(
            onDismissRequest = { info = false },
            title = { Text(stringResource(R.string.movers_title)) },
            text = { Text(stringResource(R.string.movers_disclaimer)) },
            confirmButton = { TextButton(onClick = { info = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

private fun label(movers: MoversUi): String =
    listOfNotNull(movers.categoryLabel, movers.universeLabel, movers.updated).joinToString(" · ")

@Composable
private fun MoversHeader(label: String, canCycle: Boolean, onCycle: () -> Unit, onInfo: () -> Unit) {
    val next = stringResource(R.string.movers_next_category)
    val heading = if (label.isEmpty()) stringResource(R.string.movers_title) else label
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 22.dp)
                .then(if (canCycle) Modifier.clickable(onClick = onCycle).semantics { contentDescription = next } else Modifier),
        ) {
            Text(
                heading,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onInfo, modifier = Modifier.size(24.dp)) {
            AppIcon(R.drawable.ic_info, stringResource(R.string.movers_disclaimer), Modifier.size(13.dp), tint = LocalPalette.current.text3)
        }
    }
}

@Composable
private fun MoverChip(item: MoverItemUi) {
    val arrow = when (item.up) {
        true -> "▲"
        false -> "▼"
        null -> null
    }
    val tint = item.up?.let { trendColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.padding(vertical = 3.dp).fillMaxHeight(),
    ) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.display + "  ", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(arrow, item.change).joinToString(" "),
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    maxLines = 1,
                )
                item.price?.let {
                    Text(
                        " · $it",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
