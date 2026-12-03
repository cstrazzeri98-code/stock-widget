package io.github.sebytzr16.stockwidget.core.ledger

import java.math.BigDecimal
import java.util.UUID
import io.github.sebytzr16.stockwidget.core.dividends.Drip
import io.github.sebytzr16.stockwidget.core.recurring.id

/** The user-editable part of a transaction, shared by the editor and CSV import. */
data class TransactionDraft(
    val symbol: String,
    val type: TransactionType,
    val tradeTime: Long,
    val quantity: BigDecimal? = null,
    val unitPrice: BigDecimal? = null,
    val currency: String = "",
    val fees: BigDecimal = BigDecimal.ZERO,
    val fxRate: BigDecimal? = null,
    val note: String? = null,
    val brokerRef: String? = null,
)

enum class TransactionDraftError {
    SYMBOL_REQUIRED,
    QUANTITY_REQUIRED,
    QUANTITY_POSITIVE,
    PRICE_REQUIRED,
    PRICE_NEGATIVE,
    FEES_NEGATIVE,
    FX_INVALID,
    CURRENCY_REQUIRED,
    AMOUNT_REQUIRED,
}

/** Validation shared by the editor and the CSV preview, in display order. */
fun TransactionDraft.errors(): List<TransactionDraftError> = buildList {
    if (symbol.isBlank()) add(TransactionDraftError.SYMBOL_REQUIRED)
    if (fees.signum() < 0) add(TransactionDraftError.FEES_NEGATIVE)
    if (fxRate != null && fxRate.signum() <= 0) add(TransactionDraftError.FX_INVALID)
    val monetary = type in setOf(
        TransactionType.BUY,
        TransactionType.SELL,
        TransactionType.DIVIDEND,
        TransactionType.FEE,
        TransactionType.OPENING_BALANCE,
        TransactionType.POSITION_ADJUSTMENT,
    )
    if (monetary && currency.isBlank() && (unitPrice != null || type == TransactionType.BUY ||
            type == TransactionType.SELL || type == TransactionType.DIVIDEND)
    ) {
        add(TransactionDraftError.CURRENCY_REQUIRED)
    }
    when (type) {
        TransactionType.BUY, TransactionType.SELL, TransactionType.OPENING_BALANCE -> {
            if (quantity == null) add(TransactionDraftError.QUANTITY_REQUIRED)
            else if (quantity.signum() <= 0) add(TransactionDraftError.QUANTITY_POSITIVE)
            if (unitPrice == null) add(TransactionDraftError.PRICE_REQUIRED)
            else if (unitPrice.signum() < 0) add(TransactionDraftError.PRICE_NEGATIVE)
        }
        TransactionType.DIVIDEND -> {
            if (quantity != null && quantity.signum() <= 0) add(TransactionDraftError.QUANTITY_POSITIVE)
            if (unitPrice == null) add(TransactionDraftError.PRICE_REQUIRED)
            else if (unitPrice.signum() < 0) add(TransactionDraftError.PRICE_NEGATIVE)
        }
        TransactionType.FEE -> {
            if (unitPrice == null && fees.signum() == 0) add(TransactionDraftError.AMOUNT_REQUIRED)
            if (unitPrice != null && unitPrice.signum() < 0) add(TransactionDraftError.PRICE_NEGATIVE)
        }
        TransactionType.SPLIT -> {
            if (quantity == null) add(TransactionDraftError.QUANTITY_REQUIRED)
            else if (quantity.signum() <= 0) add(TransactionDraftError.QUANTITY_POSITIVE)
        }
        TransactionType.POSITION_ADJUSTMENT -> {
            if (quantity == null) add(TransactionDraftError.QUANTITY_REQUIRED)
            else if (quantity.signum() < 0) add(TransactionDraftError.QUANTITY_POSITIVE)
            if (unitPrice == null) add(TransactionDraftError.PRICE_REQUIRED)
            else if (unitPrice.signum() < 0) add(TransactionDraftError.PRICE_NEGATIVE)
        }
        TransactionType.CORRECTION -> Unit
    }
}

fun TransactionDraft.toTransaction(
    id: String = UUID.randomUUID().toString(),
    source: TransactionSource = TransactionSource.MANUAL,
    status: TransactionStatus = TransactionStatus.CONFIRMED,
    occurrenceId: String? = null,
): Transaction = Transaction(
    id = id,
    symbol = symbol,
    type = type,
    tradeTime = tradeTime,
    quantity = quantity,
    unitPrice = unitPrice,
    currency = currency,
    fees = fees,
    fxRate = fxRate,
    source = source,
    status = status,
    occurrenceId = occurrenceId,
    note = note,
    brokerRef = brokerRef,
)

