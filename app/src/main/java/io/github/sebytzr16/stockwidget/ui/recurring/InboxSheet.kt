package io.github.sebytzr16.stockwidget.ui.recurring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.recurring.DAILY_CLOSE_NOTE
import io.github.sebytzr16.stockwidget.core.recurring.RecurringReview
import io.github.sebytzr16.stockwidget.core.recurring.id
import io.github.sebytzr16.stockwidget.core.recurring.recurringReviews
import io.github.sebytzr16.stockwidget.data.Repository
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@Composable
internal fun RecurringInbox(repo: Repository, manuallyOpened: Boolean, onManualDismiss: () -> Unit) {
    val ledger by repo.recurringLedger.collectAsStateWithLifecycle()
    var deferredInbox by rememberSaveable { mutableStateOf(false) }
    var deferredIds by rememberSaveable(manuallyOpened) { mutableStateOf(arrayListOf<String>()) }
    val reviews = if (manuallyOpened || !deferredInbox) {
        ledger?.recurringReviews(promptOnly = !manuallyOpened).orEmpty().filter { it.state.key.id !in deferredIds }
    } else emptyList()

    fun dismiss() {
        deferredInbox = true
        if (manuallyOpened) onManualDismiss()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        deferredInbox = false
        deferredIds = arrayListOf()
    }
    LaunchedEffect(manuallyOpened, reviews.isEmpty()) {
        if (manuallyOpened && reviews.isEmpty()) dismiss()
    }
    if (reviews.isNotEmpty()) {
        InboxSheet(repo, reviews, onDefer = { id -> deferredIds = ArrayList(deferredIds).apply { add(id) } }, onDismiss = ::dismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun InboxSheet(
    repo: Repository, rows: List<RecurringReview>, onDefer: (String) -> Unit, onDismiss: () -> Unit,
) {
    val ledger by repo.recurringLedger.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }

    fun action(id: String, skip: Boolean) {
        saving = true
        failed = false
        scope.launch {
            try {
                failed = !repo.reviewRecurring(id, skip = skip)
            } finally {
                saving = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving && editing == null) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            Text(stringResource(R.string.recurring_inbox), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.recurring_inbox_hint), style = MaterialTheme.typography.bodyMedium)
            if (failed) Text(stringResource(R.string.recurring_write_failed), color = MaterialTheme.colorScheme.error)
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(rows, key = { it.state.key.id }) { item ->
                    val row = item.transaction
                    val missing = stringResource(R.string.recurring_unknown)
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(displaySymbol(row.symbol), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(
                            R.string.recurring_review_status,
                            item.state.key.scheduledLocalDateTime.toString().replace('T', ' '),
                            stringResource(if (row.status == TransactionStatus.PENDING) R.string.recurring_pending else R.string.recurring_estimated),
                        ))
                        Text(stringResource(
                            R.string.recurring_review_values,
                            row.quantity?.toPlainString() ?: missing,
                            row.unitPrice?.let { "${it.toPlainString()} ${row.currency}" } ?: missing,
                        ))
                        if (row.note == DAILY_CLOSE_NOTE) Text(stringResource(R.string.recurring_close_note))
                        FlowRow {
                            TextButton(
                                onClick = { action(item.state.key.id, skip = false) },
                                enabled = !saving && row.status == TransactionStatus.ESTIMATED,
                            ) { Text(stringResource(R.string.recurring_confirm)) }
                            TextButton(onClick = { editing = item.state.key.id }, enabled = !saving) {
                                Text(stringResource(R.string.recurring_correct))
                            }
                            TextButton(onClick = { onDefer(item.state.key.id) }, enabled = !saving) {
                                Text(stringResource(R.string.recurring_defer))
                            }
                            TextButton(onClick = { action(item.state.key.id, skip = true) }, enabled = !saving) {
                                Text(stringResource(R.string.recurring_skip))
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    rows.firstOrNull { it.state.key.id == editing }?.let { item ->
        val plan = ledger?.plans?.firstOrNull { it.id == item.state.key.planId }
        val zone = plan?.zone ?: ZoneOffset.UTC
        val feesKnown = item.transaction.status != TransactionStatus.PENDING ||
            item.transaction.fees.signum() != 0 || plan?.estimatedFees?.signum() == 0
        CorrectionEditor(repo, item, zone, feesKnown = feesKnown, onDismiss = { editing = null })
    }
}

@Composable
private fun CorrectionEditor(
    repo: Repository, item: RecurringReview, zone: ZoneId, feesKnown: Boolean, onDismiss: () -> Unit,
) {
    val row = item.transaction
    val scope = rememberCoroutineScope()
    var price by rememberSaveable { mutableStateOf(row.unitPrice?.toPlainString().orEmpty()) }
    var quantity by rememberSaveable { mutableStateOf(row.quantity?.toPlainString().orEmpty()) }
    var fees by rememberSaveable { mutableStateOf(row.fees.toPlainString().takeIf { feesKnown }.orEmpty()) }
    var fx by rememberSaveable { mutableStateOf(row.fxRate?.toPlainString().orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(row.currency) }
    var date by rememberSaveable {
        mutableStateOf(Instant.ofEpochMilli(row.tradeTime).atZone(zone).toLocalDateTime().toString())
    }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.recurring_correct_title, displaySymbol(row.symbol))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.recurring_correct_hint, zone.id))
                RecurringField(price, { price = it }, R.string.recurring_actual_price, !busy)
                RecurringField(quantity, { quantity = it }, R.string.recurring_quantity, !busy)
                RecurringField(fees, { fees = it }, R.string.recurring_actual_fees, !busy)
                RecurringField(currency, { currency = it }, R.string.currency, !busy)
                RecurringField(fx, { fx = it }, R.string.recurring_fx, !busy)
                RecurringField(date, { date = it }, R.string.recurring_actual_date, !busy)
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    val actual = runCatching {
                        val amount = requireNotNull(quantity.recurringDecimal()).also { require(it.signum() > 0) }
                        val rate = fx.takeIf { it.isNotBlank() }?.let {
                            requireNotNull(it.recurringDecimal()).also { rate -> require(rate.signum() > 0) }
                        }
                        row.copy(
                            id = UUID.randomUUID().toString(),
                            tradeTime = LocalDateTime.parse(date.trim().replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli(),
                            quantity = amount,
                            unitPrice = requireNotNull(price.recurringDecimal()),
                            currency = Currencies.unit(currency.trim()).major.also { require(it.matches(Regex("[A-Z0-9]{3,10}"))) },
                            fees = requireNotNull(fees.recurringDecimal()),
                            fxRate = rate,
                            source = TransactionSource.MANUAL,
                            status = TransactionStatus.CONFIRMED,
                            note = null,
                        )
                    }.getOrNull()
                    if (actual == null) {
                        error = R.string.recurring_invalid_actual
                    } else {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                if (repo.reviewRecurring(item.state.key.id, actual = actual)) onDismiss()
                                else error = R.string.recurring_write_failed
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}
