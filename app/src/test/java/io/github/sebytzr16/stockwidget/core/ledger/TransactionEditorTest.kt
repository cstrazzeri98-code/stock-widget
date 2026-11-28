package io.github.sebytzr16.stockwidget.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class TransactionEditorTest {

    @Test
    fun validationCoversQuantityPriceFeesAndFx() {
        val buy = draft(TransactionType.BUY, quantity = "0", price = "10", fees = "-1", fx = "0")
        val errors = buy.errors()
        assertTrue(TransactionDraftError.QUANTITY_POSITIVE in errors)
        assertTrue(TransactionDraftError.FEES_NEGATIVE in errors)
        assertTrue(TransactionDraftError.FX_INVALID in errors)

        assertTrue(draft(TransactionType.SELL, quantity = "1", price = null).errors()
            .contains(TransactionDraftError.PRICE_REQUIRED))
        assertTrue(draft(TransactionType.FEE, price = null).errors()
            .contains(TransactionDraftError.AMOUNT_REQUIRED))
        assertTrue(draft(TransactionType.SPLIT, quantity = "-2").errors()
            .contains(TransactionDraftError.QUANTITY_POSITIVE))
        assertTrue(draft(TransactionType.BUY, quantity = "1", price = "10").errors().isEmpty())
    }

    @Test
    fun previewAppliesTheDraftOnTopOfHistory() {
        val history = listOf(
            trade("1", TransactionType.BUY, "10", "10"),
        )
        val buy = previewPosition(history, draft(TransactionType.BUY, quantity = "5", price = "20"))
        assertNotNull(buy)
        verify("15", buy!!.quantity)

        val sell = previewPosition(history, draft(TransactionType.SELL, quantity = "4", price = "30"))
        verify("6", sell!!.quantity)

        val split = previewPosition(history, draft(TransactionType.SPLIT, quantity = "2"))
        verify("20", split!!.quantity)

        assertNull(previewPosition(history, draft(TransactionType.BUY, quantity = "0", price = "1")))
    }

    @Test
    fun previewingAnEditExcludesTheRowBeingEdited() {
        val original = trade("1", TransactionType.BUY, "10", "10")
        val edited = previewEditPosition(
            listOf(original),
            "1",
            draft(TransactionType.BUY, quantity = "20", price = "12"),
        )
        assertNotNull(edited)
        verify("20", edited!!.quantity)
        verify("12", edited.averageCost)

        val estimate = trade("e1", TransactionType.BUY, "10", "10").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val editedEstimate = previewEditPosition(
            listOf(estimate),
            "e1",
            draft(TransactionType.BUY, quantity = "4", price = "9"),
        )
        verify("4", editedEstimate!!.quantity)
    }

    @Test
    fun editingAConfirmedRowKeepsTheOriginalAndAddsACorrection() {
        val original = trade("1", TransactionType.BUY, "10", "10")
        val ledger = Ledger(transactions = listOf(original))
        val edit = ledger.editTransaction("1", draft(TransactionType.BUY, quantity = "20", price = "12"), now = 2)
        assertTrue(edit is LedgerEdit.Changed)
        val changed = (edit as LedgerEdit.Changed).ledger
        assertEquals(3, changed.transactions.size)
        assertEquals(original, changed.transactions.first())
        assertTrue(changed.transactions.any { it.type == TransactionType.CORRECTION && it.reversedId == "1" })
        verify("20", ledgerPositions(changed.transactions).getValue("ABC").quantity)
        verify("12", ledgerPositions(changed.transactions).getValue("ABC").averageCost)
    }

    @Test
    fun editingAnEstimateReplacesTheRowInPlace() {
        val estimate = trade("e1", TransactionType.BUY, "10", "10").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val ledger = Ledger(transactions = listOf(estimate))
        val edit = ledger.editTransaction("e1", draft(TransactionType.BUY, quantity = "4", price = "9"), now = 2)
        val changed = (edit as LedgerEdit.Changed).ledger
        assertEquals(1, changed.transactions.size)
        assertEquals("e1", changed.transactions.single().id)
        assertEquals(TransactionStatus.ESTIMATED, changed.transactions.single().status)
        assertFalse(changed.transactions.any { it.type == TransactionType.CORRECTION })
        verify("4", ledgerPositions(changed.transactions).getValue("ABC").quantity)
    }

    @Test
    fun reversingAConfirmedRowUsesACorrectionAndEstimatesAreSkipped() {
        val confirmed = trade("1", TransactionType.BUY, "10", "10")
        val reversed = (Ledger(listOf(confirmed)).reverseTransaction("1", now = 5) as LedgerEdit.Changed).ledger
        verify("0", ledgerPositions(reversed.transactions).getValue("ABC").quantity)
        assertTrue(Ledger(transactions = reversed.transactions).isReversed("1"))

        val estimate = trade("2", TransactionType.BUY, "5", "5").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val skipped = (Ledger(listOf(estimate)).reverseTransaction("2", now = 6) as LedgerEdit.Changed).ledger
        assertEquals(TransactionStatus.SKIPPED, skipped.transactions.single().status)
        assertEquals(1, skipped.transactions.size)
    }

    @Test
    fun reversingACorrectionOrSkippedRowIsRejected() {
        val original = trade("1", TransactionType.BUY, "10", "10")
        val correction = Transaction(
            id = "c1",
            symbol = "ABC",
            type = TransactionType.CORRECTION,
            tradeTime = 2,
            source = TransactionSource.MANUAL,
            status = TransactionStatus.CONFIRMED,
            reversedId = "1",
        )
        val ledger = Ledger(listOf(original, correction))
        assertEquals(LedgerEdit.Invalid, ledger.reverseTransaction("c1", now = 3))
        assertEquals(1, ledger.transactions.count { it.type == TransactionType.CORRECTION })
        verify("0", ledgerPositions(ledger.transactions).getValue("ABC").quantity)

        val skipped = trade("s1", TransactionType.BUY, "5", "5")
            .copy(status = TransactionStatus.SKIPPED)
        assertEquals(LedgerEdit.AlreadyReversed, Ledger(listOf(skipped)).reverseTransaction("s1", now = 4))
        assertEquals(
            LedgerEdit.Invalid,
            Ledger(listOf(skipped)).editTransaction("s1", draft(TransactionType.BUY, "1", "1"), now = 5),
        )
    }

    @Test
    fun anEstimateAlreadyReconciledCannotBeReversedIntoAnOrphanCorrection() {
        val estimate = trade("e1", TransactionType.BUY, "5", "10").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val actual = trade("a1", TransactionType.BUY, "5", "10")
        val reconciled = Ledger(listOf(estimate)).withImport(listOf(actual), setOf("e1"), now = 10)
        assertEquals(LedgerEdit.AlreadyReversed, reconciled.reverseTransaction("e1", now = 11))
        assertEquals(TransactionStatus.ESTIMATED, reconciled.transactions.first { it.id == "e1" }.status)
        assertFalse(ledgerPositions(reconciled.transactions).getValue("ABC").hasInconsistency)
    }

    @Test
    fun editingOrReversingAMissingRowReportsNotFound() {
        val ledger = Ledger()
        assertEquals(LedgerEdit.NotFound, ledger.editTransaction("x", draft(TransactionType.BUY, "1", "1"), now = 1))
        assertEquals(LedgerEdit.NotFound, ledger.reverseTransaction("x", now = 1))
    }

    private fun draft(
        type: TransactionType,
        quantity: String? = null,
        price: String? = null,
        fees: String = "0",
        fx: String? = null,
    ) = TransactionDraft(
        symbol = "ABC",
        type = type,
        tradeTime = 1,
        quantity = quantity?.toBigDecimal(),
        unitPrice = price?.toBigDecimal(),
        currency = "USD",
        fees = fees.toBigDecimal(),
        fxRate = fx?.toBigDecimal(),
    )

    private fun trade(id: String, type: TransactionType, shares: String, price: String) =
        Transaction(id, "ABC", type, 1, shares.toBigDecimal(), price.toBigDecimal(), "USD", BigDecimal.ZERO)

    private fun verify(expected: String, actual: BigDecimal) =
        assertEquals(expected.toBigDecimal().stripTrailingZeros(), actual.stripTrailingZeros())
}