/** The position after saving [draft], or null while the draft is invalid. */
fun previewPosition(
    history: List<Transaction>,
    draft: TransactionDraft,
    previewId: String = "preview",
): LedgerPosition? {
    if (draft.errors().isNotEmpty()) return null
    val row = draft.toTransaction(previewId)
    return ledgerPositions(history + row)[draft.symbol] ?: LedgerPosition(currency = draft.currency)
}

/**
 * The position after saving an edit. The editor gets the whole symbol history, so the row being
 * edited (confirmed or estimated) must not be counted twice in the preview.
 */
fun previewEditPosition(
    history: List<Transaction>,
    editingId: String?,
    draft: TransactionDraft,
): LedgerPosition? = previewPosition(history.filterNot { it.id == editingId }, draft)

sealed interface LedgerEdit {
    data class Changed(val ledger: Ledger, val transactionId: String) : LedgerEdit
    data object NotFound : LedgerEdit
    data object AlreadyReversed : LedgerEdit
    data object Invalid : LedgerEdit
}

/** Replaces an estimated or pending row; only confirmed rows get an immutable correction pair. */
fun Ledger.editTransaction(id: String, draft: TransactionDraft, now: Long): LedgerEdit {
    if (draft.errors().isNotEmpty()) return LedgerEdit.Invalid
    val target = transactions.firstOrNull { it.id == id } ?: return LedgerEdit.NotFound
    // Corrections are generated by edits and reconciles, never authored or edited by hand.
    if (target.type == TransactionType.CORRECTION) return LedgerEdit.Invalid
    // A DRIP buy is derived from its dividend; editing it independently would keep the shares but
    // drop the link, so deleting the dividend later would leave them behind.
    if (target.source == TransactionSource.DRIP) return LedgerEdit.Invalid
    if (isReversed(target.id)) return LedgerEdit.AlreadyReversed
    // A skipped row no longer affects the position; turning it into a correction pair would
    // leave the correction pointing at an excluded row and flag the position as inconsistent.
    if (target.status == TransactionStatus.SKIPPED) return LedgerEdit.Invalid
    if (target.status == TransactionStatus.ESTIMATED || target.status == TransactionStatus.PENDING) {
        val replacement = draft.copy(symbol = target.symbol).toTransaction(
            id = target.id,
            source = target.source,
            status = target.status,
            occurrenceId = target.occurrenceId,
        )
        return LedgerEdit.Changed(copy(transactions = transactions.map { if (it.id == id) replacement else it }), target.id)
    }
    val newId = UUID.randomUUID().toString()
    // A confirmed recurring row is replaced by a correction pair. Keep the occurrence link on
    // the replacement and point the occurrence state at it, so reviews and deletes still find
    // the trade that belongs to the plan.
    val replacement = draft.toTransaction(newId).let { row ->
        if (target.occurrenceId == null) row else row.copy(occurrenceId = target.occurrenceId)
    }
    val linkedOccurrences = if (target.occurrenceId == null) occurrences else occurrences.map {
        if (it.transactionId == target.id && it.key.id == target.occurrenceId) it.copy(transactionId = newId) else it
    }
    // A dividend's DRIP buy is derived from the cash, so replacing the dividend must also reverse
    // that buy and rebuild it from the edited amount; otherwise the reinvested shares vanish.
    val linkedBuys = transactions.filter {
        it.linkedId == target.id && it.status != TransactionStatus.SKIPPED && !isReversed(it.id)
    }
    val linkedCorrections = linkedBuys.filter { it.status == TransactionStatus.CONFIRMED }.map { correctionFor(it, now) }
    // Reinvest the edited cash at the same pay-date close the original buy used: the price is not
    // refetched here, so the shares track the corrected amount without inventing a new price.
    val dripSource = linkedBuys.firstOrNull { it.status == TransactionStatus.CONFIRMED && it.unitPrice != null }
    val replacementBuys = if (replacement.type == TransactionType.DIVIDEND && dripSource != null) {
        listOfNotNull(Drip.buyFor(replacement, dripSource.unitPrice!!, dripSource.currency))
    } else {
        emptyList()
    }
    return LedgerEdit.Changed(
        copy(
            transactions = transactions + correctionFor(target, now) + linkedCorrections + replacementBuys + replacement,
            occurrences = linkedOccurrences,
        ),
        newId,
    )
}

