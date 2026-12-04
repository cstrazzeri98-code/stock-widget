package io.github.sebytzr16.stockwidget.ui.screener

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.fundamentals.compactMoney
import io.github.sebytzr16.stockwidget.core.fundamentals.fractionPercent
import io.github.sebytzr16.stockwidget.core.fundamentals.majorCurrency
import io.github.sebytzr16.stockwidget.core.screener.ScreenCriteria
import io.github.sebytzr16.stockwidget.core.screener.ScreenRow
import io.github.sebytzr16.stockwidget.core.screener.ScreenSort
import io.github.sebytzr16.stockwidget.core.screener.Screener
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.GroupLabel
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.ui.components.trendColor
import io.github.sebytzr16.stockwidget.ui.tools.ToolsMessage
import io.github.sebytzr16.stockwidget.ui.tools.ToolsPage
import io.github.sebytzr16.stockwidget.ui.tools.ToolsScaffold

/**
 * A local screener over the user's own lists. Every filter is applied to already-cached quotes
 * and fundamentals; no new network call is made, so a symbol without a loaded figure simply
 * fails any bound that requires it (and is excluded). Results open the detail screen.
 */
@Composable
fun ScreenerScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()

    // Raw text per numeric field, so a half-typed value is never snapped away.
    var changeMin by rememberSaveable { mutableStateOf("") }
    var changeMax by rememberSaveable { mutableStateOf("") }
    var peMin by rememberSaveable { mutableStateOf("") }
    var peMax by rememberSaveable { mutableStateOf("") }
    var yieldMin by rememberSaveable { mutableStateOf("") }
    var capMin by rememberSaveable { mutableStateOf("") }
    var sector by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(ScreenSort.CHANGE) }

    // The market-cap field is in millions, a friendlier unit than the raw dollars.
    val criteria = remember(changeMin, changeMax, peMin, peMax, yieldMin, capMin, sector, sort) {
        ScreenCriteria(
            // A day change can be negative, so these two fields keep a typed minus.
            changeMin = Fmt.parseSigned(changeMin),
            changeMax = Fmt.parseSigned(changeMax),
            // A loss-making stock has a negative P/E, so a range must accept a typed minus.
            peMin = Fmt.parseSigned(peMin),
            peMax = Fmt.parseSigned(peMax),
            // The field is labelled "%", while a cached yield is a fraction: 2 means 0.02.
            yieldMin = Screener.yieldFraction(Fmt.parse(yieldMin)),
            marketCapMin = Fmt.parse(capMin)?.let { it * 1_000_000.0 },
            sector = sector,
            sort = sort,
        )
    }
    val rows = remember(user, market.quotes, market.fundamentals, market.fx, criteria) {
        Screener.screen(user, market, criteria)
    }
    val universe = remember(user) { user.watchlists.flatMap { it.symbols }.distinct().size }
    val sectors = remember(user, market.fundamentals) {
        user.watchlists.flatMap { it.symbols }.distinct()
            .mapNotNull { market.fundamentals[it]?.company?.sector }
            .distinct().sorted()
    }

    ToolsScaffold(stringResource(R.string.screen_title), onBack) { padding ->
        ToolsPage(padding) {
            SectionCard {
                Text(
                    stringResource(R.string.screen_result_count, rows.size, universe),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterField(
                        stringResource(R.string.screen_change_min), changeMin, Modifier.weight(1f),
                        signed = true, invalid = changeMin.isNotBlank() && Fmt.parseSigned(changeMin) == null,
                    ) { changeMin = it }
                    FilterField(
                        stringResource(R.string.screen_change_max), changeMax, Modifier.weight(1f),
                        signed = true, invalid = changeMax.isNotBlank() && Fmt.parseSigned(changeMax) == null,
                    ) { changeMax = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterField(
                        stringResource(R.string.screen_pe_min), peMin, Modifier.weight(1f),
                        signed = true, invalid = peMin.isNotBlank() && Fmt.parseSigned(peMin) == null,
                    ) { peMin = it }
                    FilterField(
                        stringResource(R.string.screen_pe_max), peMax, Modifier.weight(1f),
                        signed = true, invalid = peMax.isNotBlank() && Fmt.parseSigned(peMax) == null,
                    ) { peMax = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterField(
                        stringResource(R.string.screen_yield_min), yieldMin, Modifier.weight(1f),
                        invalid = yieldMin.isNotBlank() && Fmt.parse(yieldMin) == null,
                    ) { yieldMin = it }
                    FilterField(stringResource(R.string.screen_market_cap_min), capMin, Modifier.weight(1f)) { capMin = it }
                }
                if (sectors.isNotEmpty()) {
                    GroupLabel(stringResource(R.string.screen_sector))
                    OptionRow(stringResource(R.string.screen_sector_any), selected = sector == null) { sector = null }
                    sectors.forEach { name ->
                        OptionRow(name, selected = sector == name) { sector = if (sector == name) null else name }
                    }
                }
                GroupLabel(stringResource(R.string.screen_sort))
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortOption(ScreenSort.CHANGE, sort, Modifier.weight(1f)) { sort = it }
                    SortOption(ScreenSort.PE, sort, Modifier.weight(1f)) { sort = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortOption(ScreenSort.YIELD, sort, Modifier.weight(1f)) { sort = it }
                    SortOption(ScreenSort.MARKET_CAP, sort, Modifier.weight(1f)) { sort = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortOption(ScreenSort.SECTOR, sort, Modifier.weight(1f)) { sort = it }
                    SortOption(ScreenSort.NAME, sort, Modifier.weight(1f)) { sort = it }
                }
                TextButton(
                    onClick = {
                        changeMin = ""; changeMax = ""; peMin = ""; peMax = ""
                        yieldMin = ""; capMin = ""; sector = null
                    },
                    modifier = Modifier.padding(top = 4.dp),
                ) { Text(stringResource(R.string.screen_clear)) }
            }

            if (rows.isEmpty()) {
                ToolsMessage(
                    stringResource(if (universe == 0 || market.quotes.isEmpty()) R.string.screen_no_data else R.string.screen_empty),
                    Modifier.padding(top = 12.dp),
                )
            } else {
                rows.forEach { row -> ScreenResultRow(row, onOpen) }
            }
        }
    }
}

@Composable
private fun FilterField(
    label: String,
    text: String,
    modifier: Modifier,
    signed: Boolean = false,
    invalid: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        isError = invalid,
        // A signed field needs a keyboard that can produce the minus sign; the decimal keypad
        // Android offers on API 26 has no sign key.
        keyboardOptions = KeyboardOptions(keyboardType = if (signed) KeyboardType.Text else KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun ScreenResultRow(row: ScreenRow, onOpen: (String) -> Unit) {
    Surface(
        onClick = { onOpen(row.symbol) },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.display, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(row.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Fmt.percent(row.changePercent),
                    style = MaterialTheme.typography.bodyLarge,
                    color = row.changePercent?.let { trendColor(it >= 0.0) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
                val detail = listOfNotNull(
                    row.pe?.let { "P/E " + Fmt.signedNumber(it, 2) },
                    row.yield?.let { fractionPercent(it) },
                    row.marketCap?.let { compactMoney(it, majorCurrency(row.currency)) },
                ).joinToString(" · ")
                Text(
                    detail.ifBlank { Fmt.UNAVAILABLE },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SortOption(option: ScreenSort, current: ScreenSort, modifier: Modifier, onPick: (ScreenSort) -> Unit) {
    Surface(
        onClick = { onPick(option) },
        color = if (option == current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Text(
            stringResource(screenSortLabel(option)),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun screenSortLabel(sort: ScreenSort): Int = when (sort) {
    ScreenSort.CHANGE -> R.string.screen_sort_change
    ScreenSort.PE -> R.string.screen_sort_pe
    ScreenSort.YIELD -> R.string.screen_sort_yield
    ScreenSort.MARKET_CAP -> R.string.screen_sort_market_cap
    ScreenSort.SECTOR -> R.string.screen_sort_sector
    ScreenSort.NAME -> R.string.screen_sort_name
}
