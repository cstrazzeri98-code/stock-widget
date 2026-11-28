package io.github.sebytzr16.stockwidget.ui.recurring

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.HolidayPolicy
import io.github.sebytzr16.stockwidget.core.ledger.RecordingMode
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.recurring.calendar
import io.github.sebytzr16.stockwidget.core.recurring.hasTradingCurrency
import io.github.sebytzr16.stockwidget.data.Repository
import io.github.sebytzr16.stockwidget.ui.components.SwitchRow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import java.util.UUID

private enum class CadenceChoice(@param:StringRes val label: Int) {
    DAILY(R.string.recurring_daily), WEEKLY(R.string.recurring_weekly), BIWEEKLY(R.string.recurring_biweekly),
    MONTHLY(R.string.recurring_monthly), CUSTOM(R.string.recurring_custom)
}

private fun Cadence.choice() = when (this) {
    Cadence.Daily -> CadenceChoice.DAILY
    Cadence.Weekly -> CadenceChoice.WEEKLY
    Cadence.Biweekly -> CadenceChoice.BIWEEKLY
    Cadence.Monthly -> CadenceChoice.MONTHLY
    is Cadence.Custom -> CadenceChoice.CUSTOM
}

@Composable
internal fun cadenceText(cadence: Cadence): String = if (cadence is Cadence.Custom) {
    stringResource(R.string.recurring_every_days, cadence.days)
} else stringResource(cadence.choice().label)

private fun RecordingMode.label() = when (this) {
    RecordingMode.CONFIRM -> R.string.recurring_mode_confirm
    RecordingMode.AUTO_ESTIMATE -> R.string.recurring_mode_auto
}

@Composable
internal fun modeText(mode: RecordingMode) = stringResource(mode.label())

private fun HolidayPolicy.label() = when (this) {
    HolidayPolicy.NEXT -> R.string.recurring_next
    HolidayPolicy.PREVIOUS -> R.string.recurring_previous
    HolidayPolicy.SKIP -> R.string.recurring_skip
}

