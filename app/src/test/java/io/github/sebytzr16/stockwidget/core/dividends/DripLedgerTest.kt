package io.github.sebytzr16.stockwidget.core.dividends

import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.LedgerEdit
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.editTransaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionDraft
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.ledgerPositions
import io.github.sebytzr16.stockwidget.core.ledger.reverseTransaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DripLedgerTest {

    private fun buy(id: String, qty: String, price: String) = Transaction(
        id = id, symbol = "KO", type = TransactionType.BUY, tradeTime = 1L,
        quantity = qty.toBigDecimal(), unitPrice = price.toBigDecimal(), currency = "USD",
    )

    private fun dividend(id: String, qty: String, price: String) = Transaction(
        id = id, symbol = "KO", type = TransactionType.DIVIDEND, tradeTime = 2L,
        quantity = qty.toBigDecimal(), unitPrice = price.toBigDecimal(), currency = "USD",
    )

    private fun dripBuy(id: String, dividendId: String, qty: String, price: String) = Transaction(
        id = id, symbol = "KO", type = TransactionType.BUY, tradeTime = 2L,
        quantity = qty.toBigDecimal(), unitPrice = price.toBigDecimal(), currency = "USD",
        source = TransactionSource.DRIP, linkedId = dividendId,
    )

    @Test
    fun reversingTheDividendReversesTheLinkedDripBuy() {
        val ledger = Ledger(listOf(buy("b1", "10", "40"), dividend("d1", "10", "2"), dripBuy("r1", "d1", "0.5", "40")))
        // Before: 10.5 shares.
        assertEquals(0, ledgerPositions(ledger.transactions).getValue("KO").quantity.compareTo("10.5".toBigDecimal()))

        val reversed = (ledger.reverseTransaction("d1", now = 10) as LedgerEdit.Changed).ledger
        // The dividend and its DRIP buy are both corrected, leaving the original 10 shares.
        assertEquals(0, ledgerPositions(reversed.transactions).getValue("KO").quantity.compareTo("10".toBigDecimal()))
        assertTrue(reversed.transactions.any { it.type == TransactionType.CORRECTION && it.reversedId == "r1" })
        assertTrue(reversed.transactions.any { it.type == TransactionType.CORRECTION && it.reversedId == "d1" })
    }

    @Test
    fun reversingTheDripBuyDirectlyDoesNotTouchTheDividend() {
        val ledger = Ledger(listOf(buy("b1", "10", "40"), dividend("d1", "10", "2"), dripBuy("r1", "d1", "0.5", "40")))
        val reversed = (ledger.reverseTransaction("r1", now = 10) as LedgerEdit.Changed).ledger
        assertTrue(reversed.transactions.none { it.type == TransactionType.CORRECTION && it.reversedId == "d1" })
        // Dividend cash stays; only the reinvested shares go.
        assertEquals(0, ledgerPositions(reversed.transactions).getValue("KO").dividends.compareTo("20".toBigDecimal()))
    }

    @Test
    fun editingTheDividendKeepsItsReinvestedShares() {
        val ledger = Ledger(listOf(buy("b1", "10", "40"), dividend("d1", "10", "2"), dripBuy("r1", "d1", "0.5", "40")))
        val draft = TransactionDraft(
            symbol = "KO", type = TransactionType.DIVIDEND, tradeTime = 2L,
            quantity = "10".toBigDecimal(), unitPrice = "3".toBigDecimal(), currency = "USD",
        )
        val change = ledger.editTransaction("d1", draft, now = 10) as LedgerEdit.Changed
        val edited = change.ledger
        // The old 0.5-share buy is reversed...
        assertTrue(edited.transactions.any { it.type == TransactionType.CORRECTION && it.reversedId == "r1" })
        // ...and the corrected $30 is reinvested at the same $40 close, so the shares are kept.
        val replacement = edited.transactions.single { it.id == change.transactionId }
        val newBuy = edited.transactions.single {
            it.source == TransactionSource.DRIP && it.linkedId == replacement.id
        }
        assertEquals(0, newBuy.quantity!!.compareTo("0.75".toBigDecimal()))
        assertEquals(0, ledgerPositions(edited.transactions).getValue("KO").quantity.compareTo("10.75".toBigDecimal()))
    }

    @Test
    fun editingAGeneratedDripBuyIsRejected() {
        val ledger = Ledger(listOf(dripBuy("r1", "d1", "0.5", "40")))
        val draft = TransactionDraft(
            symbol = "KO", type = TransactionType.BUY, tradeTime = 2L,
            quantity = "1".toBigDecimal(), unitPrice = "40".toBigDecimal(), currency = "USD",
        )
        assertEquals(LedgerEdit.Invalid, ledger.editTransaction("r1", draft, now = 10))
    }

    @Test
    fun linkedIdRoundTripsThroughTheCodec() {
        val ledger = Ledger(listOf(dividend("d1", "10", "2"), dripBuy("r1", "d1", "0.5", "40")))
        val decoded = LedgerCodec.decode(LedgerCodec.encode(ledger))
        assertEquals(ledger, decoded)
        assertEquals("d1", decoded.transactions.first { it.id == "r1" }.linkedId)
    }

    @Test
    fun olderLedgerRowsWithoutLinkedIdDecodeWithNull() {
        // A row written before DRIP shipped has no "linkedId" and source MANUAL.
        val json = """{"version":1,"transactions":[
            {"id":"b1","symbol":"KO","type":"BUY","tradeTime":1,"quantity":"10","unitPrice":"40",
             "currency":"USD","fees":"0","source":"MANUAL","status":"CONFIRMED"}],
            "plans":[],"occurrences":[]}"""
        val decoded = LedgerCodec.decode(json)
        assertEquals(1, decoded.transactions.size)
        assertNull(decoded.transactions.first().linkedId)
        assertEquals(TransactionSource.MANUAL, decoded.transactions.first().source)
    }
}
