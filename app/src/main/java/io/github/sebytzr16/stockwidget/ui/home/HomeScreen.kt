package io.github.sebytzr16.stockwidget.ui.home

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.IndexTickerSpeed
import io.github.sebytzr16.stockwidget.core.Indices
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.SortMode
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.EditItem
import io.github.sebytzr16.stockwidget.ui.HomeUi
import io.github.sebytzr16.stockwidget.ui.IndexChip
import io.github.sebytzr16.stockwidget.ui.PortfolioUi
import io.github.sebytzr16.stockwidget.ui.StockRow
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.AutoTicker
import io.github.sebytzr16.stockwidget.ui.components.Sparkline
import io.github.sebytzr16.stockwidget.ui.components.TickerHeight
import io.github.sebytzr16.stockwidget.ui.components.marketDotColor
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette

/** One-tap picks for an empty list and an empty search. */
val SUGGESTIONS = listOf(
    SearchResult("^GSPC", "S&P 500", "Index", "INDEX"),
    SearchResult("AAPL", "Apple Inc.", "NASDAQ", "EQUITY"),
    SearchResult("MSFT", "Microsoft Corporation", "NASDAQ", "EQUITY"),
    SearchResult("NVDA", "NVIDIA Corporation", "NASDAQ", "EQUITY"),
    SearchResult("BTC-USD", "Bitcoin", "Crypto", "CRYPTOCURRENCY"),
)

@StringRes
fun sortLabel(mode: SortMode): Int = when (mode) {
    SortMode.CUSTOM -> R.string.sort_custom
    SortMode.NAME -> R.string.sort_name
    SortMode.CHANGE -> R.string.sort_change
    SortMode.PRICE -> R.string.sort_price
    SortMode.VALUE -> R.string.sort_value
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: AppViewModel,
    selected: String?,
    onOpen: (String) -> Unit,
    onSearch: () -> Unit,
    onFeed: () -> Unit,
    onSettings: () -> Unit,
    onPortfolio: () -> Unit,
    onHeatmap: () -> Unit,
    onConverter: () -> Unit,
    onScreen: () -> Unit = {},
) {
    val ui by vm.home.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = editing) { editing = false }
    // The Live refresh only touches quotes on screen, so the list tells the loop it is visible.
    DisposableEffect(vm) {
        vm.setHomeVisible(true)
        onDispose { vm.setHomeVisible(false) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (editing) EditHeader(onDone = { editing = false })
            else HomeHeader(
                ui,
                onFeed = onFeed,
                onSettings = onSettings,
                onPortfolio = onPortfolio,
                onHeatmap = onHeatmap,
            )
        },
        bottomBar = {
            if (!editing) {
                MoversStrip(ui.movers, ui.moversEnabled, ui.indexTickerSpeed, onOpen, Modifier.navigationBarsPadding())
            }
        },
    ) { padding ->
        if (editing) {
            EditList(ui.editRows, vm, Modifier.padding(padding))
        } else {
            PullToRefreshBox(
                isRefreshing = ui.refreshing,
                onRefresh = vm::refresh,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item(key = "search") { SearchButton(onSearch) }
                    if (ui.indices.isNotEmpty()) item(key = "indices") {
                        IndicesStrip(ui.indices, ui.indexTickerEnabled, ui.indexTickerSpeed, onOpen)
                    }
                    ui.portfolio?.let { p ->
                        item(key = "portfolio") {
                            PortfolioCard(
                                p = p,
                                privacyMask = ui.privacyMask,
                                onTogglePrivacy = { vm.updateSettings { s -> s.copy(privacyMask = !s.privacyMask) } },
                                onClick = onPortfolio,
                            )
                        }
                    } ?: ui.portfolioWarning?.let { warning ->
                            item(key = "portfolio-warning") {
                                Text(warning, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    item(key = "header") {
                        if (vm.user.collectAsStateWithLifecycle().value.watchlists.isEmpty()) {
                            ListHeader(ui.rows.size, ui.sort, canEdit = ui.rows.isNotEmpty(), onSort = { sorting = true }, onEdit = { editing = true }, onScreen = onScreen)
                        } else {
                            WatchlistSelector(vm, ui.rows.size, onConverter = onConverter) {
                                ListActions(ui.sort, canEdit = ui.rows.isNotEmpty(), onSort = { sorting = true }, onEdit = { editing = true }, onScreen = onScreen)
                            }
                        }
                    }
                    if (ui.rows.isEmpty()) item(key = "empty") { EmptyList(onAdd = vm::add) }
                    items(ui.rows, key = { it.symbol }) { row ->
                        StockCard(
                            row = row,
                            selected = row.symbol == selected,
                            onClick = { onOpen(row.symbol) },
                            modifier = Modifier.animateItem().padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    item(key = "footer") { Footer(ui) }
                }
            }
        }
    }
    if (sorting) {
        SortSheet(current = ui.sort, onPick = { vm.setSort(it); sorting = false }, onDismiss = { sorting = false })
    }
}

@Composable
private fun HomeHeader(
    ui: HomeUi,
    onFeed: () -> Unit,
    onSettings: () -> Unit,
    onPortfolio: () -> Unit,
    onHeatmap: () -> Unit,
) {
    val dot = marketDotColor(ui.statusPhase)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.title_stocks), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ui.status?.let { status ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(6.dp))
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        IconButton(onClick = onPortfolio) {
            AppIcon(R.drawable.ic_wallet, stringResource(R.string.portfolio))
        }
        IconButton(onClick = onFeed) {
            AppIcon(R.drawable.ic_news, stringResource(R.string.news_feed))
        }
        IconButton(onClick = onHeatmap) {
            AppIcon(R.drawable.ic_heatmap, stringResource(R.string.heatmap_title))
        }
        IconButton(onClick = onSettings) { AppIcon(R.drawable.ic_settings, stringResource(R.string.settings)) }
    }
}

@Composable
private fun EditHeader(onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.title_edit), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.edit_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = onDone) { Text(stringResource(R.string.done)) }
    }
}

