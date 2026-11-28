package io.github.sebytzr16.stockwidget.ui.detail

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.system.ShareCard
import io.github.sebytzr16.stockwidget.ui.DetailUi
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToLong

/** Shares and average cost for the current net position. */
@Composable
fun HoldingSheet(d: DetailUi, q: Quote, onSave: (HoldingInput?) -> Unit, onDismiss: () -> Unit) {
    val existing = d.holding
    val localeTag = rememberSaveable(d.symbol) { Locale.getDefault().toLanguageTag() }
    val locale = Locale.forLanguageTag(localeTag)
    val initialShares = rememberSaveable(d.symbol) {
        existing?.let { Fmt.plainDecimal(it.quantityExact ?: it.shares.toBigDecimal(), locale) }.orEmpty()
    }
    val initialCost = rememberSaveable(d.symbol) {
        existing?.let { Fmt.plainDecimal(it.costInQuoteUnits(q.currency), locale) }.orEmpty()
    }
    var shares by rememberSaveable(d.symbol) { mutableStateOf(initialShares) }
    var cost by rememberSaveable(d.symbol) { mutableStateOf(initialCost) }
    val sharesValue = Fmt.parseDecimal(shares, locale)?.takeIf { it.signum() > 0 && it.toDouble().isFinite() }
    val costValue = Fmt.parseDecimal(cost, locale)?.takeIf { it.signum() >= 0 && it.toDouble().isFinite() }
    val unit = Currencies.unit(q.currency)

    Sheet(onDismiss) {
        SheetTitle(stringResource(R.string.your_position), d.subtitle)
        OutlinedTextField(
            value = shares,
            onValueChange = { shares = it },
            label = { Text(if (q.isCrypto) stringResource(R.string.field_amount, d.unitLabel) else stringResource(R.string.field_shares)) },
            isError = shares.isNotBlank() && sharesValue == null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = cost,
            onValueChange = { cost = it },
            label = { Text(stringResource(if (q.isCrypto) R.string.field_avg_cost_coin else R.string.field_avg_cost)) },
            suffix = { Text(currencyLabel(q.currency)) },
            isError = cost.isNotBlank() && costValue == null,
            supportingText = { Text(stringResource(R.string.field_avg_cost_hint, Fmt.price(q.price, q.currency, q.priceHint))) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        if (sharesValue != null) {
            Text(
                stringResource(R.string.position_value_now, Fmt.money(sharesValue.toDouble() * q.price * unit.factor, unit.major)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (existing != null) {
                TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.remove_position), color = MaterialTheme.colorScheme.error) }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = {
                        val quantity = sharesValue!!
                        val averageCost = costValue!!
                        val originalQuantity = Fmt.parseDecimal(initialShares, locale)
                        val originalCost = Fmt.parseDecimal(initialCost, locale)
                        if (originalQuantity?.compareTo(quantity) == 0 && originalCost?.compareTo(averageCost) == 0) {
                            onDismiss()
                        } else {
                            onSave(HoldingInput(quantity, averageCost, q.currency))
                        }
                    },
                    enabled = sharesValue != null && costValue != null,
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(stringResource(R.string.save)) }
            }
        }
    }
}

