package io.github.sebytzr16.stockwidget.core.ledger

import io.github.sebytzr16.stockwidget.core.Currencies
import java.math.BigDecimal
import java.math.MathContext

data class LedgerPosition(
    val quantity: BigDecimal = BigDecimal.ZERO,
    val averageCost: BigDecimal = BigDecimal.ZERO,
    /** Remaining cost basis, including acquisition fees. */
    val investedAmount: BigDecimal = BigDecimal.ZERO,
    val realizedGain: BigDecimal = BigDecimal.ZERO,
    val fees: BigDecimal = BigDecimal.ZERO,
    /**
     * Fees recorded by standalone FEE transactions. Trade fees are already netted into the
     * cost basis and realized gain, so only these are additional expenses.
     */
    val standaloneFees: BigDecimal = BigDecimal.ZERO,
    val dividends: BigDecimal = BigDecimal.ZERO,
    val currency: String = "",
    val containsEstimates: Boolean = false,
    val hasInconsistency: Boolean = false,
    val isClosed: Boolean = false,
)

/**
 * Informational weighted-average accounting, unsuitable for tax reporting. Money is in the
 * symbol's transaction currency; rows in a different known currency are flagged and omitted.
 * Historical FX rates are retained on transactions for consumers that need a home-currency view.
 * Equal timestamps are replayed in ledger order. Corrections resolve by ID before replay.
 */
fun ledgerPositions(transactions: List<Transaction>): Map<String, LedgerPosition> {
    val positions = LinkedHashMap<String, LedgerPosition>()
    fun flag(trade: Transaction, invalid: Boolean) {
        val position = positions[trade.symbol] ?: LedgerPosition()
        positions[trade.symbol] = position.copy(
            hasInconsistency = position.hasInconsistency || invalid || trade.hasInconsistency,
            containsEstimates = position.containsEstimates || trade.isEstimate,
        )
    }
    for (trade in resolvedLedgerTransactions(transactions, ::flag)) {
        val position = positions[trade.symbol] ?: LedgerPosition()
        positions[trade.symbol] = position.applyLedgerTrade(trade)
    }
    return positions.mapValues { (_, position) ->
        val average = if (position.quantity.signum() == 0) BigDecimal.ZERO
            else position.investedAmount.divideCost(position.quantity)
        position.copy(averageCost = average)
    }
}

/** Active rows after corrections, in ledger replay order. */
internal fun resolvedLedgerTransactions(
    transactions: List<Transaction>,
    onCorrection: (Transaction, Boolean) -> Unit = { _, _ -> },
): List<Transaction> {
    val ordered = transactions.filter {
        it.status == TransactionStatus.CONFIRMED || it.status == TransactionStatus.ESTIMATED
    }.distinctBy { it.id }
    val byId = ordered.associateBy { it.id }
    val inactiveById = transactions.filter { it.status == TransactionStatus.PENDING }.associateBy { it.id }
    val targets = ordered.filter { it.type == TransactionType.CORRECTION }.mapNotNull { correction ->
        val target = byId[correction.reversedId]
        if (target == null || target.id == correction.id || target.symbol != correction.symbol) null
        else correction.id to target.id
    }.toMap()
    val incoming = targets.values.groupingBy { it }.eachCount().toMutableMap()
    val ready = ArrayDeque(ordered.filter { it.id !in incoming })
    val reversed = HashSet<String>()
    val visited = HashSet<String>()
    while (ready.isNotEmpty()) {
        val trade = ready.removeFirst()
        visited += trade.id
        if (trade.type != TransactionType.CORRECTION) continue
        val target = targets[trade.id]
        if (trade.id !in reversed) {
            val pending = inactiveById[trade.reversedId]
            val replacesPending = pending != null && pending.symbol == trade.symbol &&
                trade.occurrenceId != null && trade.occurrenceId == pending.occurrenceId
            onCorrection(trade, target == null && !replacesPending)
            if (target != null) reversed += target
        }
        if (target != null) {
            val remaining = incoming.getValue(target) - 1
            incoming[target] = remaining
            if (remaining == 0) ready.addLast(byId.getValue(target))
        }
    }
    // Any unvisited corrections form cycles. Ignore their effects and flag the symbol.
    for (trade in ordered) if (trade.id !in visited) onCorrection(trade, true)
    return ordered.filter { it.id !in reversed && it.type != TransactionType.CORRECTION }.sortedBy { it.tradeTime }
}