@Composable
private fun SearchButton(onClick: () -> Unit) {
    val hint = LocalPalette.current.text3
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.height(50.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_search, null, Modifier.size(20.dp), tint = hint)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge, color = hint)
        }
    }
}

@Composable
internal fun IndicesStrip(
    chips: List<IndexChip>,
    autoScroll: Boolean,
    speed: IndexTickerSpeed,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AutoTicker(
        items = chips,
        key = { it.symbol },
        speedDpPerSec = speed.dpPerSecond,
        enabled = autoScroll,
        onItemClick = { onOpen(it.symbol) },
        modifier = modifier.fillMaxWidth(),
        height = TickerHeight + 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        itemWidthFraction = 0.46f,
    ) { chip -> IndexCard(chip) }
}

@Composable
private fun IndexCard(c: IndexChip) {
    val palette = LocalPalette.current
    var showHolidayHint by remember { mutableStateOf(false) }
    // Tinted like the stock cards: green when the index is up today, red when down, neutral
    // while the quote is still missing.
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = when {
            !c.hasPrice -> MaterialTheme.colorScheme.surfaceContainer
            c.up -> palette.upTint
            else -> palette.downTint
        },
        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 10.dp, vertical = 5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                if (c.holidayHint) {
                    AppIcon(
                        R.drawable.ic_info,
                        stringResource(R.string.holiday_calendar_missing),
                        Modifier.padding(start = 4.dp).size(16.dp).clickable(role = Role.Button) {
                            showHolidayHint = true
                        },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(c.value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Text(
                    c.change,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (c.hasPrice) trendColor(c.up) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.width(6.dp))
                // No intraday series yet: leave the slot empty instead of drawing a flat line.
                // The line fills the rest of the card, so its last point sits at the right edge.
                if (c.spark.size >= 2) {
                    Sparkline(c.spark, c.up, Modifier.weight(1f).height(18.dp))
                } else {
                    Spacer(Modifier.weight(1f).height(18.dp))
                }
            }
        }
    }
    if (c.holidayHint && showHolidayHint) {
        AlertDialog(
            onDismissRequest = { showHolidayHint = false },
            title = { Text(stringResource(R.string.holiday_calendar_missing)) },
            text = { Text(stringResource(R.string.holiday_calendar_explanation)) },
            confirmButton = {
                TextButton(onClick = { showHolidayHint = false }) { Text(stringResource(R.string.done)) }
            },
        )
    }
}