/**
 * A confirmed row is never deleted: a CORRECTION reverses it and stays in the history.
 * Estimated and pending rows never affected the position, so they are simply skipped.
 * Corrections themselves are rejected: reversing one would reactivate its target while the row
 * that replaced it stays in the ledger, double counting the trade.
 */
fun Ledger.reverseTransaction(id: String, now: Long): LedgerEdit {
    val target = transactions.firstOrNull { it.id == id } ?: return LedgerEdit.NotFound
    if (target.type == TransactionType.CORRECTION) return LedgerEdit.Invalid
    // Includes estimates already reversed by a CSV reconcile: skipping them would make the
    // existing correction point at a row that is no longer replayed.
    if (isReversed(target.id)) return LedgerEdit.AlreadyReversed
    if (target.status == TransactionStatus.SKIPPED) return LedgerEdit.AlreadyReversed
    // A DRIP buy belongs to the dividend it reinvested, so deleting the dividend removes it too.
    val linkedBuys = transactions.filter {
        it.linkedId == target.id && it.status != TransactionStatus.SKIPPED && !isReversed(it.id)
    }
    val linkedIds = linkedBuys.mapTo(hashSetOf(), Transaction::id)
    if (target.status == TransactionStatus.ESTIMATED || target.status == TransactionStatus.PENDING) {
        return LedgerEdit.Changed(
            copy(transactions = transactions.map {
                if (it.id == id || it.id in linkedIds) it.copy(status = TransactionStatus.SKIPPED) else it
            }),
            target.id,
        )
    }
    val corrections = linkedBuys.filter { it.status == TransactionStatus.CONFIRMED }.map { correctionFor(it, now) }
    return LedgerEdit.Changed(
        copy(transactions = transactions + listOf(correctionFor(target, now)) + corrections),
        target.id,
    )
}

/**
 * Adds already validated rows and reverses the rows the user chose to reconcile. Open estimates
 * and confirmed purchases that came from a recurring plan can both be replaced by the broker's
 * actual row; a skipped or ordinary confirmed row must not be reversed from a stale preview.
 */
fun Ledger.withImport(rows: List<Transaction>, reconcileIds: Set<String>, now: Long): Ledger {
    if (rows.isEmpty() && reconcileIds.isEmpty()) return this
    val targets = transactions.filter {
        it.id in reconcileIds && (
            it.status == TransactionStatus.ESTIMATED || it.status == TransactionStatus.PENDING ||
                (it.occurrenceId != null && it.status == TransactionStatus.CONFIRMED)
            )
    }
    val alreadyReversed = transactions.filter { it.type == TransactionType.CORRECTION }.mapNotNull { it.reversedId }.toSet()
    val corrections = targets.filterNot { it.id in alreadyReversed }.map { correctionFor(it, now) }
    // Imported rows keep the occurrence link of the row they replace, and the occurrence state
    // follows the replacement so the inbox no longer points at the reversed estimate.
    val replacedIds = targets.mapTo(hashSetOf(), Transaction::id)
    val replacements = rows.mapNotNull { row -> row.occurrenceId?.let { it to row } }.toMap()
    val updatedOccurrences = if (replacements.isEmpty()) occurrences else occurrences.map { state ->
        val replacement = replacements[state.key.id]
        val transactionId = state.transactionId
        if (replacement != null && transactionId != null && transactionId in replacedIds) {
            state.copy(status = replacement.status, transactionId = replacement.id)
        } else state
    }
    return copy(transactions = transactions + corrections + rows, occurrences = updatedOccurrences)
}

fun Ledger.isReversed(id: String): Boolean =
    transactions.any { it.type == TransactionType.CORRECTION && it.reversedId == id }

private fun correctionFor(target: Transaction, now: Long): Transaction = Transaction(
    id = UUID.randomUUID().toString(),
    symbol = target.symbol,
    type = TransactionType.CORRECTION,
    tradeTime = maxOf(now, target.tradeTime),
    currency = target.currency,
    source = TransactionSource.MANUAL,
    status = TransactionStatus.CONFIRMED,
    reversedId = target.id,
    note = "Correction of ${target.id}",
)
