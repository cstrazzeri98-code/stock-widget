package io.github.sebytzr16.stockwidget.core.dividends

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * Reinvesting a cash dividend: the cash it paid buys fractional shares at the close price on its
 * pay date. The buy row is linked back to the dividend so reversing the dividend removes it again.
 * All money maths uses [BigDecimal]; a missing or non-positive price yields no buy.
 */
object Drip {

    /** Fractional shares are kept to this many decimals, half-up, like a broker's DRIP. */
    const val SHARE_SCALE = 6

    /** The cash a dividend row paid: shares × per-share price, or the total when it has no quantity. */
    fun cash(dividend: Transaction): BigDecimal {
        val price = dividend.unitPrice ?: BigDecimal.ZERO
        val shares = dividend.quantity ?: BigDecimal.ONE
        return shares.multiply(price)
    }

    /** Shares bought by [cash] at [price]; null when either is unusable, or the result is zero. */
    fun shareCount(cash: BigDecimal, price: BigDecimal, scale: Int = SHARE_SCALE): BigDecimal? {
        if (cash.signum() <= 0 || price.signum() <= 0) return null
        return cash.divide(price, scale, RoundingMode.HALF_UP).takeIf { it.signum() > 0 }
    }

    /**
     * The linked DRIP buy for [dividend] at [closePrice], or null when no shares can be computed.
     * The cash and the chart close can arrive in different units (a £10 dividend against a 500p
     * close), so both are converted to the major currency before dividing; [quoteCurrency] is the
     * currency of [closePrice], which defaults to the dividend's own currency. The buy is written
     * in the dividend's major currency, the same unit the ledger stores the position in.
     */
    fun buyFor(
        dividend: Transaction,
        closePrice: BigDecimal,
        quoteCurrency: String = dividend.currency,
        scale: Int = SHARE_SCALE,
    ): Transaction? {
        val cashUnit = Currencies.unit(dividend.currency)
        val priceUnit = Currencies.unit(quoteCurrency)
        val cashMajor = cash(dividend).multiply(BigDecimal.valueOf(cashUnit.factor))
        val closeMajor = closePrice.multiply(BigDecimal.valueOf(priceUnit.factor))
        val shares = shareCount(cashMajor, closeMajor, scale) ?: return null
        return Transaction(
            id = UUID.randomUUID().toString(),
            symbol = dividend.symbol,
            type = TransactionType.BUY,
            tradeTime = dividend.tradeTime,
            quantity = shares,
            unitPrice = closeMajor,
            currency = cashUnit.major,
            source = TransactionSource.DRIP,
            status = TransactionStatus.CONFIRMED,
            note = "Dividend reinvestment",
            linkedId = dividend.id,
        )
    }

    /**
     * The close on the pay date from a daily series, falling back to the latest close before it.
     * [payTime] is the dividend's timestamp and [zone] the exchange's zone, since Yahoo's daily
     * bars are stamped at the session open and can fall later in the day than a midnight
     * timestamp. Returns null when no bar is early enough.
     */
    fun closeOn(points: List<PricePoint>, payTime: Long, zone: ZoneId = ZoneOffset.UTC): BigDecimal? {
        val payDate = dateIn(zone, payTime)
        val latest = points.filter { !dateIn(zone, it.time).isAfter(payDate) }.maxByOrNull { it.time } ?: return null
        // A close far from the pay date is not that session (a missed holiday week, or a series
        // that never reached the pay date); refuse it rather than reinvest at an unrelated price.
        if (dateIn(zone, latest.time) < payDate.minusDays(MAX_STALE_DAYS)) return null
        return latest.price.takeIf { it.isFinite() && it > 0.0 }?.let { BigDecimal.valueOf(it) }
    }

    private fun dateIn(zone: ZoneId, time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    /** How many days before the pay date a close may sit and still count as that session. */
    private const val MAX_STALE_DAYS = 10L
}
