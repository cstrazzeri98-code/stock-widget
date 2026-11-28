package io.github.sebytzr16.stockwidget.ui.transactions

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionDraft
import io.github.sebytzr16.stockwidget.core.ledger.TransactionDraftError
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.errors
import io.github.sebytzr16.stockwidget.core.ledger.previewEditPosition
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Types the manual editor offers; corrections and adjustments stay internal. */
val EDITOR_TYPES = listOf(
    TransactionType.BUY,
    TransactionType.SELL,
    TransactionType.DIVIDEND,
    TransactionType.FEE,
    TransactionType.SPLIT,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditor(
    history: List<Transaction>,
    initial: Transaction?,
    defaultSymbol: String,
    defaultCurrency: String,
    readOnly: Boolean,
    onSave: (TransactionDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = rememberLocale()
    val key = initial?.id ?: "new"
    val initialType = initial?.type?.takeIf { it in EDITOR_TYPES } ?: TransactionType.BUY
    var symbol by rememberSaveable(key) { mutableStateOf(initial?.symbol ?: defaultSymbol) }
    var type by rememberSaveable(key) { mutableStateOf(initialType) }
    var tradeTime by rememberSaveable(key) { mutableStateOf(initial?.tradeTime ?: System.currentTimeMillis()) }
    var quantity by rememberSaveable(key) {
        mutableStateOf(initial?.quantity?.let { Fmt.plainDecimal(it, locale) }.orEmpty())
    }
    var price by rememberSaveable(key) {
        mutableStateOf(initial?.unitPrice?.let { Fmt.plainDecimal(it, locale) }.orEmpty())
    }
    var currency by rememberSaveable(key) { mutableStateOf(initial?.currency ?: defaultCurrency) }
    var fees by rememberSaveable(key) {
        mutableStateOf(initial?.fees?.takeIf { it.signum() != 0 }?.let { Fmt.plainDecimal(it, locale) }.orEmpty())
    }
    var fx by rememberSaveable(key) {
        mutableStateOf(initial?.fxRate?.let { Fmt.plainDecimal(it, locale) }.orEmpty())
    }
    var note by rememberSaveable(key) { mutableStateOf(initial?.note.orEmpty()) }

    val quantityValue = parseAmount(quantity, locale)
    val priceValue = parseAmount(price, locale)
    val feesValue = if (fees.isBlank()) BigDecimal.ZERO else parseAmount(fees, locale)
    val fxValue = if (fx.isBlank()) null else parseAmount(fx, locale)
    val draft = TransactionDraft(
        symbol = symbol.trim(),
        type = type,
        tradeTime = tradeTime,
        quantity = quantityValue,
        unitPrice = priceValue,
        currency = currency.trim(),
        fees = feesValue ?: BigDecimal.ZERO,
        fxRate = fxValue,
        note = note.trim().takeIf { it.isNotEmpty() },
    )
    val errors = draft.errors().toMutableSet()
    if (fees.isNotBlank() && feesValue == null) errors += TransactionDraftError.FEES_NEGATIVE
    if (fx.isNotBlank() && fxValue == null) errors += TransactionDraftError.FX_INVALID
    // The row being edited is already part of [history]; the preview must not count it twice.
    val preview = if (errors.isEmpty()) previewEditPosition(history, initial?.id, draft) else null
    val valid = errors.isEmpty() && !readOnly

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LocalPalette.current.sheet,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.transaction_new else R.string.transaction_edit),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                stringResource(R.string.transaction_editor_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            OutlinedTextField(
                value = symbol,
                onValueChange = { symbol = it },
                label = { Text(stringResource(R.string.transaction_symbol)) },
                enabled = initial == null,
                singleLine = true,
                isError = TransactionDraftError.SYMBOL_REQUIRED in errors,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EDITOR_TYPES.forEach { option ->
                    FilterChip(
                        selected = option == type,
                        onClick = { type = option },
                        label = { Text(typeLabel(option)) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    pickDate(context, tradeTime) { tradeTime = it }
                }) {
                    Text(stringResource(R.string.transaction_date_value, formatDate(tradeTime)))
                }
                TextButton(onClick = {
                    pickTime(context, tradeTime) { tradeTime = it }
                }) {
                    Text(stringResource(R.string.transaction_time_value, formatTime(tradeTime)))
                }
            }
            OutlinedTextField(
                value = quantity,
                onValueChange = { quantity = it },
                label = { Text(stringResource(R.string.transaction_quantity)) },
                singleLine = true,
                isError = errors.any {
                    it == TransactionDraftError.QUANTITY_REQUIRED || it == TransactionDraftError.QUANTITY_POSITIVE
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = price,
                onValueChange = { price = it },
                label = { Text(stringResource(if (type == TransactionType.FEE) R.string.transaction_fee_amount else R.string.transaction_unit_price)) },
                singleLine = true,
                isError = errors.any {
                    it == TransactionDraftError.PRICE_REQUIRED || it == TransactionDraftError.PRICE_NEGATIVE
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = currency,
                onValueChange = { currency = it },
                label = { Text(stringResource(R.string.transaction_currency)) },
                singleLine = true,
                isError = TransactionDraftError.CURRENCY_REQUIRED in errors,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = fees,
                    onValueChange = { fees = it },
                    label = { Text(stringResource(R.string.transaction_fees)) },
                    singleLine = true,
                    isError = TransactionDraftError.FEES_NEGATIVE in errors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = fx,
                    onValueChange = { fx = it },
                    label = { Text(stringResource(R.string.transaction_fx)) },
                    singleLine = true,
                    isError = TransactionDraftError.FX_INVALID in errors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                )
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.transaction_note)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            errorMessage(errors)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.transaction_preview), style = MaterialTheme.typography.titleSmall)
                    if (preview == null) {
                        Text(
                            stringResource(R.string.transaction_preview_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            stringResource(
                                R.string.transaction_preview_position,
                                Fmt.plainDecimal(preview.quantity, locale),
                                Fmt.money(preview.averageCost.toDouble(), preview.currency.ifBlank { currency }),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (readOnly) {
                Text(
                    stringResource(R.string.transaction_read_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = { onSave(draft) },
                    enabled = valid,
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(stringResource(R.string.save)) }
            }
        }
    }
}

@Composable
private fun rememberLocale(): Locale = androidx.compose.runtime.remember { Locale.getDefault() }

@Composable
private fun typeLabel(type: TransactionType): String = stringResource(
    when (type) {
        TransactionType.BUY -> R.string.transaction_type_buy
        TransactionType.SELL -> R.string.transaction_type_sell
        TransactionType.DIVIDEND -> R.string.transaction_type_dividend
        TransactionType.FEE -> R.string.transaction_type_fee
        TransactionType.SPLIT -> R.string.transaction_type_split
        TransactionType.OPENING_BALANCE -> R.string.transaction_type_opening
        TransactionType.CORRECTION -> R.string.transaction_type_correction
        TransactionType.POSITION_ADJUSTMENT -> R.string.transaction_type_adjustment
    },
)

@Composable
private fun errorMessage(errors: Set<TransactionDraftError>): String? = when {
    errors.isEmpty() -> null
    TransactionDraftError.SYMBOL_REQUIRED in errors -> stringResource(R.string.error_transaction_symbol)
    TransactionDraftError.QUANTITY_REQUIRED in errors || TransactionDraftError.QUANTITY_POSITIVE in errors ->
        stringResource(R.string.error_transaction_quantity)
    TransactionDraftError.PRICE_REQUIRED in errors -> stringResource(R.string.error_transaction_price)
    TransactionDraftError.PRICE_NEGATIVE in errors -> stringResource(R.string.error_transaction_price_negative)
    TransactionDraftError.FEES_NEGATIVE in errors -> stringResource(R.string.error_transaction_fees)
    TransactionDraftError.FX_INVALID in errors -> stringResource(R.string.error_transaction_fx)
    TransactionDraftError.CURRENCY_REQUIRED in errors -> stringResource(R.string.error_transaction_currency)
    TransactionDraftError.AMOUNT_REQUIRED in errors -> stringResource(R.string.error_transaction_amount)
    else -> null
}

private fun parseAmount(text: String, locale: Locale): BigDecimal? =
    if (text.isBlank()) null else Fmt.parseDecimal(text, locale)

private fun formatDate(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

private fun formatTime(millis: Long): String =
    DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

private fun pickDate(context: android.content.Context, current: Long, onPick: (Long) -> Unit) {
    val zoned = Instant.ofEpochMilli(current).atZone(ZoneId.systemDefault())
    DatePickerDialog(
        context,
        { _, year, month, day ->
            val time = zoned.toLocalTime()
            onPick(LocalDate.of(year, month + 1, day).atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        },
        zoned.year,
        zoned.monthValue - 1,
        zoned.dayOfMonth,
    ).show()
}

private fun pickTime(context: android.content.Context, current: Long, onPick: (Long) -> Unit) {
    val zoned = Instant.ofEpochMilli(current).atZone(ZoneId.systemDefault())
    TimePickerDialog(
        context,
        { _, hour, minute ->
            val date = zoned.toLocalDate()
            onPick(LocalDate.from(date).atTime(LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        },
        zoned.hour,
        zoned.minute,
        true,
    ).show()
}