@Composable
private fun PortfolioCard(p: PortfolioUi, privacyMask: Boolean, onTogglePrivacy: () -> Unit, onClick: () -> Unit) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val text3 = LocalPalette.current.text3
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 12.dp)) {
            // Header and total on one line: the card keeps its height for the figures below.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.portfolio), style = MaterialTheme.typography.labelMedium, color = secondary)
                Spacer(Modifier.width(8.dp))
                Text(p.currency, style = MaterialTheme.typography.labelSmall, color = text3)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onTogglePrivacy, modifier = Modifier.size(36.dp)) {
                    AppIcon(
                        if (privacyMask) R.drawable.ic_eye_off else R.drawable.ic_eye,
                        stringResource(if (privacyMask) R.string.privacy_show else R.string.privacy_hide),
                        Modifier.size(18.dp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(p.total, style = MaterialTheme.typography.headlineLarge, maxLines = 1, modifier = Modifier.weight(1f))
                Sparkline(p.series, p.dayUp, Modifier.padding(start = 8.dp, bottom = 2.dp).size(96.dp, 44.dp))
            }
            // Today's move, all-time gain and the number of holdings in one compact row.
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                PortfolioFigure(stringResource(R.string.today), p.day, p.dayPercent, p.dayUp, Modifier.weight(1f))
                PortfolioFigure(stringResource(R.string.total_return), p.gain, p.gainPercent, p.gainUp, Modifier.weight(1f))
                Column {
                    Text(stringResource(R.string.portfolio_holdings), style = MaterialTheme.typography.labelSmall, color = text3, maxLines = 1)
                    Text(
                        Privacy.masked(privacyMask, p.holdings.toString()),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
            if (p.partial) {
                Text(stringResource(R.string.portfolio_partial), style = MaterialTheme.typography.labelSmall, color = text3, modifier = Modifier.padding(top = 4.dp))
            }
            p.warning?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = secondary, modifier = Modifier.padding(top = 2.dp)) }
        }
    }
}

