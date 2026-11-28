package io.github.sebytzr16.stockwidget.core.recurring

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Instant

const val DAILY_CLOSE_NOTE = "Estimated using the regular-session daily close."

data class EstimateHistory(
    val currency: String,
    val intraday: List<PricePoint> = emptyList(),
    val daily: List<PricePoint> = emptyList(),
)

data class EstimatePrice(val value: BigDecimal, val time: Long, val usesDailyClose: Boolean = false)

fun estimatePrice(
    plan: RecurringPlan,
    due: ScheduledOccurrence,
    history: EstimateHistory,
    now: Long,
): EstimatePrice? {
    val factor = Currencies.unit(history.currency).factor.toBigDecimal()
    val bar = history.intraday.asSequence()
        .filter { it.isValid && it.time in due.session && it.time >= due.expectedAt && it.time <= now }
        .minByOrNull { it.time }
    if (bar != null) return EstimatePrice(bar.price.toBigDecimal() * factor, bar.time)
    if (!plan.allowCloseFallback || now < due.session.end) return null
    val close = history.daily.lastOrNull {
        it.isValid && Instant.ofEpochMilli(it.time).atZone(due.exchangeZone).toLocalDate() == due.sessionDate
    } ?: return null
    return EstimatePrice(close.price.toBigDecimal() * factor, due.session.end, usesDailyClose = true)
}

/** Cash and estimated fees are denominated in funding currency. Ledger prices and fees use trading currency. */
fun estimateTransaction(
    plan: RecurringPlan,
    due: ScheduledOccurrence,
    history: EstimateHistory,
    now: Long,
    fundingFx: BigDecimal? = null,
    homeFx: BigDecimal? = null,
): Transaction {
    val price = estimatePrice(plan, due, history, now)
    val currency = Currencies.unit(history.currency).major
    val fx = if (currency.isNotEmpty() && currency == plan.fundingCurrency) BigDecimal.ONE
        else fundingFx?.takeIf { it.signum() > 0 }
    val shares = plan.shares ?: if (price != null && fx != null && plan.amountCash != null) {
        (plan.amountCash - plan.estimatedFees)
            .divide(price.value * fx, plan.fractionalScale, RoundingMode.DOWN)
            .takeIf { it.signum() > 0 }
    } else null
    val fees = if (plan.estimatedFees.signum() == 0) BigDecimal.ZERO
        else fx?.let { plan.estimatedFees.divide(it, MathContext.DECIMAL128) }
    val estimated = price != null && currency.isNotEmpty() && shares != null && fees != null
    return Transaction(
        id = "recurring:${due.key.id}",
        symbol = plan.symbol,
        type = TransactionType.BUY,
        tradeTime = price?.time ?: due.expectedAt,
        quantity = shares,
        unitPrice = price?.value,
        currency = currency,
        fees = fees ?: BigDecimal.ZERO,
        fxRate = homeFx?.takeIf { it.signum() > 0 },
        source = TransactionSource.ESTIMATED,
        status = if (estimated) TransactionStatus.ESTIMATED else TransactionStatus.PENDING,
        occurrenceId = due.key.id,
        note = DAILY_CLOSE_NOTE.takeIf { price?.usesDailyClose == true },
    )
}

internal val PricePoint.isValid: Boolean get() = price.isFinite() && price > 0
