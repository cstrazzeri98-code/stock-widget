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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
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
import io.github.sebytzr16.stockwidget.core.PORTFOLIO_SYMBOL
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.alerts.AlertEngine
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.system.ShareCard
import io.github.sebytzr16.stockwidget.ui.DetailUi
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.SwitchRow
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

/** The id of an alert that is about to be created; the repository replaces it with a real one. */
internal const val NEW_ALERT_ID = -1L

/**
 * Creates a new price alert, or edits [initial] in place. The saved alert keeps the initial
 * alert's id, so editing never creates a duplicate. [initial] null creates a new alert.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertSheet(
    q: Quote,
    initial: PriceAlert? = null,
    onSave: (PriceAlert) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    // The kinds this sheet offers. The detail screen shows per-symbol alerts; the portfolio
    // screen passes only the whole-portfolio kinds, with a synthetic quote for the total.
    kinds: List<AlertKind> = AlertKind.entries.filterNot { it.isPortfolio },
    // Hides the portfolio total in the sheet header when the user has hidden balances.
    privacyMask: Boolean = false,
) {
    val key = initial?.id
    var confirmDelete by rememberSaveable(key) { mutableStateOf(false) }
    // A missing or unusable cached quote must not block editing a stored alert: the trigger
    // values come from the alert itself, and only the price-dependent hints and checks wait.
    val priceKnown = q.hasPrice
    val decimals = Fmt.priceDecimals(q.price, q.priceHint)
    fun defaultPriceText(factor: Double) = if (priceKnown) Fmt.plain(rounded(q.price * factor, decimals)) else ""
    val initialKind = initial?.kind
    // The portfolio kinds reuse the price/move fields: "above 1000" is a value threshold and
    // "moves ±5%" is the same daily-move rule, just measured on the whole portfolio.
    fun initialValue(vararg matches: AlertKind): String? =
        initial?.takeIf { it.kind in matches }?.let { Fmt.plain(it.value) }
    var kind by rememberSaveable(key) { mutableStateOf(initialKind ?: kinds.first()) }
    var above by rememberSaveable(key) {
        mutableStateOf(initialValue(AlertKind.ABOVE, AlertKind.PORTFOLIO_ABOVE) ?: defaultPriceText(1.05))
    }
    var below by rememberSaveable(key) {
        mutableStateOf(initialValue(AlertKind.BELOW, AlertKind.PORTFOLIO_BELOW) ?: defaultPriceText(0.95))
    }
    var move by rememberSaveable(key) {
        mutableStateOf(initialValue(AlertKind.MOVE, AlertKind.PORTFOLIO_MOVE) ?: Fmt.plain(5.0))
    }
    var periodMove by rememberSaveable(key) {
        mutableStateOf(if (initialKind == AlertKind.PCT_PERIOD) Fmt.plain(initial!!.value) else Fmt.plain(5.0))
    }
    var volumeText by rememberSaveable(key) {
        mutableStateOf(initialValue(AlertKind.VOLUME_SPIKE) ?: Fmt.plain(VOLUME_SPIKE_DEFAULT))
    }
    var rsiAboveText by rememberSaveable(key) {
        mutableStateOf(initialValue(AlertKind.RSI_ABOVE) ?: Fmt.plain(RSI_ABOVE_DEFAULT))
    }
    var rsiBelowText by rememberSaveable(key) {
        mutableStateOf(initialValue(AlertKind.RSI_BELOW) ?: Fmt.plain(RSI_BELOW_DEFAULT))
    }
    var smaDays by rememberSaveable(key) {
        mutableStateOf(
            initial?.takeIf { it.kind == AlertKind.SMA_ABOVE || it.kind == AlertKind.SMA_BELOW }
                ?.value?.toInt()?.takeIf { it in SMA_DAY_CHOICES } ?: SMA_DAY_CHOICES.first()
        )
    }
    var periodDaysText by rememberSaveable(key) {
        mutableStateOf(if (initialKind == AlertKind.PCT_PERIOD) initial!!.periodDays.toString() else "5")
    }
    var daysBeforeText by rememberSaveable(key) {
        mutableStateOf(
            if (initialKind == AlertKind.EARNINGS || initialKind == AlertKind.DIVIDEND) {
                initial!!.periodDays.toString()
            } else {
                "1"
            }
        )
    }
    var ladderFromText by rememberSaveable(key) {
        mutableStateOf(initial?.ladderFrom?.let { Fmt.plain(it) } ?: defaultPriceText(0.9))
    }
    var ladderToText by rememberSaveable(key) {
        mutableStateOf(initial?.ladderTo?.let { Fmt.plain(it) } ?: defaultPriceText(1.1))
    }
    var ladderStepText by rememberSaveable(key) {
        // A stored step such as 0.000001 must keep every digit; a fixed eight cannot collapse it.
        mutableStateOf(initial?.ladderStep?.let { Fmt.plainExact(it) } ?: defaultPriceText(0.02))
    }
    var fireOnce by rememberSaveable(key) { mutableStateOf(initial?.fireOnce ?: false) }

    val hasYearHigh = q.yearHigh != null && q.yearHigh > 0.0
    val hasYearLow = q.yearLow != null && q.yearLow > 0.0
    val hasEarnings = q.earningsDate != null && q.earningsDate > 0L
    val hasDividend = q.dividendDate != null && q.dividendDate > 0L
    fun available(k: AlertKind): Boolean = when (k) {
        // An alert that already exists keeps its kind available even without cached data:
        // otherwise a missing quote would make it impossible to edit.
        AlertKind.HIGH_52W -> hasYearHigh || initial?.kind == k
        AlertKind.LOW_52W -> hasYearLow || initial?.kind == k
        AlertKind.EARNINGS -> hasEarnings || initial?.kind == k
        AlertKind.DIVIDEND -> hasDividend || initial?.kind == k
        else -> true
    }
    val kindAvailable = available(kind)

    val text = when (kind) {
        AlertKind.ABOVE, AlertKind.PORTFOLIO_ABOVE -> above
        AlertKind.BELOW, AlertKind.PORTFOLIO_BELOW -> below
        AlertKind.MOVE, AlertKind.PORTFOLIO_MOVE -> move
        AlertKind.PCT_PERIOD -> periodMove
        AlertKind.VOLUME_SPIKE -> volumeText
        AlertKind.EARNINGS, AlertKind.DIVIDEND -> daysBeforeText
        AlertKind.RSI_ABOVE -> rsiAboveText
        AlertKind.RSI_BELOW -> rsiBelowText
        else -> ""
    }
    val value = Fmt.parse(text)
    val volumeValue = Fmt.parse(volumeText)
    val periodDays = periodDaysText.toIntOrNull()
    val daysBefore = daysBeforeText.toIntOrNull()
    val ladderFrom = Fmt.parse(ladderFromText)
    val ladderTo = Fmt.parse(ladderToText)
    val ladderStep = Fmt.parse(ladderStepText)
    val ladderProbe = PriceAlert(
        id = 0, symbol = q.symbol, kind = AlertKind.LADDER, value = 0.0,
        ladderFrom = ladderFrom, ladderTo = ladderTo, ladderStep = ladderStep,
    )
    val ladderLevels = if (kind == AlertKind.LADDER) AlertEngine.ladderLevels(ladderProbe) else null
    val ladderError = when {
        kind != AlertKind.LADDER -> null
        ladderFromText.isBlank() || ladderToText.isBlank() || ladderStepText.isBlank() -> null
        ladderFrom == null || ladderTo == null || ladderStep == null ||
            ladderFrom <= 0.0 || ladderTo <= 0.0 || ladderStep <= 0.0 -> stringResource(R.string.alert_error_ladder)
        ladderLevels == null -> stringResource(R.string.alert_error_ladder_levels, AlertEngine.LADDER_MAX_LEVELS)
        else -> null
    }
    // An unchanged threshold may already be on the far side of the current price; a changed
    // one (or a new alert) must still be created ahead of it. A changed threshold on an old
    // side re-arms the alert, so it would otherwise fire on the very next quote.
    val unchangedThreshold = initial?.kind == kind && value != null && value == initial.value
    // Without a cached price there is nothing to compare against; only the value itself is checked.
    val error = when {
        !kindAvailable -> null
        // Portfolio value thresholds have no live price to compare against here, so only the
        // value itself is validated; the same field checks apply as for a price alert.
        kind == AlertKind.ABOVE || kind == AlertKind.PORTFOLIO_ABOVE -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            !kind.isPortfolio && priceKnown && value <= q.price && !unchangedThreshold ->
                stringResource(R.string.alert_error_above, q.displaySymbol)
            else -> null
        }
        kind == AlertKind.BELOW || kind == AlertKind.PORTFOLIO_BELOW -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            !kind.isPortfolio && priceKnown && value >= q.price && !unchangedThreshold ->
                stringResource(R.string.alert_error_below, q.displaySymbol)
            else -> null
        }
        kind == AlertKind.MOVE || kind == AlertKind.PORTFOLIO_MOVE -> when {
            text.isBlank() -> null
            value == null || value <= 0.0 -> stringResource(R.string.alert_error_number)
            value > 100.0 -> stringResource(R.string.alert_error_move)
            else -> null
        }
        kind == AlertKind.VOLUME_SPIKE -> when {
            volumeText.isBlank() -> null
            volumeValue == null -> stringResource(R.string.alert_error_number)
            volumeValue < VOLUME_SPIKE_MIN || volumeValue > VOLUME_SPIKE_MAX ->
                stringResource(
                    R.string.alert_error_volume_ratio,
                    Fmt.plain(VOLUME_SPIKE_MIN),
                    Fmt.plain(VOLUME_SPIKE_MAX),
                )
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
        kind == AlertKind.RSI_ABOVE || kind == AlertKind.RSI_BELOW -> when {
            text.isBlank() -> null
            value == null || value < 1.0 || value > 99.0 -> stringResource(R.string.alert_error_rsi_level)
            else -> null
        }
        kind == AlertKind.LADDER -> ladderError
        else -> null
    }
    val valid = kindAvailable && when (kind) {
        AlertKind.ABOVE, AlertKind.PORTFOLIO_ABOVE -> value != null && value > 0.0 && (kind.isPortfolio || !priceKnown || value > q.price || unchangedThreshold)
        AlertKind.BELOW, AlertKind.PORTFOLIO_BELOW -> value != null && value > 0.0 && (kind.isPortfolio || !priceKnown || value < q.price || unchangedThreshold)
        AlertKind.MOVE, AlertKind.PORTFOLIO_MOVE -> value != null && value > 0.0 && value <= 100.0
        AlertKind.VOLUME_SPIKE -> volumeValue != null && volumeValue in VOLUME_SPIKE_MIN..VOLUME_SPIKE_MAX
        AlertKind.PCT_PERIOD -> value != null && value > 0.0 && value <= 100.0 && periodDays != null && periodDays in 1..30
        // Availability (a cached date or the alert's own kind) is already in kindAvailable above.
        AlertKind.HIGH_52W, AlertKind.LOW_52W -> true
        AlertKind.EARNINGS, AlertKind.DIVIDEND -> daysBefore != null && daysBefore in 1..30
        AlertKind.LADDER -> ladderLevels != null
        AlertKind.RSI_ABOVE, AlertKind.RSI_BELOW -> value != null && value >= 1.0 && value <= 99.0
        AlertKind.MACD_BULLISH, AlertKind.MACD_BEARISH, AlertKind.SMA_ABOVE, AlertKind.SMA_BELOW -> true
    }

    Sheet(onDismiss) {
        SheetTitle(
            stringResource(if (initial == null) R.string.new_alert else R.string.edit_alert),
            when {
                kinds.any { it.isPortfolio } && !priceKnown -> stringResource(R.string.alert_portfolio_no_value)
                kinds.any { it.isPortfolio } -> stringResource(
                    R.string.alert_portfolio_now,
                    Privacy.money(q.price, q.currency, enabled = privacyMask),
                )
                priceKnown -> stringResource(R.string.alert_now, q.displaySymbol, Fmt.price(q.price, q.currency, q.priceHint))
                else -> stringResource(R.string.alert_now_unavailable, q.displaySymbol)
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kinds.forEach { option ->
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
            // Only the per-symbol sheet offers reminders; the portfolio sheet does not.
            if (kinds.any { it == AlertKind.EARNINGS || it == AlertKind.DIVIDEND }) {
                Text(
                    stringResource(R.string.alert_reminders_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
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
            kind == AlertKind.LADDER -> {
                OutlinedTextField(
                    value = ladderFromText,
                    onValueChange = { ladderFromText = it },
                    label = { Text(stringResource(R.string.field_ladder_from)) },
                    suffix = { Text(currencyLabel(q.currency)) },
                    isError = ladderError != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
                OutlinedTextField(
                    value = ladderToText,
                    onValueChange = { ladderToText = it },
                    label = { Text(stringResource(R.string.field_ladder_to)) },
                    suffix = { Text(currencyLabel(q.currency)) },
                    isError = ladderError != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = ladderStepText,
                    onValueChange = { ladderStepText = it },
                    label = { Text(stringResource(R.string.field_ladder_step)) },
                    suffix = { Text(currencyLabel(q.currency)) },
                    isError = ladderError != null,
                    supportingText = {
                        Text(
                            ladderError ?: stringResource(
                                if (priceKnown) R.string.alert_hint_ladder else R.string.alert_hint_ladder_no_quote,
                                ladderLevels?.size ?: 0,
                                q.displaySymbol,
                            )
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            kind == AlertKind.MACD_BULLISH || kind == AlertKind.MACD_BEARISH -> Text(
                stringResource(
                    if (kind == AlertKind.MACD_BULLISH) R.string.alert_hint_macd_bullish else R.string.alert_hint_macd_bearish,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            kind == AlertKind.SMA_ABOVE || kind == AlertKind.SMA_BELOW -> Column(Modifier.padding(top = 12.dp)) {
                Text(
                    stringResource(R.string.field_sma_days),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SMA_DAY_CHOICES.forEach { days ->
                        FilterChip(
                            selected = smaDays == days,
                            onClick = { smaDays = days },
                            label = { Text(stringResource(R.string.sma_days_option, days)) },
                        )
                    }
                }
                Text(
                    stringResource(
                        if (kind == AlertKind.SMA_ABOVE) R.string.alert_hint_sma_above else R.string.alert_hint_sma_below,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            kind == AlertKind.RSI_ABOVE || kind == AlertKind.RSI_BELOW -> OutlinedTextField(
                value = text,
                onValueChange = { if (kind == AlertKind.RSI_ABOVE) rsiAboveText = it else rsiBelowText = it },
                label = { Text(stringResource(R.string.field_rsi_level)) },
                isError = error != null,
                supportingText = {
                    Text(
                        error ?: stringResource(
                            if (kind == AlertKind.RSI_ABOVE) R.string.alert_hint_rsi_above else R.string.alert_hint_rsi_below,
                        ),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
            kind == AlertKind.VOLUME_SPIKE -> OutlinedTextField(
                value = volumeText,
                onValueChange = { volumeText = it },
                label = { Text(stringResource(R.string.field_volume_ratio)) },
                suffix = { Text("×") },
                isError = error != null,
                supportingText = { Text(error ?: stringResource(R.string.alert_hint_volume_spike)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
            else -> {
                // Both the price crossings and the portfolio value thresholds are amounts in the
                // quote/home currency; the portfolio ones just measure the whole balance.
                val priceLike = kind == AlertKind.ABOVE || kind == AlertKind.BELOW ||
                    kind == AlertKind.PORTFOLIO_ABOVE || kind == AlertKind.PORTFOLIO_BELOW
                val portfolio = kind.isPortfolio
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        when (kind) {
                            AlertKind.ABOVE, AlertKind.PORTFOLIO_ABOVE -> above = it
                            AlertKind.BELOW, AlertKind.PORTFOLIO_BELOW -> below = it
                            AlertKind.MOVE, AlertKind.PORTFOLIO_MOVE -> move = it
                            AlertKind.PCT_PERIOD -> periodMove = it
                            else -> Unit
                        }
                    },
                    label = {
                        Text(
                            when {
                                portfolio && priceLike -> stringResource(R.string.field_portfolio_value)
                                priceLike -> stringResource(R.string.field_price)
                                else -> stringResource(R.string.field_move)
                            },
                        )
                    },
                    suffix = { Text(if (priceLike) currencyLabel(q.currency) else "%") },
                    isError = error != null,
                    supportingText = {
                        Text(
                            error ?: when (kind) {
                                AlertKind.MOVE -> stringResource(R.string.alert_hint_move, q.displaySymbol)
                                AlertKind.PORTFOLIO_MOVE -> stringResource(R.string.alert_hint_portfolio_move)
                                AlertKind.PORTFOLIO_ABOVE, AlertKind.PORTFOLIO_BELOW ->
                                    stringResource(R.string.alert_hint_portfolio_value)
                                AlertKind.PCT_PERIOD -> stringResource(R.string.alert_hint_period, q.displaySymbol)
                                else -> stringResource(
                                    if (priceKnown) R.string.alert_hint_price else R.string.alert_hint_price_no_quote,
                                )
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
        SwitchRow(
            title = stringResource(R.string.alert_fire_once),
            subtitle = stringResource(R.string.alert_fire_once_hint),
            checked = fireOnce,
            onChange = { fireOnce = it },
        )
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
            if (onDelete != null && initial != null) {
                TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.delete_alert)) }
                Spacer(Modifier.weight(1f))
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = {
                    val days = when (kind) {
                        AlertKind.PCT_PERIOD -> periodDays ?: 0
                        AlertKind.EARNINGS, AlertKind.DIVIDEND -> daysBefore ?: 0
                        else -> 0
                    }
                    val ladder = kind == AlertKind.LADDER
                    // A volume-spike alert stores its ratio in `value`; the other kinds use the
                    // single text field. The portfolio kinds keep a portfolio placeholder symbol.
                    val savedValue = when {
                        ladder -> 0.0
                        kind == AlertKind.VOLUME_SPIKE -> volumeValue ?: VOLUME_SPIKE_DEFAULT
                        kind == AlertKind.MACD_BULLISH || kind == AlertKind.MACD_BEARISH -> 0.0
                        kind == AlertKind.SMA_ABOVE || kind == AlertKind.SMA_BELOW -> smaDays.toDouble()
                        else -> value ?: 0.0
                    }
                    // A negative id marks a brand-new alert; the repository assigns a real id.
                    val saved = (
                        initial ?: PriceAlert(
                            id = NEW_ALERT_ID,
                            symbol = if (kind.isPortfolio) PORTFOLIO_SYMBOL else q.symbol,
                            kind = kind,
                            value = 0.0,
                        )
                        ).copy(
                        kind = kind,
                        symbol = if (kind.isPortfolio) PORTFOLIO_SYMBOL else q.symbol,
                        value = savedValue,
                        periodDays = days,
                        fireOnce = fireOnce,
                        ladderFrom = if (ladder) ladderFrom else null,
                        ladderTo = if (ladder) ladderTo else null,
                        ladderStep = if (ladder) ladderStep else null,
                    )
                    onSave(saved)
                },
                enabled = valid,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(stringResource(if (initial == null) R.string.create_alert else R.string.save))
            }
        }
    }
    if (confirmDelete && initial != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_alert)) },
            text = { Text(stringResource(R.string.delete_alert_message, alertKindLabel(initial.kind))) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.delete_alert)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** The default volume-spike ratio and the editable range, shared by the sheet and engine tests. */
