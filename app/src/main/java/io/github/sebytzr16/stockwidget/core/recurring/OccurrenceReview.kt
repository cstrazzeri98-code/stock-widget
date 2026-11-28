package io.github.sebytzr16.stockwidget.core.recurring

import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerEdit
import io.github.sebytzr16.stockwidget.core.ledger.OccurrenceState
import io.github.sebytzr16.stockwidget.core.ledger.RecordingMode
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.hasRequiredValues

fun Ledger.recordOccurrences(rows: List<Pair<ScheduledOccurrence, Transaction>>): Ledger {
    if (isReadOnly || rows.isEmpty()) return this
    val processed = processedOccurrenceIds().toMutableSet()
    val ids = transactions.mapTo(hashSetOf(), Transaction::id)
    val modes = plans.associate { it.id to it.mode }
    val accepted = rows.filter { (due, row) ->
        row.occurrenceId == due.key.id && due.key.id !in processed && ids.add(row.id) && processed.add(due.key.id)
    }
    return copy(
        transactions = transactions + accepted.map { it.second },
        occurrences = occurrences + accepted.map { (due, row) ->
            val prompt = modes[due.key.planId]?.let { it == RecordingMode.CONFIRM }
            OccurrenceState(due.key, row.status, row.id, prompt)
        },
    )
}

/**
 * Applies a finished run when the stored plan still matches the schedule it was fetched for.
 * Returns null when the plan was paused, resumed, cancelled or removed meanwhile, so callers can
 * treat the run as finished instead of retrying it forever. A revision archived by an edit still
 * matches and records its overdue slots. The exchange metadata resolved for a legacy plan without
 * one is stored so later runs do not need to resolve it again.
 */
fun Ledger.recordRecurringRun(
    plan: RecurringPlan,
    rows: List<Pair<ScheduledOccurrence, Transaction>>,
    now: Long,
): Ledger? {
    val stored = plans.firstOrNull { it.id == plan.id } ?: return null
    if (stored.paused != plan.paused || stored.resumeAt != plan.resumeAt ||
        stored.cancelledAt != plan.cancelledAt
    ) return null
    val withMarket = if (stored.market == null && plan.market != null) {
        copy(plans = plans.map { if (it.id == plan.id) it.copy(market = plan.market) else it })
    } else this
    return withMarket.recordOccurrences(rows).pruneArchivedPlans(now)
}

data class RecurringReview(val state: OccurrenceState, val transaction: Transaction)

fun Ledger.recurringReviews(promptOnly: Boolean): List<RecurringReview> {
    if (isReadOnly) return emptyList()
    val byId = transactions.associateBy(Transaction::id)
    val confirmPlans = plans.filter { it.mode == RecordingMode.CONFIRM }.mapTo(hashSetOf()) { it.id }
    return occurrences.mapNotNull { state ->
        val row = byId[state.transactionId] ?: return@mapNotNull null
        if (state.status != row.status || row.occurrenceId != state.key.id || !row.isReviewable) return@mapNotNull null
        val prompts = state.requiresConfirmation ?: (state.key.planId in confirmPlans)
        // Pending rows have no price yet; without a prompt they would never be reviewed or corrected.
        if (promptOnly && !prompts) return@mapNotNull null
        RecurringReview(state, row)
    }.sortedBy { it.transaction.tradeTime }
}

fun Ledger.confirmOccurrence(id: String): Ledger =
    reviewOccurrence(id, TransactionStatus.CONFIRMED) { row ->
        if (row.status != TransactionStatus.ESTIMATED) return@reviewOccurrence null
        listOf(row.copy(status = TransactionStatus.CONFIRMED, source = TransactionSource.MANUAL))
    }

fun Ledger.skipOccurrence(id: String): Ledger =
    reviewOccurrence(id, TransactionStatus.SKIPPED) { row -> listOf(row.copy(status = TransactionStatus.SKIPPED)) }

