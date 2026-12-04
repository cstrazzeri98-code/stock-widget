package io.github.sebytzr16.stockwidget.core.portfolio

import org.junit.Assert.assertEquals
import org.junit.Test

class RebalanceTest {
    private fun amounts(vararg entries: Pair<String, String>) =
        entries.associate { (symbol, amount) -> symbol to amount.toBigDecimal() }

    @Test
    fun directsContributionToAnUnderweightHoldingWithoutSelling() {
        val buys = Rebalance.buys(
            amounts("A" to "700", "B" to "300"), amounts("A" to "50", "B" to "50"), "100".toBigDecimal(), 2,
        )
        assertEquals(amounts("B" to "100.00"), buys)
    }

    @Test
    fun splitsBudgetProportionallyAndAssignsRoundingRemainder() {
        val buys = Rebalance.buys(
            amounts("C" to "20", "B" to "20", "A" to "50"),
            amounts("A" to "0", "B" to "50", "C" to "50"), "10.019".toBigDecimal(), 2,
        )
        assertEquals(amounts("B" to "5.01", "C" to "5.00"), buys)
    }

    @Test
    fun leavesCashUnspentWhenTargetDeficitsAreFilled() {
        val buys = Rebalance.buys(
            amounts("A" to "700", "B" to "300"), amounts("B" to "40"), "1000".toBigDecimal(), 0,
        )
        assertEquals(amounts("B" to "500"), buys)
    }

    @Test
    fun rejectsImpossibleTargetsAndCannotBuyLessThanAMinorUnit() {
        val values = amounts("A" to "0", "B" to "0")
        assertEquals(emptyMap<String, Any>(), Rebalance.buys(
            values, amounts("A" to "60", "B" to "60"), "100".toBigDecimal(), 2,
        ))
        assertEquals(emptyMap<String, Any>(), Rebalance.buys(
            values, amounts("A" to "50", "B" to "50"), "0.01".toBigDecimal(), 2,
        ))
    }
}