internal const val VOLUME_SPIKE_DEFAULT = 2.0
internal const val VOLUME_SPIKE_MIN = 1.5
internal const val VOLUME_SPIKE_MAX = 10.0

/** The default RSI levels and the moving-average lengths the indicator alerts offer. */
internal const val RSI_ABOVE_DEFAULT = 70.0
internal const val RSI_BELOW_DEFAULT = 30.0
internal val SMA_DAY_CHOICES = listOf(50, 200)

@Composable
internal fun alertKindLabel(kind: AlertKind): String = stringResource(
    when (kind) {
        AlertKind.ABOVE -> R.string.alert_kind_above
        AlertKind.BELOW -> R.string.alert_kind_below
        AlertKind.MOVE -> R.string.alert_kind_move
        AlertKind.PCT_PERIOD -> R.string.alert_kind_period
        AlertKind.HIGH_52W -> R.string.alert_kind_high
        AlertKind.LOW_52W -> R.string.alert_kind_low
        AlertKind.EARNINGS -> R.string.alert_kind_earnings
        AlertKind.DIVIDEND -> R.string.alert_kind_dividend
        AlertKind.LADDER -> R.string.alert_kind_ladder
        AlertKind.VOLUME_SPIKE -> R.string.alert_kind_volume_spike
        AlertKind.RSI_ABOVE -> R.string.alert_kind_rsi_above
        AlertKind.RSI_BELOW -> R.string.alert_kind_rsi_below
        AlertKind.MACD_BULLISH -> R.string.alert_kind_macd_bullish
        AlertKind.MACD_BEARISH -> R.string.alert_kind_macd_bearish
        AlertKind.SMA_ABOVE -> R.string.alert_kind_sma_above
        AlertKind.SMA_BELOW -> R.string.alert_kind_sma_below
        AlertKind.PORTFOLIO_ABOVE -> R.string.alert_kind_portfolio_above
        AlertKind.PORTFOLIO_BELOW -> R.string.alert_kind_portfolio_below
        AlertKind.PORTFOLIO_MOVE -> R.string.alert_kind_portfolio_move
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
