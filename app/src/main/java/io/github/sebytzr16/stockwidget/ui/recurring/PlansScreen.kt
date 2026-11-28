package io.github.sebytzr16.stockwidget.ui.recurring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.displaySymbol
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.recurring.recurringReviews
import io.github.sebytzr16.stockwidget.data.Repository
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlansScreen(repo: Repository, onBack: () -> Unit, onOpenInbox: () -> Unit) {
    val ledger by repo.recurringLedger.collectAsStateWithLifecycle()
    val home by repo.user.collectAsStateWithLifecycle()
    val plans = ledger?.plans.orEmpty().filterNot { it.superseded }
    val reviews = ledger?.recurringReviews(promptOnly = false).orEmpty()
    val writable = ledger?.isReadOnly == false
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var cancelling by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by rememberSaveable { mutableStateOf(false) }

    fun update(existing: RecurringPlan, next: RecurringPlan) {
        saving = true
        saveFailed = false
        scope.launch {
            saveFailed = !repo.saveRecurringPlan(next, existing)
            saving = false
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.recurring_plans)) },
            navigationIcon = {
                IconButton(onClick = onBack) { AppIcon(R.drawable.ic_back, stringResource(R.string.back)) }
            },
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(stringResource(R.string.recurring_timing))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editing = "" }, enabled = writable && !saving) {
                        Text(stringResource(R.string.recurring_add))
                    }
                    if (reviews.isNotEmpty()) {
                        TextButton(onClick = onOpenInbox) {
                            Text(stringResource(R.string.recurring_review_count, reviews.size))
                        }
                    }
                }
                if (!writable) Text(stringResource(R.string.recurring_unavailable))
                else if (plans.isEmpty()) Text(stringResource(R.string.recurring_empty))
                if (saveFailed) Text(stringResource(R.string.recurring_write_failed), color = MaterialTheme.colorScheme.error)
            }
            items(plans, key = { it.id }) { plan ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        val status = when {
                            plan.cancelledAt != null -> R.string.recurring_cancelled
                            plan.paused -> R.string.recurring_paused
                            plan.endDate?.let { it < LocalDate.now(plan.zone) } == true -> R.string.recurring_ended
                            else -> R.string.recurring_active
                        }
                        Text(displaySymbol(plan.symbol), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.recurring_plan_status, stringResource(status), modeText(plan.mode)))
                        Text(stringResource(
                            R.string.recurring_schedule_summary, cadenceText(plan.cadence), plan.expectedTime.toString(), plan.zone.id,
                        ))
                        val end = plan.endDate
                        Text(if (end == null) {
                            stringResource(R.string.recurring_from_date, plan.startDate.toString())
                        } else {
                            stringResource(R.string.recurring_date_range, plan.startDate.toString(), end.toString())
                        })
                        val cash = plan.amountCash
                        if (cash != null) {
                            Text(stringResource(R.string.recurring_cash_summary, cash.toPlainString(), plan.fundingCurrency))
                        } else {
                            Text(stringResource(
                                R.string.recurring_shares_summary,
                                plan.shares?.toPlainString() ?: stringResource(R.string.recurring_unknown),
                            ))
                        }
                        if (writable && plan.cancelledAt == null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { editing = plan.id }, enabled = !saving) {
                                    Text(stringResource(R.string.edit))
                                }
                                TextButton(
                                    onClick = {
                                        update(plan, plan.copy(paused = !plan.paused))
                                    },
                                    enabled = !saving,
                                ) { Text(stringResource(if (plan.paused) R.string.recurring_resume else R.string.recurring_pause)) }
                                TextButton(onClick = { cancelling = plan.id }, enabled = !saving) {
                                    Text(stringResource(R.string.recurring_cancel_future))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { id ->
        val plan = plans.firstOrNull { it.id == id }
        if (id.isEmpty() || plan != null) {
            PlanEditor(repo, plan, home.settings.homeCurrency, onDismiss = { editing = null })
        }
    }
    plans.firstOrNull { it.id == cancelling }?.let { plan ->
        AlertDialog(
            onDismissRequest = { cancelling = null },
            title = { Text(stringResource(R.string.recurring_cancel_future)) },
            text = { Text(stringResource(R.string.recurring_cancel_text, displaySymbol(plan.symbol))) },
            confirmButton = {
                TextButton(onClick = {
                    update(plan, plan.copy(cancelledAt = System.currentTimeMillis()))
                    cancelling = null
                }) { Text(stringResource(R.string.recurring_cancel_future)) }
            },
            dismissButton = { TextButton(onClick = { cancelling = null }) { Text(stringResource(R.string.back)) } },
        )
    }
}
