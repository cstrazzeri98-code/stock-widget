package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.PricePoint
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

enum class DcaCadence { WEEKLY, MONTHLY }

data class DcaInput(
    val amount: BigDecimal,
    val cadence: DcaCadence,
    val startDate: LocalDate,
    /** Historical closes, any order; each point is one trading day. */
    val series: List<PricePoint>,
    /** True when the closes already include dividends (an adjusted series). */
    val dividendAdjusted: Boolean = false,
)

/** One scheduled contribution, filled at the next available close on or after its date. */
data class DcaPurchase(
    val scheduled: LocalDate,
    val traded: LocalDate,
    val price: BigDecimal,
    val shares: BigDecimal,
)

data class DcaResult(
    val purchases: List<DcaPurchase>,
    val invested: BigDecimal,
    val shares: BigDecimal,
    val lastDate: LocalDate?,
    val lastPrice: BigDecimal?,
    val value: BigDecimal?,
    val gain: BigDecimal?,
    val returnPercent: Double?,
    val dividendAdjusted: Boolean,
) {
    /** True when the series has no fillable date for the first scheduled purchase. */
    val empty: Boolean get() = purchases.isEmpty()
}

/**
 * Historical recurring-investment simulator. A contribution is scheduled every week or
 * month from [DcaInput.startDate]; when that day is not a trading day the next available
 * close is used, so weekend and holiday buys fill on the next trading day. Shares keep
 * DECIMAL128 precision and money is rounded half-up to cents. The return is
 * (value - invested) / invested; dividends are only included when the series itself is
 * adjusted ([DcaInput.dividendAdjusted]).
 */
object BacktestDca {

    fun run(input: DcaInput): DcaResult {
        val amount = input.amount.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val closes = input.series
            .filter { it.price.isFinite() && it.price > 0.0 }
            .sortedBy { it.time }
            .map { dateOf(it.time) to it }
        if (closes.isEmpty() || amount.signum() == 0) {
            return DcaResult(
                purchases = emptyList(),
                invested = BigDecimal.ZERO.setScale(2),
                shares = BigDecimal.ZERO,
                lastDate = null,
                lastPrice = null,
                value = null,
                gain = null,
                returnPercent = null,
                dividendAdjusted = input.dividendAdjusted,
            )
        }
        val lastDate = closes.last().first
        val purchases = ArrayList<DcaPurchase>()
        var index = 0
        while (true) {
            val scheduled = scheduleAt(input.startDate, input.cadence, index)
            if (scheduled > lastDate || purchases.size >= MAX_PURCHASES) break
            index++
            val position = firstIndexAtOrAfter(closes, scheduled) ?: break
            val (traded, point) = closes[position]
            val price = BigDecimal.valueOf(point.price)
            purchases += DcaPurchase(scheduled, traded, price, amount.divide(price, MathContext.DECIMAL128))
        }
        if (purchases.isEmpty()) {
            // A series that ends before the first scheduled date is no data, not a zero result.
            return DcaResult(
                purchases = emptyList(),
                invested = BigDecimal.ZERO.setScale(2),
                shares = BigDecimal.ZERO,
                lastDate = lastDate,
                lastPrice = BigDecimal.valueOf(closes.last().second.price),
                value = null,
                gain = null,
                returnPercent = null,
                dividendAdjusted = input.dividendAdjusted,
            )
        }
        val invested = amount.multiply(BigDecimal.valueOf(purchases.size.toLong())).setScale(2, RoundingMode.HALF_UP)
        val shares = purchases.fold(BigDecimal.ZERO) { total, purchase -> total + purchase.shares }
        val lastClose = BigDecimal.valueOf(closes.last().second.price)
        val value = shares.multiply(lastClose).setScale(2, RoundingMode.HALF_UP)
        val gain = value.subtract(invested)
        val returnPercent = if (invested.signum() > 0) gain.toDouble() / invested.toDouble() * 100.0 else null
        return DcaResult(
            purchases = purchases,
            invested = invested,
            shares = shares,
            lastDate = lastDate,
            lastPrice = lastClose,
            value = value,
            gain = gain,
            returnPercent = returnPercent,
            dividendAdjusted = input.dividendAdjusted,
        )
    }

    /**
     * The symbols whose price is already in [home]. A backtest divides the home-currency
     * amount by the quoted price, so another currency (or a minor unit such as GBp) would
     * misstate both shares and value.
     */
    fun sameCurrencySymbols(
        symbols: Collection<String>,
        currencyOf: Map<String, String>,
        home: String,
    ): List<String> = symbols.distinct().filter { symbol ->
        val currency = currencyOf[symbol] ?: return@filter false
        val unit = Currencies.unit(currency)
        unit.factor == 1.0 && unit.major.equals(home, ignoreCase = true)
    }

    /** The [index]th scheduled date; monthly dates clamp to shorter months like the calendar. */
    fun scheduleAt(start: LocalDate, cadence: DcaCadence, index: Int): LocalDate = when (cadence) {
        DcaCadence.WEEKLY -> start.plusWeeks(index.toLong())
        DcaCadence.MONTHLY -> start.plusMonths(index.toLong())
    }

    fun dateOf(epochMs: Long): LocalDate =
        Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate()

    /** First close on or after [day] in the date-sorted list. */
    private fun firstIndexAtOrAfter(closes: List<Pair<LocalDate, PricePoint>>, day: LocalDate): Int? {
        var low = 0
        var high = closes.lastIndex
        var found: Int? = null
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (closes[mid].first >= day) {
                found = mid
                high = mid - 1
            } else {
                low = mid + 1
            }
        }
        return found
    }

    private const val MAX_PURCHASES = 2_000
}
