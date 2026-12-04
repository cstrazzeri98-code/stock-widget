package io.github.sebytzr16.stockwidget.ui.components.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.chart.CandleColors
import io.github.sebytzr16.stockwidget.core.chart.ChartGrid
import io.github.sebytzr16.stockwidget.core.chart.ChartStyle
import java.util.Locale

private enum class StyleColor(val title: Int, val optional: Boolean = false) {
    BODY_UP(R.string.chart_body_up),
    BODY_DOWN(R.string.chart_body_down),
    BORDER_UP(R.string.chart_border_up),
    BORDER_DOWN(R.string.chart_border_down),
    WICK_UP(R.string.chart_wick_up),
    WICK_DOWN(R.string.chart_wick_down),
    BACKGROUND(R.string.chart_background, optional = true),
    CROSSHAIR(R.string.chart_crosshair, optional = true),
}

private fun Int?.toHex(): String = this?.let { String.format(Locale.ROOT, "%06X", it and 0xFFFFFF) }.orEmpty()

private fun String.toChartColor(): Int? = removePrefix("#")
    .takeIf { hex -> hex.length == 6 && hex.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' } }
    ?.toIntOrNull(16)?.or(0xFF000000.toInt())

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChartStyleSheet(initial: ChartStyle, comparing: Boolean, onSave: (ChartStyle) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    val colors = remember {
        mutableStateListOf(
            initial.body.up.toHex(), initial.body.down.toHex(),
            initial.border.up.toHex(), initial.border.down.toHex(),
            initial.wick.up.toHex(), initial.wick.down.toHex(),
            initial.background.toHex(), initial.crosshair.toHex(),
        )
    }
    val parsed = colors.map { it.toChartColor() }
    val valid = StyleColor.entries.all { field ->
        parsed[field.ordinal] != null || (field.optional && colors[field.ordinal].isEmpty())
    }
    fun applyPreset(preset: CandleColors) {
        for (index in 0 until StyleColor.BACKGROUND.ordinal step 2) {
            colors[index] = preset.up.toHex()
            colors[index + 1] = preset.down.toHex()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chart_style), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(
                    enabled = valid,
                    onClick = {
                        fun pair(up: StyleColor, down: StyleColor) = CandleColors(
                            requireNotNull(parsed[up.ordinal]), requireNotNull(parsed[down.ordinal]),
                        )
                        onSave(
                            draft.copy(
                                body = pair(StyleColor.BODY_UP, StyleColor.BODY_DOWN),
                                border = pair(StyleColor.BORDER_UP, StyleColor.BORDER_DOWN),
                                wick = pair(StyleColor.WICK_UP, StyleColor.WICK_DOWN),
                                background = parsed[StyleColor.BACKGROUND.ordinal],
                                crosshair = parsed[StyleColor.CROSSHAIR.ordinal],
                            ),
                        )
                        onDismiss()
                    },
                ) { Text(stringResource(R.string.done)) }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (comparing) {
                    Text(
                        stringResource(R.string.chart_style_single_symbol),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ChartStyleSwitch(R.string.chart_bollinger, draft.bollinger, enabled = !comparing) { draft = draft.copy(bollinger = it) }
                ChartStyleSwitch(R.string.chart_rsi, draft.rsi, enabled = !comparing) { draft = draft.copy(rsi = it) }
                ChartStyleSwitch(R.string.chart_macd, draft.macd, enabled = !comparing) { draft = draft.copy(macd = it) }
                ChartStyleSwitch(R.string.chart_logarithmic, draft.logarithmic, enabled = !comparing) { draft = draft.copy(logarithmic = it) }
                ChartStyleSwitch(R.string.chart_adjusted_prices, draft.adjustedPrices, enabled = !comparing) { draft = draft.copy(adjustedPrices = it) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { applyPreset(ChartStyle.CLASSIC) }) {
                        Text(stringResource(R.string.chart_preset_classic))
                    }
                    TextButton(onClick = { applyPreset(ChartStyle.MONO) }) { Text(stringResource(R.string.chart_preset_mono)) }
                    TextButton(onClick = { applyPreset(ChartStyle.HIGH_CONTRAST) }) {
                        Text(stringResource(R.string.chart_preset_contrast))
                    }
                }
                ChartStyleSwitch(R.string.chart_hollow_up, draft.hollowUp) { draft = draft.copy(hollowUp = it) }
                Text(stringResource(R.string.chart_grid), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChartGrid.entries.forEach { grid ->
                        val title = when (grid) {
                            ChartGrid.NONE -> R.string.chart_grid_none
                            ChartGrid.HORIZONTAL -> R.string.chart_grid_horizontal
                            ChartGrid.BOTH -> R.string.chart_grid_both
                        }
                        FilterChip(selected = draft.grid == grid, onClick = { draft = draft.copy(grid = grid) }, label = {
                            Text(stringResource(title))
                        })
                    }
                }
                ChartStyleSwitch(R.string.chart_last_price_line, draft.lastPriceLine) { draft = draft.copy(lastPriceLine = it) }
                ChartStyleSwitch(R.string.chart_last_price_label, draft.lastPriceLabel) { draft = draft.copy(lastPriceLabel = it) }
                Text(stringResource(R.string.chart_hex_hint), style = MaterialTheme.typography.bodySmall)
                for (field in StyleColor.entries) {
                    val index = field.ordinal
                    OutlinedTextField(
                        value = colors[index],
                        onValueChange = { if (it.length <= 7) colors[index] = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(field.title)) },
                        placeholder = if (field.optional) ({ Text(stringResource(R.string.chart_follow_theme)) }) else null,
                        trailingIcon = if (parsed[index] == null) null else ({
                            Box(Modifier.size(20.dp).background(Color(requireNotNull(parsed[index])), CircleShape))
                        }),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        isError = parsed[index] == null && !(field.optional && colors[index].isEmpty()),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartStyleSwitch(title: Int, checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title))
        Spacer(Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
