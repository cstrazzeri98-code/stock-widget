package io.github.sebytzr16.stockwidget.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.CurrencyConversion
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Converts an amount between the currencies whose rates are already cached, via cross rates. */
@Composable
fun ConverterScreen(vm: AppViewModel, onBack: () -> Unit) {
    val market by vm.market.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val home = user.settings.homeCurrency.ifBlank { "USD" }.uppercase(Locale.ROOT)
    val currencies = remember(market.fx, home) { CurrencyConversion.available(market.fx, home) }
    var amountText by rememberSaveable { mutableStateOf("1") }
    // Start on the home currency and the first currency it can actually reach, so the screen never
    // opens on an unavailable pair. Selections are revalidated when the cached rates change.
    val defaultTarget = remember(market.fx, home) {
        currencies.firstOrNull { it != home && CurrencyConversion.rate(market.fx, home, it) != null }
            ?: currencies.firstOrNull { it != home } ?: home
    }
    var from by rememberSaveable(home) { mutableStateOf(home) }
    var to by rememberSaveable(home) { mutableStateOf(defaultTarget) }
    LaunchedEffect(currencies, home) {
        if (from !in currencies) from = home
        if (to !in currencies || to == from) {
            to = currencies.firstOrNull { it != from && CurrencyConversion.rate(market.fx, from, it) != null }
                ?: currencies.firstOrNull { it != from } ?: from
        }
    }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }

    val amount = Fmt.parseDecimal(amountText)
    val malformed = amountText.isNotBlank() && amount == null
    val rate = CurrencyConversion.rate(market.fx, from, to)
    val result = if (amount == null) null else CurrencyConversion.convert(amount, from, to, market.fx)
    val rateAt = CurrencyConversion.rateAt(market.fxAt, market.fx, from, to)

    ToolsScaffold(stringResource(R.string.converter_title), onBack) { padding ->
        ToolsPage(padding) {
            SectionCard(Modifier.padding(top = 8.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(stringResource(R.string.converter_amount)) },
                    singleLine = true,
                    isError = malformed,
                    supportingText = if (malformed) {
                        { Text(stringResource(R.string.converter_amount_invalid)) }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CurrencyPickerButton(from, Modifier.weight(1f)) { picking = "from" }
                    IconButton(onClick = { val old = from; from = to; to = old }) {
                        AppIcon(R.drawable.ic_refresh, stringResource(R.string.converter_swap))
                    }
                    CurrencyPickerButton(to, Modifier.weight(1f)) { picking = "to" }
                }
                Text(
                    stringResource(R.string.converter_result),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 20.dp),
                )
                Text(
                    if (result == null) Fmt.UNAVAILABLE else Fmt.money(result.toDouble(), to),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    if (rate == null) stringResource(R.string.converter_no_rate)
                    else stringResource(R.string.converter_rate, Fmt.number(rate, 6), from, to),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    if (rateAt == null) stringResource(R.string.converter_rate_unknown)
                    else stringResource(R.string.converter_rate_asof, formatTime(rateAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            ToolsFootnote(stringResource(R.string.converter_footnote))
        }
    }

    picking?.let { which ->
        CurrencyChooser(
            current = if (which == "from") from else to,
            currencies = currencies,
            onPick = { code ->
                if (which == "from") from = code else to = code
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun CurrencyPickerButton(code: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier) {
        Text(code, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
    }
}

@Composable
private fun CurrencyChooser(
    current: String,
    currencies: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.converter_currency)) },
        text = {
            if (currencies.isEmpty()) {
                ToolsMessage(stringResource(R.string.converter_no_currencies))
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(currencies) { code ->
                        CurrencyOption(code, selected = code == current) { onPick(code) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CurrencyOption(code: String, selected: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                code,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selected) AppIcon(R.drawable.ic_check, null, Modifier.width(20.dp))
        }
    }
}

private val TIME_FORMAT = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())

private fun formatTime(epochMillis: Long): String = TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis))