private val Transaction.isEstimate: Boolean
    get() = status == TransactionStatus.ESTIMATED || source == TransactionSource.ESTIMATED

private fun BigDecimal.divideCost(shares: BigDecimal): BigDecimal = try {
    divide(shares)
} catch (_: ArithmeticException) {
    divide(shares, MathContext.DECIMAL128)
}

internal fun Transaction.hasRequiredValues(): Boolean = when (type) {
    TransactionType.BUY, TransactionType.SELL, TransactionType.OPENING_BALANCE ->
        quantity?.signum() == 1 && unitPrice != null && unitPrice.signum() >= 0
    TransactionType.DIVIDEND ->
        unitPrice != null && unitPrice.signum() >= 0 && (quantity == null || quantity.signum() == 1)
    TransactionType.FEE ->
        unitPrice == null || unitPrice.signum() >= 0
    TransactionType.SPLIT -> quantity?.signum() == 1
    TransactionType.CORRECTION -> !reversedId.isNullOrBlank()
    TransactionType.POSITION_ADJUSTMENT ->
        quantity != null && quantity.signum() >= 0 && unitPrice != null && unitPrice.signum() >= 0
}

internal fun LedgerPosition.applyLedgerTrade(trade: Transaction): LedgerPosition {
    val estimated = containsEstimates || trade.isEstimate
    val monetary = trade.type != TransactionType.SPLIT || trade.fees.signum() != 0
    val unit = Currencies.unit(trade.currency)
    if (!trade.hasRequiredValues() || trade.fees.signum() < 0 ||
        (monetary && currency.isNotEmpty() && unit.major.isNotEmpty() && unit.major != currency)
    ) {
        return copy(containsEstimates = estimated, hasInconsistency = true, isClosed = false)
    }

    val shares = trade.quantity ?: BigDecimal.ONE
    val factor = unit.factor.takeIf { it != 1.0 }?.toBigDecimal() ?: BigDecimal.ONE
    val price = (trade.unitPrice ?: BigDecimal.ZERO) * factor
    val tradeFees = trade.fees * factor
    val updated = copy(
        fees = fees + tradeFees,
        currency = if (monetary && currency.isEmpty()) unit.major else currency,
        containsEstimates = estimated,
        hasInconsistency = hasInconsistency || trade.hasInconsistency,
        isClosed = isClosed && !trade.isEstimate && !trade.hasInconsistency,
    )
    return when (trade.type) {
        TransactionType.BUY, TransactionType.OPENING_BALANCE -> updated.copy(
            quantity = quantity + shares,
            investedAmount = investedAmount + shares * price + tradeFees,
            isClosed = false,
        )
        TransactionType.SELL -> {
            val sold = shares.min(quantity)
            val released = if (sold.compareTo(quantity) == 0) investedAmount
                else (investedAmount * sold).divideCost(quantity)
            // Count only covered shares in proceeds, and account for the recorded fee once.
            updated.copy(
                quantity = quantity - sold,
                investedAmount = investedAmount - released,
                realizedGain = realizedGain + sold * price - tradeFees - released,
                hasInconsistency = updated.hasInconsistency || shares > quantity,
                isClosed = updated.isClosed && shares <= quantity,
            )
        }
        TransactionType.DIVIDEND -> updated.copy(dividends = dividends + shares * price)
        // Standalone fees are reported as expenses separately from trading gains. Older rows
        // record the amount in unitPrice, others in the fees field; both count here once.
        TransactionType.FEE -> {
            val amount = if (trade.fees.signum() == 0) price else tradeFees
            if (amount.signum() == 0) updated else updated.copy(
                fees = if (trade.fees.signum() == 0) updated.fees + amount else updated.fees,
                standaloneFees = updated.standaloneFees + amount,
            )
        }
        TransactionType.SPLIT -> updated.copy(quantity = quantity * shares)
        // A position edit establishes a new remaining basis without rewriting prior trades.
        TransactionType.POSITION_ADJUSTMENT -> updated.copy(
            quantity = shares,
            investedAmount = shares * price,
            isClosed = shares.signum() == 0 && trade.source == TransactionSource.MANUAL && !trade.isEstimate,
        )
        TransactionType.CORRECTION -> error("Corrections must be resolved before replay")
    }
}
