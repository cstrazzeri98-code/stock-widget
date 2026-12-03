package io.github.sebytzr16.stockwidget.core.portfolio

import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortfolioShareTest {

    private fun buy(symbol: String, quantity: String, price: String) = Transaction(
        id = symbol,
        symbol = symbol,
        type = TransactionType.BUY,
        tradeTime = 0L,
        quantity = BigDecimal(quantity),
        unitPrice = BigDecimal(price),
        currency = "USD",
    )

    private fun summary(): PortfolioAnalyticsSummary {
        val transactions = (1..7).map { buy("S$it", "1", "100") }
        val quotes = (1..7).associate { index ->
            "S$index" to Quote("S$index", price = 100.0 + index, previousClose = 100.0, currency = "USD")
        }
        return PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD")
    }

    @Test
    fun topFiveHoldingsAndOneOtherSliceCoverEveryPosition() {
        val share = PortfolioShareCard.model(summary(), hidden = false)
        assertEquals(PortfolioShareCard.TOP_SLICES + 1, share.slices.size)
        assertEquals(PortfolioAnalytics.OTHER_KEY, share.slices.last().key)
        val percent = share.slices.fold(BigDecimal.ZERO) { sum, slice -> sum.add(slice.percent) }
        assertEquals(0, percent.compareTo(BigDecimal("100")))
        // Values are shown when amounts are visible.
        assertTrue(share.slices.all { it.value != null })
        // The named slices are largest first; Other is always the last slice, even when it is big.
        val named = share.slices.filter { it.key != PortfolioAnalytics.OTHER_KEY }
        assertTrue(named.zipWithNext().all { (a, b) -> a.percent >= b.percent })
        assertEquals(PortfolioAnalytics.OTHER_KEY, share.slices.last().key)
    }

    @Test
    fun sliceColorsMatchTheAppsAllocationColors() {
        // "A" and "M" collide in the palette. A is the smallest holding and is folded into the
        // card's Other slice, but the app's allocation still colours it first, so M must not
        // silently steal A's slot by being coloured over a smaller set of keys.
        val prices = listOf("M" to "100", "C" to "95", "D" to "90", "E" to "85", "F" to "80", "A" to "75", "B" to "70")
        val transactions = prices.map { (symbol, price) -> buy(symbol, "1", price) }
        val quotes = prices.associate { (symbol, price) ->
            symbol to Quote(symbol, price = price.toDouble(), previousClose = price.toDouble(), currency = "USD")
        }
        val summary = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD")
        val allocation = PortfolioAnalytics.allocation(summary.holdings, AllocationDimension.ASSET)
        val expected = allocation.slices.associate { it.key to it.colorIndex }

        val share = PortfolioShareCard.model(summary, hidden = false)
        val named = share.slices.filter { it.key != PortfolioAnalytics.OTHER_KEY }
        assertEquals(PortfolioShareCard.TOP_SLICES, named.size)
        named.forEach { assertEquals("color for ${it.key}", expected.getValue(it.key), it.colorIndex) }
    }

    @Test
    fun hiddenAmountsKeepOnlyPercentages() {
        val share = PortfolioShareCard.model(summary(), hidden = true)
        assertTrue(share.hidden)
        assertNull(share.value)
        assertNull(share.dayChange)
        assertNull(share.totalReturn)
        assertTrue(share.slices.isNotEmpty())
        assertTrue(share.slices.all { it.value == null && it.percent.signum() > 0 })
        // The percentages survive the mask, so the donut can still be drawn.
        assertEquals(0, share.slices.fold(BigDecimal.ZERO) { s, slice -> s.add(slice.percent) }.compareTo(BigDecimal("100")))
    }

    @Test
    fun dayChangePercentIsMeasuredFromTheValueBeforeTheChange() {
        val share = PortfolioShareCard.model(summary(), hidden = false)
        // Value is $728; each change is 1..7, so today is +$28 on a $700 prior close (+4%).
        assertEquals(0, share.dayChange?.compareTo(BigDecimal("28")))
        assertEquals(0, share.dayChangePercent?.compareTo(BigDecimal("4")))
    }

    @Test
    fun totalReturnPercentIsHiddenWhenRealizedFlowsBreakTheCostBasis() {
        // Buy 100 at $10, sell 99 at $11 and keep one share at $11: the realised $99 plus the
        // $1 unrealised must not be divided by the $10 remaining cost basis (a 1,000% return).
        val transactions = listOf(
            buy("X", "100", "10"),
            Transaction(
                id = "sell", symbol = "X", type = TransactionType.SELL, tradeTime = 1L,
                quantity = BigDecimal("99"), unitPrice = BigDecimal("11"), currency = "USD",
            ),
        )
        val quotes = mapOf("X" to Quote("X", price = 11.0, previousClose = 11.0, currency = "USD"))
        val share = PortfolioShareCard.model(PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD"), hidden = false)
        assertNull(share.totalReturnPercent)
        assertEquals(0, share.totalReturn?.compareTo(BigDecimal("100")))
    }

    @Test
    fun partialDayChangeIsNotShown() {
        // One holding has a previous close, the other does not, so the day change is incomplete.
        val transactions = listOf(buy("A", "1", "100"), buy("B", "1", "100"))
        val quotes = mapOf(
            "A" to Quote("A", price = 110.0, previousClose = 100.0, currency = "USD"),
            "B" to Quote("B", price = 100.0, currency = "USD"),
        )
        val share = PortfolioShareCard.model(PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD"), hidden = false)
        assertNull(share.dayChange)
        assertNull(share.dayChangePercent)
    }

    @Test
    fun missingPriceIsCarriedIntoTheCard() {
        val transactions = listOf(buy("A", "1", "100"), buy("B", "1", "100"))
        val quotes = mapOf("A" to Quote("A", price = 110.0, previousClose = 100.0, currency = "USD"))
        val share = PortfolioShareCard.model(PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD"), hidden = false)
        assertTrue(share.partialPrices)
    }

    @Test
    fun emptyPortfolioHasNothingToShare() {
        val empty = PortfolioAnalytics.summary(emptyList(), emptyMap(), emptyMap(), "USD")
        assertTrue(PortfolioShareCard.model(empty, hidden = false).isEmpty)
    }
}
