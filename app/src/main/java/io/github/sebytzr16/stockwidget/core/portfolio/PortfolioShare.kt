package io.github.sebytzr16.stockwidget.core.portfolio

import java.math.BigDecimal
import java.math.MathContext

/** One slice of the snapshot's allocation donut. [value] is null when amounts are hidden. */
data class PortfolioShareSlice(
    val key: String,
    val percent: BigDecimal,
    val value: BigDecimal?,
    val colorIndex: Int,
)

/**
 * What the shared portfolio snapshot card shows, prepared without Android so the maths is
 * unit-tested: the value, today's change, total return and the top [PortfolioShareCard.TOP_SLICES]
 * holdings with everything else folded into one Other slice. When [hidden] is true — the app's
 * eye toggle — every amount is null and only the percentages remain, as the card promises.
 */
data class PortfolioShare(
    val currency: String,
    val value: BigDecimal?,
    val dayChange: BigDecimal?,
    val dayChangePercent: BigDecimal?,
    val totalReturn: BigDecimal?,
    val totalReturnPercent: BigDecimal?,
    val slices: List<PortfolioShareSlice>,
    /** A holding had no price when the snapshot was taken. */
    val partialPrices: Boolean,
    /** A holding or contribution had no exchange rate when the snapshot was taken. */
    val partialFx: Boolean,
    val hidden: Boolean,
) {
    /** Nothing priced to draw: the card is not offered. */
    val isEmpty: Boolean get() = value == null && slices.isEmpty()
}

object PortfolioShareCard {

    const val TOP_SLICES = 5

    private val HUNDRED = BigDecimal.valueOf(100)
    private val MC = MathContext.DECIMAL128
    private val ZERO = BigDecimal.ZERO

    fun model(summary: PortfolioAnalyticsSummary, hidden: Boolean): PortfolioShare {
        val totalReturn = PortfolioAnalytics.totalReturn(summary)
        // A partial day change would mix priced and unpriced holdings into one misleading sum,
        // so the card shows nothing rather than a percentage measured from an incomplete base.
        val dayChange = summary.dailyChange?.takeIf { summary.dailyChangeComplete }
        // A change percentage is measured from the value before that change, never from the
        // new total, so the figure matches the app's own day-change percentage.
        val previousValue = summary.marketValue?.let { dayChange?.let { day -> it.subtract(day) } }
        // Total return includes realized flows, but the denominator is only the remaining cost
        // basis, so a percentage would be meaningless once a position has been sold. Show it
        // only when the return is purely unrealized and both sides use the same basis.
        val returnMatchesCostBasis = totalReturn != null && summary.unrealizedGain != null &&
            totalReturn.compareTo(summary.unrealizedGain) == 0
        return PortfolioShare(
            currency = summary.currency,
            value = summary.marketValue.takeUnless { hidden },
            dayChange = dayChange.takeUnless { hidden },
            dayChangePercent = percentOf(dayChange, previousValue),
            totalReturn = totalReturn.takeUnless { hidden },
            totalReturnPercent = if (returnMatchesCostBasis) percentOf(totalReturn, summary.invested) else null,
            slices = slices(summary.holdings, hidden),
            partialPrices = summary.missingPrices.isNotEmpty(),
            partialFx = summary.missingFx.isNotEmpty() || !summary.contributionsComplete,
            hidden = hidden,
        )
    }

    private fun percentOf(amount: BigDecimal?, base: BigDecimal?): BigDecimal? {
        if (amount == null || base == null || base.signum() <= 0) return null
        return amount.multiply(HUNDRED).divide(base, MC)
    }

    private fun slices(holdings: List<HoldingAnalytics>, hidden: Boolean): List<PortfolioShareSlice> {
        // Reuse the dashboard's allocation grouping and palette so a holding gets the same
        // colour on the shared card as on the Portfolio donut.
        val slices = PortfolioAnalytics.allocation(holdings, AllocationDimension.ASSET).slices
        if (slices.isEmpty()) return emptyList()
        val head = slices.take(TOP_SLICES).toMutableList()
        val tail = slices.drop(TOP_SLICES)
        if (tail.isNotEmpty()) {
            val value = tail.fold(ZERO) { sum, slice -> sum.add(slice.value) }
            val percent = tail.fold(ZERO) { sum, slice -> sum.add(slice.percent) }
            val symbols = tail.flatMap { it.symbols }
            val existing = head.indexOfFirst { it.key == PortfolioAnalytics.OTHER_KEY }
            if (existing >= 0) {
                val other = head[existing]
                head[existing] = other.copy(
                    value = other.value.add(value),
                    percent = other.percent.add(percent),
                    symbols = other.symbols + symbols,
                )
            } else {
                head += AllocationSlice(
                    key = PortfolioAnalytics.OTHER_KEY,
                    value = value,
                    percent = percent,
                    colorIndex = tail.first().colorIndex,
                    symbols = symbols,
                )
            }
        }
        return head.map { slice ->
            PortfolioShareSlice(
                key = slice.key,
                percent = slice.percent,
                value = slice.value.takeUnless { hidden },
                colorIndex = slice.colorIndex,
            )
        }
    }
}
