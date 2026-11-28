package io.github.sebytzr16.stockwidget.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class LedgerPositionsTest {
    @Test
    fun weightedAveragePartialSellSplitDividendAndFees() {
        val result = position(
            trade(1, TransactionType.BUY, "10", "10", "2"),
            trade(2, TransactionType.BUY, "10", "20", "2"),
            trade(3, TransactionType.SELL, "5", "30", "1"),
            trade(4, TransactionType.DIVIDEND, "15", "0.20"),
            trade(5, TransactionType.SPLIT, "2"),
            trade(6, TransactionType.FEE, fees = "0.50"),
        )
        verify("30", result.quantity)
        verify("7.6", result.averageCost)
        verify("228", result.investedAmount)
        verify("73", result.realizedGain)
        verify("5.5", result.fees)
        verify("0.5", result.standaloneFees)
        verify("3", result.dividends)
        assertFalse(result.hasInconsistency)
        assertFalse(result.containsEstimates)
    }

    @Test
    fun correctionsReplayHistoryAndCanThemselvesBeReversed() {
        val first = trade(1, TransactionType.BUY, "10", "10")
        val second = trade(2, TransactionType.BUY, "10", "20", "2")
        val sell = trade(3, TransactionType.SELL, "5", "30", "1")
        val correction = trade(4, TransactionType.CORRECTION).copy(reversedId = second.id)
        val restored = trade(5, TransactionType.CORRECTION).copy(reversedId = correction.id)

        val corrected = position(correction, sell, second, first)
        verify("5", corrected.quantity)
        verify("50", corrected.investedAmount)
        verify("99", corrected.realizedGain)
        verify("1", corrected.fees)
        assertFalse(corrected.hasInconsistency)
        assertEquals(position(first, second, sell), position(first, second, sell, correction, restored))
        assertTrue(position(first, correction.copy(reversedId = "missing")).hasInconsistency)
    }

    @Test
    fun oversellClampsAndFlagsInconsistency() {
        val result = position(
            trade(1, TransactionType.BUY, "3", "10"),
            trade(2, TransactionType.SELL, "5", "20", "2"),
        )
        verify("0", result.quantity)
        verify("0", result.investedAmount)
        verify("28", result.realizedGain)
        assertTrue(result.hasInconsistency)
    }

    @Test
    fun skipsPendingAndSkippedAndFlagsCountedEstimates() {
        val base = trade(1, TransactionType.BUY, "0.10000001", "1")
        val pending = trade(2, TransactionType.BUY, "999", "1").copy(status = TransactionStatus.PENDING)
        val skipped = trade(3, TransactionType.SELL, "99", "1").copy(status = TransactionStatus.SKIPPED)
        val estimated = trade(4, TransactionType.BUY, "0.20000002", "1").copy(status = TransactionStatus.ESTIMATED)
        val result = position(base, pending, skipped, estimated)
        verify("0.30000003", result.quantity)
        verify("0.30000003", result.investedAmount)
        assertTrue(result.containsEstimates)
        val reversal = trade(5, TransactionType.CORRECTION).copy(reversedId = estimated.id)
        assertFalse(position(base, pending, skipped, estimated, reversal).containsEstimates)
    }

    private fun position(vararg trades: Transaction): LedgerPosition = ledgerPositions(trades.toList()).getValue("ABC")

    private fun verify(expected: String, actual: BigDecimal) =
        assertEquals(expected.toBigDecimal().stripTrailingZeros(), actual.stripTrailingZeros())

    private fun trade(id: Long, type: TransactionType, shares: String? = null, price: String? = null, fees: String = "0") =
        Transaction(id.toString(), "ABC", type, id, shares?.toBigDecimal(), price?.toBigDecimal(), "USD", fees.toBigDecimal())
}