/** Link an actual manual or imported buy, reusing an already imported row if it exists. */
fun Ledger.correctOccurrence(id: String, actual: Transaction): Ledger =
    reviewOccurrence(id, TransactionStatus.CONFIRMED) { row ->
        val existing = transactions.firstOrNull { it.id == actual.id }
        val replacement = existing ?: actual
        val reversalId = "recurring:correction:$id"
        if (replacement.id.isBlank() || replacement.id == row.id || replacement.id == reversalId ||
            replacement.symbol != row.symbol || replacement.type != TransactionType.BUY ||
            replacement.source !in setOf(TransactionSource.MANUAL, TransactionSource.IMPORTED) ||
            replacement.status != TransactionStatus.CONFIRMED || !replacement.hasRequiredValues() ||
            replacement.currency.isBlank() || replacement.fees.signum() < 0 ||
            (replacement.fxRate?.signum() ?: 1) <= 0 ||
            (replacement.occurrenceId != null && replacement.occurrenceId != id) ||
            occurrences.any { it.transactionId == replacement.id } ||
            transactions.any { it.id == reversalId || it.reversedId == replacement.id }
        ) return@reviewOccurrence null
        listOf(
            Transaction(
                id = reversalId,
                symbol = row.symbol,
                type = TransactionType.CORRECTION,
                tradeTime = replacement.tradeTime,
                currency = replacement.currency,
                occurrenceId = id,
                reversedId = row.id,
            ),
            replacement.copy(occurrenceId = id),
        )
    }

/**
 * Deletes the ledger rows that belong to a recurring occurrence and drops its state, so the
 * scheduler treats the occurrence as pending again. Only the rows linked to the occurrence and
 * corrections that reverse them are removed; unrelated history is untouched. Deleting a
 * confirmed row this way is the only path that reopens its occurrence.
 */
fun Ledger.deleteRecurringTransaction(id: String): LedgerEdit {
    if (isReadOnly) return LedgerEdit.Invalid
    val target = transactions.firstOrNull { it.id == id } ?: return LedgerEdit.NotFound
    if (target.type == TransactionType.CORRECTION) return LedgerEdit.Invalid
    val state = occurrences.firstOrNull { it.transactionId == id }
        ?: occurrences.firstOrNull { it.key.id == target.occurrenceId }
        ?: return LedgerEdit.Invalid
    if (target.occurrenceId != null && target.occurrenceId != state.key.id) return LedgerEdit.Invalid
    val keyId = state.key.id
    val linked = transactions.filter {
        it.occurrenceId == keyId || it.id == state.transactionId || it.id == target.id
    }.mapTo(hashSetOf(), Transaction::id)
    val removed = transactions.filter { row ->
        val reversedId = row.reversedId
        row.id in linked || (reversedId != null && reversedId in linked)
    }.mapTo(hashSetOf(), Transaction::id)
    return LedgerEdit.Changed(
        copy(
            transactions = transactions.filterNot { it.id in removed },
            occurrences = occurrences.filterNot { it.key.id == keyId },
        ),
        target.id,
    )
}

private val Transaction.isReviewable: Boolean
    get() = status == TransactionStatus.ESTIMATED || status == TransactionStatus.PENDING

private fun Ledger.reviewOccurrence(
    id: String,
    status: TransactionStatus,
    update: (Transaction) -> List<Transaction>?,
): Ledger {
    if (isReadOnly) return this
    val state = occurrences.firstOrNull { it.key.id == id } ?: return this
    val row = transactions.firstOrNull {
        it.id == state.transactionId && it.occurrenceId == id && it.status == state.status && it.isReviewable
    } ?: return this
    val changed = update(row) ?: return this
    val byId = changed.associateBy(Transaction::id)
    val oldIds = transactions.mapTo(hashSetOf(), Transaction::id)
    return copy(
        transactions = transactions.map { byId[it.id] ?: it } + changed.filter { it.id !in oldIds },
        occurrences = occurrences.map {
            if (it == state) it.copy(status = status, transactionId = changed.last().id) else it
        },
    )
}
