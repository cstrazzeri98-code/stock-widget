package io.github.sebytzr16.stockwidget.core.ledger

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.MarketData
import java.math.BigDecimal
import java.util.UUID

data class HoldingInput(val quantity: BigDecimal, val averageCost: BigDecimal, val quoteCurrency: String)

internal fun migrateHoldings(holdings: Map<String, Holding>, market: MarketData, now: Long): Ledger =
    Ledger(transactions = holdings.map { (symbol, holding) ->
        val unit = Currencies.unit(holding.costCurrency.ifBlank { market.quotes[symbol]?.currency.orEmpty() })
        val cost = holding.averageCostExact ?: holding.avgCost.toBigDecimal()
        val quantity = holding.quantityExact ?: holding.shares.toBigDecimal()
        val flagged = holding.containsEstimates || holding.hasInconsistency
        Transaction(
            id = "mig-$symbol",
            symbol = symbol,
            type = if (quantity.signum() == 0 && flagged) TransactionType.POSITION_ADJUSTMENT
                else TransactionType.OPENING_BALANCE,
            tradeTime = now,
            quantity = quantity,
            unitPrice = if (unit.factor == 1.0) cost else cost * unit.factor.toBigDecimal(),
            currency = unit.major,
            source = TransactionSource.MIGRATED,
            status = if (flagged) TransactionStatus.ESTIMATED else TransactionStatus.CONFIRMED,
            note = "Opening balance migrated from v1 holding",
            hasInconsistency = holding.hasInconsistency,
        ).also { require(symbol.isNotBlank() && it.hasRequiredValues()) }
    })

internal class HoldingCurrencyMismatch : IllegalArgumentException()

/** An adjustment sets the remaining shares and basis after the existing history. */
internal fun Ledger.adjustPosition(symbol: String, input: HoldingInput?, now: Long): Ledger {
    val history = transactions.filter { it.symbol == symbol }
    val position = ledgerPositions(history)[symbol] ?: LedgerPosition()
    val unit = Currencies.unit(input?.quoteCurrency.orEmpty())
    val quantity = input?.quantity ?: BigDecimal.ZERO
    val enteredCost = input?.averageCost ?: BigDecimal.ZERO
    require(symbol.isNotBlank() && quantity.signum() >= 0 && enteredCost.signum() >= 0)
    require(input == null || (quantity.signum() > 0 && quantity.toDouble().isFinite() && enteredCost.toDouble().isFinite()))
    if (unit.major.isNotBlank() && position.currency.isNotBlank() && unit.major != position.currency) {
        throw HoldingCurrencyMismatch()
    }
    val factor = if (unit.factor == 1.0) BigDecimal.ONE else unit.factor.toBigDecimal()
    val cost = enteredCost * factor
    val currentCost = if (position.currency.isBlank()) position.averageCost * factor else position.averageCost
    val dismissWarning = input == null && !position.isClosed && (position.containsEstimates || position.hasInconsistency)
    if (!dismissWarning && position.quantity.compareTo(quantity) == 0 &&
        (input == null || currentCost.compareTo(cost) == 0)
    ) return this
    return copy(transactions = transactions + Transaction(
        id = UUID.randomUUID().toString(),
        symbol = symbol,
        type = TransactionType.POSITION_ADJUSTMENT,
        tradeTime = maxOf(now, history.maxOfOrNull { it.tradeTime } ?: now),
        quantity = quantity,
        unitPrice = cost,
        currency = unit.major.ifBlank { position.currency },
    ))
}

/** Zero-share warnings stay visible until the user explicitly closes the position. */
internal fun Ledger.displayHoldings(): Map<String, Holding> =
    ledgerPositions(transactions).mapNotNull { (symbol, position) ->
        if (position.isClosed) return@mapNotNull null
        if (position.quantity.signum() <= 0 && !position.containsEstimates && !position.hasInconsistency) null
        else symbol to Holding(
            position.quantity.toDouble(), position.averageCost.toDouble(),
            position.quantity, position.averageCost, position.currency,
            position.containsEstimates, position.hasInconsistency,
        )
    }.toMap()