@Composable
internal fun PlanEditor(repo: Repository, initial: RecurringPlan?, home: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var symbol by rememberSaveable { mutableStateOf(initial?.symbol.orEmpty()) }
    var market by remember { mutableStateOf(initial?.market) }
    var resolvedSymbol by remember { mutableStateOf(initial?.symbol.takeIf { initial?.market != null }) }
    var choice by rememberSaveable { mutableStateOf(initial?.cadence?.choice() ?: CadenceChoice.MONTHLY) }
    var days by rememberSaveable { mutableStateOf((initial?.cadence as? Cadence.Custom)?.days?.toString().orEmpty()) }
    var start by rememberSaveable { mutableStateOf((initial?.startDate ?: LocalDate.now()).toString()) }
    var end by rememberSaveable { mutableStateOf(initial?.endDate?.toString().orEmpty()) }
    var zone by rememberSaveable { mutableStateOf(initial?.zone?.id.orEmpty()) }
    var expected by rememberSaveable { mutableStateOf(initial?.expectedTime?.toString() ?: "12:00") }
    var fixedShares by rememberSaveable { mutableStateOf(initial?.shares != null) }
    var amount by rememberSaveable { mutableStateOf((initial?.shares ?: initial?.amountCash)?.toPlainString().orEmpty()) }
    var funding by rememberSaveable { mutableStateOf(initial?.fundingCurrency ?: home) }
    var fees by rememberSaveable { mutableStateOf(initial?.estimatedFees?.toPlainString() ?: "0") }
    var scale by rememberSaveable { mutableStateOf(initial?.fractionalScale?.toString() ?: "4") }
    var holiday by rememberSaveable { mutableStateOf(initial?.holidayPolicy ?: HolidayPolicy.NEXT) }
    var mode by rememberSaveable { mutableStateOf(initial?.mode ?: RecordingMode.CONFIRM) }
    var closeFallback by rememberSaveable { mutableStateOf(initial?.allowCloseFallback ?: false) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }

    val ticker = symbol.trim().uppercase(Locale.ROOT)
    suspend fun resolve(resetZone: Boolean): Boolean {
        val found = if (resolvedSymbol == ticker && market?.hasTradingCurrency() == true) market
        else repo.recurringMarket(ticker)
        if (found == null) {
            error = R.string.recurring_symbol_unavailable
            return false
        }
        if (!found.hasTradingCurrency()) {
            error = R.string.recurring_currency_unavailable
            return false
        }
        market = found
        resolvedSymbol = ticker
        if (resetZone || zone.isBlank()) zone = found.zone.id
        return true
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(if (initial == null) R.string.recurring_add else R.string.recurring_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RecurringField(symbol, { symbol = it }, R.string.recurring_symbol, !busy)
                TextButton(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try { resolve(resetZone = true) } finally { busy = false }
                        }
                    },
                    enabled = ticker.isNotEmpty() && !busy,
                ) { Text(stringResource(R.string.recurring_lookup)) }
                if (resolvedSymbol == ticker) market?.let { instrument ->
                    val unknown = stringResource(R.string.recurring_unknown)
                    Text(stringResource(
                        R.string.recurring_instrument_details,
                        instrument.exchange.ifBlank { unknown },
                        instrument.currency.ifBlank { unknown },
                    ))
                    if (instrument.calendar()?.holidaysCovered == false) {
                        Text(stringResource(R.string.recurring_limited_calendar))
                    }
                }
                RecurringMenu(R.string.recurring_cadence, choice, CadenceChoice.entries, { it.label }, !busy) { choice = it }
                if (choice == CadenceChoice.CUSTOM) RecurringField(days, { days = it }, R.string.recurring_interval, !busy)
                RecurringField(start, { start = it }, R.string.recurring_start, !busy)
                RecurringField(end, { end = it }, R.string.recurring_end, !busy)
                RecurringField(zone, { zone = it }, R.string.recurring_zone, !busy)
                RecurringField(expected, { expected = it }, R.string.recurring_time, !busy)
                SwitchRow(stringResource(R.string.recurring_use_shares), null, fixedShares, enabled = !busy) {
                    fixedShares = it
                    amount = ""
                }
                RecurringField(
                    amount, { amount = it }, if (fixedShares) R.string.recurring_quantity else R.string.recurring_cash, !busy,
                )
                RecurringField(funding, { funding = it }, R.string.recurring_funding, !busy)
                RecurringField(fees, { fees = it }, R.string.recurring_estimated_fees, !busy)
                RecurringField(scale, { scale = it }, R.string.recurring_scale, !busy)
                // Daily plans buy on every trading day already, so another session would only duplicate that day.
                if (choice != CadenceChoice.DAILY) {
                    RecurringMenu(R.string.recurring_holiday, holiday, HolidayPolicy.entries, { it.label() }, !busy) { holiday = it }
                }
                RecurringMenu(R.string.recurring_mode, mode, RecordingMode.entries, { it.label() }, !busy) { mode = it }
                SwitchRow(stringResource(R.string.recurring_allow_close), null, closeFallback, enabled = !busy) {
                    closeFallback = it
                }
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && ticker.isNotEmpty(),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val newInstrument = initial != null && initial.symbol != ticker
                            if (!resolve(resetZone = newInstrument && zone == initial?.zone?.id)) return@launch
                            val valid = runCatching {
                                val rule = when (choice) {
                                    CadenceChoice.DAILY -> Cadence.Daily
                                    CadenceChoice.WEEKLY -> Cadence.Weekly
                                    CadenceChoice.BIWEEKLY -> Cadence.Biweekly
                                    CadenceChoice.MONTHLY -> Cadence.Monthly
                                    CadenceChoice.CUSTOM -> Cadence.Custom(days.trim().toInt())
                                }
                                val value = requireNotNull(amount.recurringDecimal())
                                RecurringPlan(
                                    id = initial?.id ?: UUID.randomUUID().toString(),
                                    symbol = ticker,
                                    cadence = rule,
                                    startDate = LocalDate.parse(start.trim()),
                                    endDate = end.trim().takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                                    zone = ZoneId.of(zone.trim()),
                                    expectedTime = LocalTime.parse(expected.trim()),
                                    amountCash = value.takeUnless { fixedShares },
                                    shares = value.takeIf { fixedShares },
                                    fundingCurrency = requireNotNull(funding.currencyCode()),
                                    fractionalScale = scale.trim().toInt().also { require(it in 0..18) },
                                    holidayPolicy = holiday,
                                    paused = initial?.paused ?: false,
                                    mode = mode,
                                    allowCloseFallback = closeFallback,
                                    estimatedFees = requireNotNull(fees.recurringDecimal()),
                                    market = market,
                                    resumeAt = initial?.resumeAt,
                                )
                            }.getOrNull()
                            when {
                                valid == null -> error = R.string.recurring_invalid_plan
                                valid == initial -> onDismiss()
                                repo.saveRecurringPlan(valid, initial) -> onDismiss()
                                else -> error = R.string.recurring_write_failed
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun RecurringField(value: String, onValue: (String) -> Unit, @StringRes label: Int, enabled: Boolean) {
    OutlinedTextField(
        value = value, onValueChange = onValue, enabled = enabled, label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
    )
}

@Composable
private fun <T> RecurringMenu(
    @StringRes label: Int, value: T, choices: List<T>, choiceLabel: (T) -> Int, enabled: Boolean, onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = enabled) {
            Text(stringResource(R.string.recurring_menu, stringResource(label), stringResource(choiceLabel(value))))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(stringResource(choiceLabel(choice))) }, onClick = {
                    onPick(choice)
                    open = false
                })
            }
        }
    }
}

private val decimalPattern = Regex("""(?:\d{1,36}(?:\.\d{0,36})?|\.\d{1,36})""")
internal fun String.recurringDecimal(): BigDecimal? = trim().takeIf(decimalPattern::matches)?.toBigDecimalOrNull()

internal fun String.currencyCode(): String? = trim().uppercase(Locale.ROOT).let { code ->
    runCatching { Currency.getInstance(code).currencyCode }.getOrNull()
}