/** A new price alert: a price crossing, a move, a new 52-week extreme or a reminder. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertSheet(q: Quote, onCreate: (AlertKind, Double, Int) -> Unit, onDismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(AlertKind.ABOVE) }
    val decimals = Fmt.priceDecimals(q.price, q.priceHint)
    var above by rememberSaveable { mutableStateOf(Fmt.plain(rounded(q.price * 1.05, decimals))) }
    var below by rememberSaveable { mutableStateOf(Fmt.plain(rounded(q.price * 0.95, decimals))) }
    var move by rememberSaveable { mutableStateOf(Fmt.plain(5.0)) }
    var periodMove by rememberSaveable { mutableStateOf(Fmt.plain(5.0)) }
    var periodDaysText by rememberSaveable { mutableStateOf("5") }
    var daysBeforeText by rememberSaveable { mutableStateOf("1") }

    val hasYearHigh = q.yearHigh != null && q.yearHigh > 0.0
    val hasYearLow = q.yearLow != null && q.yearLow > 0.0
    val hasEarnings = q.earningsDate != null && q.earningsDate > 0L
    val hasDividend = q.dividendDate != null && q.dividendDate > 0L
    fun available(k: AlertKind): Boolean = when (k) {
        AlertKind.HIGH_52W -> hasYearHigh
        AlertKind.LOW_52W -> hasYearLow
        AlertKind.EARNINGS -> hasEarnings
        AlertKind.DIVIDEND -> hasDividend
        else -> true
    }
    val kindAvailable = available(kind)

    val text = when (kind) {
        AlertKind.ABOVE -> above
        AlertKind.BELOW -> below
        AlertKind.MOVE -> move
        AlertKind.PCT_PERIOD -> periodMove
        AlertKind.EARNINGS, AlertKind.DIVIDEND -> daysBeforeText
        else -> ""
    }
    val value = Fmt.parse(text)
    val periodDays = periodDaysText.toIntOrNull()
    val daysBefore = daysBeforeText.toIntOrNull()
    val error = when {
        !kindAvailable -> null
        kind == AlertKind.ABOVE -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            value <= q.price -> stringResource(R.string.alert_error_above, q.displaySymbol)
            else -> null
        }
        kind == AlertKind.BELOW -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            value >= q.price -> stringResource(R.string.alert_error_below, q.displaySymbol)
            else -> null
        }
        kind == AlertKind.MOVE -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            value > 100.0 -> stringResource(R.string.alert_error_move)
            else -> null
        }
        kind == AlertKind.PCT_PERIOD -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            value > 100.0 -> stringResource(R.string.alert_error_move)
            periodDays == null || periodDays !in 1..30 -> stringResource(R.string.alert_error_days)
            else -> null
        }
        kind == AlertKind.EARNINGS || kind == AlertKind.DIVIDEND -> when {
            text.isBlank() -> null
            daysBefore == null || daysBefore !in 1..30 -> stringResource(R.string.alert_error_days)
            else -> null
        }
        else -> null
    }
    val valid = kindAvailable && when (kind) {
        AlertKind.ABOVE -> value != null && value > 0.0 && value > q.price
        AlertKind.BELOW -> value != null && value > 0.0 && value < q.price
        AlertKind.MOVE -> value != null && value > 0.0 && value <= 100.0
        AlertKind.PCT_PERIOD -> value != null && value > 0.0 && value <= 100.0 && periodDays != null && periodDays in 1..30
        AlertKind.HIGH_52W -> hasYearHigh
        AlertKind.LOW_52W -> hasYearLow
        AlertKind.EARNINGS -> hasEarnings && daysBefore != null && daysBefore in 1..30
        AlertKind.DIVIDEND -> hasDividend && daysBefore != null && daysBefore in 1..30
    }

    Sheet(onDismiss) {
        SheetTitle(
            stringResource(R.string.new_alert),
            stringResource(R.string.alert_now, q.displaySymbol, Fmt.price(q.price, q.currency, q.priceHint)),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AlertKind.entries.forEach { option ->
                val availableNow = available(option)
                val label = alertKindLabel(option)
                val reason = if (availableNow) null else when (option) {
                    AlertKind.EARNINGS -> stringResource(R.string.alert_date_unknown, stringResource(R.string.earnings))
                    AlertKind.DIVIDEND -> stringResource(R.string.alert_date_unknown, stringResource(R.string.dividend))
                    else -> stringResource(R.string.alert_52w_unavailable)
                }
                FilterChip(
                    selected = kind == option,
                    // No cached data means the option cannot be chosen, not a live alert that
                    // would silently never fire.
                    enabled = availableNow,
                    onClick = { kind = option },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                    modifier = if (reason == null) Modifier else Modifier.semantics {
                        contentDescription = "$label. $reason"
                    },
                )
            }
        }
        if (!hasEarnings || !hasDividend) {
            Text(
                stringResource(R.string.alert_reminders_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        when {
            !kindAvailable -> Text(
                when (kind) {
                    AlertKind.EARNINGS -> stringResource(R.string.alert_date_unknown, stringResource(R.string.earnings))
                    AlertKind.DIVIDEND -> stringResource(R.string.alert_date_unknown, stringResource(R.string.dividend))
                    else -> stringResource(R.string.alert_52w_unavailable)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            kind == AlertKind.HIGH_52W || kind == AlertKind.LOW_52W -> Text(
                stringResource(
                    if (kind == AlertKind.HIGH_52W) R.string.alert_hint_high else R.string.alert_hint_low,
                    q.displaySymbol,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            kind == AlertKind.EARNINGS || kind == AlertKind.DIVIDEND -> OutlinedTextField(
                value = daysBeforeText,
                onValueChange = { daysBeforeText = it },
                label = { Text(stringResource(R.string.field_days_before)) },
                isError = error != null,
                supportingText = { Text(error ?: stringResource(R.string.alert_hint_reminder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
            else -> {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        when (kind) {
                            AlertKind.ABOVE -> above = it
                            AlertKind.BELOW -> below = it
                            AlertKind.MOVE -> move = it
                            AlertKind.PCT_PERIOD -> periodMove = it
                            else -> Unit
                        }
                    },
                    label = { Text(stringResource(if (kind == AlertKind.ABOVE || kind == AlertKind.BELOW) R.string.field_price else R.string.field_move)) },
                    suffix = { Text(if (kind == AlertKind.ABOVE || kind == AlertKind.BELOW) currencyLabel(q.currency) else "%") },
                    isError = error != null,
                    supportingText = {
                        Text(
                            error ?: when (kind) {
                                AlertKind.MOVE -> stringResource(R.string.alert_hint_move, q.displaySymbol)
                                AlertKind.PCT_PERIOD -> stringResource(R.string.alert_hint_period, q.displaySymbol)
                                else -> stringResource(R.string.alert_hint_price)
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
                if (kind == AlertKind.PCT_PERIOD) {
                    OutlinedTextField(
                        value = periodDaysText,
                        onValueChange = { periodDaysText = it },
                        label = { Text(stringResource(R.string.field_period_days)) },
                        isError = error != null,
                        supportingText = { Text(error ?: stringResource(R.string.alert_hint_period_days)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = {
                    val days = when (kind) {
                        AlertKind.PCT_PERIOD -> periodDays ?: 0
                        AlertKind.EARNINGS, AlertKind.DIVIDEND -> daysBefore ?: 0
                        else -> 0
                    }
                    onCreate(kind, value ?: 0.0, days)
                },
                enabled = valid,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(stringResource(R.string.create_alert))
            }
        }
    }
}

@Composable
private fun alertKindLabel(kind: AlertKind): String = stringResource(
    when (kind) {
        AlertKind.ABOVE -> R.string.alert_kind_above
        AlertKind.BELOW -> R.string.alert_kind_below
        AlertKind.MOVE -> R.string.alert_kind_move
        AlertKind.PCT_PERIOD -> R.string.alert_kind_period
        AlertKind.HIGH_52W -> R.string.alert_kind_high
        AlertKind.LOW_52W -> R.string.alert_kind_low
        AlertKind.EARNINGS -> R.string.alert_kind_earnings
        AlertKind.DIVIDEND -> R.string.alert_kind_dividend
    }
)

/** Share as an image card or text, or copy the text. */
@Composable
fun ShareSheet(q: Quote, onCopied: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = LocalPalette.current.dark
    Sheet(onDismiss) {
        SheetTitle(stringResource(R.string.share_title, q.displaySymbol), ShareCard.text(context, q))
        ShareOption(R.drawable.ic_image, stringResource(R.string.share_image), stringResource(R.string.share_image_hint)) {
            scope.launch {
                runCatching { ShareCard.shareImage(context, q, q.intraday, dark) }
                onDismiss()
            }
        }
        ShareOption(R.drawable.ic_share, stringResource(R.string.share_as_text), null) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ShareCard.text(context, q))
            runCatching { context.startActivity(Intent.createChooser(send, null)) }
            onDismiss()
        }
        ShareOption(R.drawable.ic_copy, stringResource(R.string.copy_text), null) {
            ShareCard.copyText(context, q)
            onCopied()
            onDismiss()
        }
    }
}

@Composable
private fun ShareOption(@DrawableRes icon: Int, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(icon, null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LocalPalette.current.sheet,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), content = content)
    }
}

@Composable
private fun SheetTitle(title: String, subtitle: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
    Text(
        subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
    )
}

/** The unit a price field is typed in: the quote currency, with London pence shown as GBX. */
private fun currencyLabel(code: String): String = when (code) {
    "GBp" -> "GBX"
    "ZAc" -> "ZAC"
    else -> code
}

private fun rounded(value: Double, decimals: Int): Double {
    val f = 10.0.pow(decimals.coerceIn(0, 10))
    return (value * f).roundToLong() / f
}