/** One labelled figure under the portfolio total: a small caption over the amount and its percent. */
@Composable
private fun PortfolioFigure(label: String, amount: String, percent: String, up: Boolean, modifier: Modifier = Modifier) {
    val color = trendColor(up)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.text3, maxLines = 1)
        BoxWithConstraints {
            val available = with(density) { maxWidth.roundToPx() }
            val base = MaterialTheme.typography.labelMedium.copy(lineHeight = 14.sp)
            Column {
                Text(amount, style = fitTextStyle(measurer, amount, base, available), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(percent, style = fitTextStyle(measurer, percent, base, available), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * [style] at the largest font size, from [style] down to 10sp, whose one-line [text] fits
 * [maxWidth] pixels. A text that still does not fit comes back at 10sp and ellipsizes.
 */
private fun fitTextStyle(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxWidth: Int,
): TextStyle {
    if (maxWidth <= 0) return style
    for (size in style.fontSize.value.toInt() downTo 10) {
        val candidate = style.copy(fontSize = size.sp)
        val width = measurer.measure(text, candidate, maxLines = 1).size.width
        if (width <= maxWidth) return candidate
    }
    return style.copy(fontSize = 10.sp)
}

@Composable
private fun ListHeader(count: Int, sort: SortMode, canEdit: Boolean, onSort: () -> Unit, onEdit: () -> Unit, onScreen: () -> Unit = {}) {
    val title = stringResource(R.string.watchlist)
    val text3 = LocalPalette.current.text3
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                append(title)
                if (count > 0) withStyle(SpanStyle(color = text3, fontWeight = FontWeight.Normal)) { append("  $count") }
            },
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ListActions(sort, canEdit, onSort, onEdit, onScreen)
    }
}

@Composable
private fun ListActions(sort: SortMode, canEdit: Boolean, onSort: () -> Unit, onEdit: () -> Unit, onScreen: () -> Unit = {}) {
    val sortText = stringResource(sortLabel(sort))
    val sortDescription = stringResource(R.string.sort_by, sortText)
    TextButton(
        onClick = onSort,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        modifier = Modifier.semantics { contentDescription = sortDescription },
    ) {
        AppIcon(R.drawable.ic_sort, null, Modifier.size(16.dp), tint = LocalContentColor.current)
        Spacer(Modifier.width(6.dp))
        Text(sortText, maxLines = 1)
    }
    IconButton(onClick = onScreen) {
        AppIcon(R.drawable.ic_filter, stringResource(R.string.screen_open), Modifier.size(20.dp))
    }
    if (canEdit) TextButton(onClick = onEdit) { Text(stringResource(R.string.edit), maxLines = 1) }
}

@Composable
fun StockCard(row: StockRow, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    var showSource by remember(row.symbol) { mutableStateOf(false) }
    val sourceDetails = stringResource(R.string.data_source_details)
    val container = when {
        !row.hasPrice -> MaterialTheme.colorScheme.surfaceContainer
        row.up -> palette.upTint
        else -> palette.downTint
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = container,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier.fillMaxWidth().semantics {
            customActions = listOf(CustomAccessibilityAction(sourceDetails) {
                showSource = true
                true
            })
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The price column reserves its width first, the sparkline takes what is left up to
            // 28%, and the text column keeps a usable share so a wide quote cannot starve it.
            val sparkWidth = maxWidth * 0.28f
            // On a narrow window (split screen) the cap can fall under the price column's minimum;
            // the minimum then wins, because an empty constraint range would pin the column anyway.
            val priceCap = (maxWidth * 0.34f).coerceAtLeast(96.dp)
            Row(
                Modifier.heightIn(min = 76.dp).padding(start = 16.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (row.pinned) {
                            AppIcon(R.drawable.ic_pin_filled, stringResource(R.string.pinned), Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(row.display, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (row.name.isNotBlank()) {
                        Text(row.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    row.holding?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    row.positionWarning?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(Modifier.width(sparkWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                    Sparkline(row.spark, row.up, Modifier.fillMaxWidth().height(44.dp))
                    Text(row.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // The price column is capped too, so a wide quote cannot squeeze the text column.
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 96.dp, max = priceCap)) {
                    Text(row.price, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    if (row.hasPrice) {
                        val sec = row.secondary
                        if (sec?.range != null) {
                            RangeBar(position = sec.range, text = sec.text)
                        } else {
                            Text(
                                sec?.text ?: Fmt.UNAVAILABLE,
                                style = MaterialTheme.typography.labelMedium,
                                color = sec?.up?.let { trendColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    if (row.extLabel != null && row.extChange != null) {
                        val extColor = trendColor(row.extUp)
                        Text(
                            buildAnnotatedString {
                                append(row.extLabel + " ")
                                withStyle(SpanStyle(color = extColor, fontWeight = FontWeight.Medium)) { append(row.extChange) }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
    }
    if (showSource) {
        AlertDialog(
            onDismissRequest = { showSource = false },
            title = { Text(sourceDetails) },
            text = { Text(row.source) },
            confirmButton = {
                TextButton(onClick = { showSource = false }) { Text(stringResource(R.string.done)) }
            },
        )
    }
}

/**
 * The 52-week range as a small bar: a track from low to high with a dot at the price's position,
 * and the position as a percent underneath. [position] is 0..1.
 */
@Composable
private fun RangeBar(position: Float, text: String) {
    val track = LocalPalette.current.text3
    val marker = MaterialTheme.colorScheme.onSurfaceVariant
    Column(horizontalAlignment = Alignment.End) {
        Canvas(Modifier.width(72.dp).height(6.dp)) {
            val mid = size.height / 2f
            drawLine(track.copy(alpha = 0.5f), Offset(0f, mid), Offset(size.width, mid), 2.dp.toPx())
            val x = (position.coerceIn(0f, 1f) * size.width).coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
            drawCircle(marker, radius = 3.dp.toPx(), center = Offset(x, mid))
        }
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyList(onAdd: (SearchResult) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.empty_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
        )
        SuggestionChips(onAdd)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuggestionChips(onAdd: (SearchResult) -> Unit, exclude: (String) -> Boolean = { false }) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        SUGGESTIONS.filterNot { exclude(it.symbol) }.forEach { s ->
            AssistChip(
                onClick = { onAdd(s) },
                label = { Text(if (Indices.isCatalogIndex(s.symbol)) s.name else s.symbol.removeSuffix("-USD")) },
                leadingIcon = { AppIcon(R.drawable.ic_add, null, Modifier.size(16.dp), tint = LocalContentColor.current) },
            )
        }
    }
}

@Composable
private fun Footer(ui: HomeUi) {
    val updated = ui.updated
    val text = when {
        ui.lastError != null && updated != null -> ui.lastError + " · " + stringResource(R.string.updated, updated)
        ui.lastError != null -> ui.lastError
        updated == null -> stringResource(R.string.source)
        else -> stringResource(R.string.updated, updated) + " · " + stringResource(R.string.source)
    }
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = LocalPalette.current.text3,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    )
}

/** Edit mode: drag the handle to reorder (within pinned / unpinned), pin, or remove. */
@Composable
private fun EditList(rows: List<EditItem>, vm: AppViewModel, modifier: Modifier) {
    val order = remember(rows) { rows.toMutableStateList() }
    // The drag handlers below outlive recompositions; they must see the list that's on screen.
    val latestOrder by rememberUpdatedState(order)
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()
    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)

    fun commit() = vm.reorder(latestOrder.map { it.symbol })

    fun moveBy(symbol: String, delta: Int): Boolean {
        val from = order.indexOfFirst { it.symbol == symbol }
        val to = from + delta
        if (from < 0 || to !in order.indices || order[from].pinned != order[to].pinned) return false
        order.add(to, order.removeAt(from))
        commit()
        return true
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
    ) {
        items(order, key = { it.symbol }) { item ->
            val isDragging = item.symbol == dragging
            EditRow(
                item = item,
                dragging = isDragging,
                handle = Modifier.pointerInput(item.symbol) {
                    detectDragGestures(
                        onDragStart = {
                            dragging = item.symbol
                            offset = 0f
                        },
                        onDragEnd = {
                            dragging = null
                            offset = 0f
                            commit()
                        },
                        onDragCancel = {
                            dragging = null
                            offset = 0f
                            commit()
                        },
                    ) { change, amount ->
                        change.consume()
                        offset += amount.y
                        val visible = listState.layoutInfo.visibleItemsInfo
                        val current = visible.firstOrNull { it.key == item.symbol } ?: return@detectDragGestures
                        val center = current.offset + current.size / 2f + offset
                        val target = visible.firstOrNull {
                            it.key != item.symbol && center > it.offset && center < it.offset + it.size
                        } ?: return@detectDragGestures
                        val from = latestOrder.indexOfFirst { it.symbol == item.symbol }
                        val to = latestOrder.indexOfFirst { it.symbol == target.key }
                        if (from < 0 || to < 0 || latestOrder[from].pinned != latestOrder[to].pinned) return@detectDragGestures
                        latestOrder.add(to, latestOrder.removeAt(from))
                        offset += current.offset - target.offset
                    }
                },
                onPin = { vm.togglePin(item.symbol) },
                onRemove = { vm.remove(item.symbol) },
                modifier = Modifier
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragging) offset else 0f }
                    .then(if (isDragging) Modifier else Modifier.animateItem())
                    .padding(vertical = 4.dp)
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(moveUp) { moveBy(item.symbol, -1) },
                            CustomAccessibilityAction(moveDown) { moveBy(item.symbol, 1) },
                        )
                    },
            )
        }
        item(key = "note") {
            Text(
                stringResource(R.string.edit_footer),
                style = MaterialTheme.typography.bodySmall,
                color = LocalPalette.current.text3,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun EditRow(item: EditItem, dragging: Boolean, handle: Modifier, onPin: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val reorder = stringResource(R.string.reorder, item.display)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = if (dragging) 8.dp else 0.dp,
    ) {
        Row(Modifier.height(68.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                handle.size(52.dp, 68.dp).semantics { contentDescription = reorder },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_grip, null, tint = palette.text3)
            }
            Column(Modifier.weight(1f)) {
                Text(item.display, style = MaterialTheme.typography.titleSmall)
                Text(item.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onPin) {
                AppIcon(
                    if (item.pinned) R.drawable.ic_pin_filled else R.drawable.ic_pin,
                    stringResource(if (item.pinned) R.string.unpin else R.string.pin, item.display),
                    tint = if (item.pinned) MaterialTheme.colorScheme.primary else palette.text3,
                )
            }
            IconButton(onClick = onRemove) {
                AppIcon(R.drawable.ic_remove, stringResource(R.string.remove_stock, item.display), tint = palette.down)
            }
        }
    }
}
