package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Sectors
import io.github.sebytzr16.stockwidget.core.heatmap.HeatColors
import io.github.sebytzr16.stockwidget.core.heatmap.HeatmapData
import io.github.sebytzr16.stockwidget.core.heatmap.HeatmapEntry
import io.github.sebytzr16.stockwidget.core.heatmap.HeatmapScope
import io.github.sebytzr16.stockwidget.core.heatmap.Treemap
import io.github.sebytzr16.stockwidget.core.heatmap.TreemapTile
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.Segmented
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette

/**
 * Optional market heatmap: an equal-cell treemap of the chosen symbols, coloured by today's
 * move. It reads cached quotes only and never fetches on recomposition.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeatmapScreen(vm: AppViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var scope by rememberSaveable { mutableStateOf(HeatmapScope.ACTIVE) }
    val sectorLabel: (String) -> String? = remember(context) {
        { symbol -> Sectors.label(symbol)?.let(context::getString) }
    }
    val entries = remember(user, market, scope, sectorLabel) { HeatmapData.entries(user, market, scope, sectorLabel) }
    // While the SECTORS scope is open, keep the sector ETFs in the tracked set so a full refresh
    // does not drop their quotes out of the cache and leave the scope as empty tiles.
    DisposableEffect(scope) {
        vm.data.setHeatmapSymbols(
            if (scope == HeatmapScope.SECTORS) Sectors.SYMBOLS.toSet() else emptySet(),
        )
        onDispose { vm.data.setHeatmapSymbols(emptySet()) }
    }
    // Sector ETFs are not tracked by default; fetch each missing one once per visit. A symbol
    // that came back is forgotten, so if a later full refresh drops it, one more fetch happens.
    val requestedSectors = remember { mutableSetOf<String>() }
    LaunchedEffect(scope, market.quotes) {
        if (scope != HeatmapScope.SECTORS) return@LaunchedEffect
        requestedSectors.retainAll { symbol -> symbol !in market.quotes }
        val missing = Sectors.SYMBOLS.filter { it !in market.quotes && requestedSectors.add(it) }
        if (missing.isNotEmpty()) vm.data.refresh(force = false, only = missing.toSet())
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.heatmap_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(R.drawable.ic_back, stringResource(R.string.back), tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Segmented(
                options = listOf(
                    HeatmapScope.ACTIVE to stringResource(R.string.heatmap_scope_active),
                    HeatmapScope.ALL to stringResource(R.string.heatmap_scope_all),
                    HeatmapScope.INDICES to stringResource(R.string.heatmap_scope_indices),
                    HeatmapScope.SECTORS to stringResource(R.string.heatmap_scope_sectors),
                ),
                selected = scope,
                onSelect = { scope = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                stringResource(R.string.heatmap_hint),
                style = MaterialTheme.typography.labelSmall,
                color = LocalPalette.current.text3,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.heatmap_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
                    val width = maxWidth.value.toDouble()
                    val height = maxHeight.value.toDouble()
                    val tiles = remember(entries, width, height) {
                        Treemap.layout(entries.map { it.symbol to it.weight }, width, height)
                    }
                    val bySymbol = remember(entries) { entries.associateBy { it.symbol } }
                    Box(Modifier.fillMaxSize()) {
                        tiles.forEach { tile ->
                            val entry = bySymbol[tile.id]
                            if (entry != null) HeatTile(entry, tile, onOpen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatTile(entry: HeatmapEntry, tile: TreemapTile, onOpen: (String) -> Unit) {
    val palette = LocalPalette.current
    val neutral = MaterialTheme.colorScheme.surfaceContainer
    val color = Color(
        HeatColors.argb(
            changePercent = entry.changePercent,
            neutral = neutral.toArgb(),
            up = palette.up.toArgb(),
            down = palette.down.toArgb(),
        )
    )
    val change = Fmt.percent(entry.changePercent)
    // Pick black or white from the actual fill, so a strong move stays readable in both themes.
    val labelColor = Color(HeatColors.labelColor(color.toArgb()))
    val description = stringResource(R.string.heatmap_tile_description, entry.label, change)
    Box(
        Modifier
            .offset(x = tile.x.toFloat().dp, y = tile.y.toFloat().dp)
            .size(width = tile.width.toFloat().dp.coerceAtLeast(1.dp), height = tile.height.toFloat().dp.coerceAtLeast(1.dp))
            .padding(1.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(color)
            .clickable { onOpen(entry.symbol) }
            .semantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(6.dp),
    ) {
        Column {
            Text(
                entry.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                change,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
