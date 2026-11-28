package io.github.sebytzr16.stockwidget.core.ledger

import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.MarketData
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.StorageNoticeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Locale

class LedgerReviewTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun savesMalformedAndDuplicateRowsVerbatimThroughAnEdit() {
        val opening = row("buy", TransactionType.BUY, 1, "2", "10")
        val malformed = """  { "id" : "invalid", "quantity" : "abc", "note" : "quote: \" [x],}" }  """
        val duplicate = """ { "type":"BUY", "symbol":"ABC", "id":"buy", "tradeTime":2,"quantity":"100","unitPrice":"2","currency":"USD","source":"MANUAL","status":"CONFIRMED","fees":"0" } """
        val rawPlan = """ { "id":"invalid-plan", "cadence":"?" } """
        val rawOccurrence = """ { "planId":"invalid-plan", "status":"?" } """
        val original = LedgerCodec.encode(Ledger(listOf(opening)))
            .replace("}],\"plans\":[]", "} ,$malformed,$duplicate],\"plans\":[$rawPlan]")
            .replace("\"occurrences\":[]", "\"occurrences\":[$rawOccurrence]")
        val file = temp.newFile("ledger.json").apply { writeText(original) }
        val store = FileStore(temp.root)
        val loaded = store.loadLedger()
        assertEquals(StorageNoticeKind.LEDGER_ROWS_PRESERVED, loaded.notices.single().kind)
        val ledger = requireNotNull(loaded.ledger)
        assertEquals(listOf(opening), ledger.transactions)
        assertThrows(IOException::class.java) { store.saveLedger(ledger.copy(rawRows = RawLedgerRows())) }
        assertEquals(original, file.readText())
        store.saveLedger(ledger.adjustPosition("ABC", HoldingInput("3".toBigDecimal(), "11".toBigDecimal(), "USD"), 10))
        val saved = file.readText()
        for (raw in listOf(malformed, duplicate, rawPlan, rawOccurrence)) assertTrue(saved.contains(raw))
        val reopened = store.loadLedger().ledger!!
        assertEquals(ledger.rawRows, reopened.rawRows)
        assertEquals(2, reopened.transactions.size)
    }

    @Test
    fun resolvesBackdatedCorrectionsByIdAndFlagsCycles() {
        val buy = row("buy", TransactionType.BUY, 1_793_549_400_000, "2", "10")
        val correction = row("correction", TransactionType.CORRECTION, 1_793_493_600_000).copy(reversedId = buy.id)
        val cancelled = ledgerPositions(listOf(buy, correction)).getValue("ABC")
        assertEquals(0, cancelled.quantity.signum())
        assertFalse(cancelled.hasInconsistency)
        val restore = row("restore", TransactionType.CORRECTION, 1).copy(reversedId = correction.id)
        assertEquals("2".toBigDecimal(), ledgerPositions(listOf(buy, correction, restore)).getValue("ABC").quantity)
        val cycle = correction.copy(reversedId = restore.id)
        val cyclic = ledgerPositions(listOf(buy, cycle, restore)).getValue("ABC")
        assertTrue(cyclic.hasInconsistency)
        assertEquals("2".toBigDecimal(), cyclic.quantity)
    }

    @Test
    fun projectionKeepsEstimateAndZeroShareOversellWarnings() {
        val estimated = row("buy", TransactionType.BUY, 1, "3", "10").copy(status = TransactionStatus.ESTIMATED)
        val oversell = row("sell", TransactionType.SELL, 2, "5", "20")
        val holdings = Ledger(listOf(estimated, oversell)).displayHoldings()
        val holding = holdings.getValue("ABC")
        assertEquals(0.0, holding.shares, 0.0)
        assertTrue(holding.containsEstimates)
        assertTrue(holding.hasInconsistency)
        assertTrue(Ledger(listOf(estimated)).displayHoldings().getValue("ABC").containsEstimates)
        assertFalse(Ledger(listOf(estimated.copy(status = TransactionStatus.CONFIRMED))).displayHoldings().getValue("ABC").containsEstimates)
    }

    @Test
    fun exactEditorPrefillIsANoOpAndEditedDecimalsSurvive() {
        val row = row("buy", TransactionType.BUY, 1, "0.123456789012345789", "88.123456789123456789123456789123456789")
        val ledger = Ledger(listOf(row))
        val holding = ledger.displayHoldings().getValue("ABC")
        for (locale in listOf(Locale.US, Locale.GERMANY)) {
            val quantity = Fmt.parseDecimal(Fmt.plainDecimal(holding.quantityExact!!, locale), locale)!!
            val cost = Fmt.parseDecimal(Fmt.plainDecimal(holding.costInQuoteUnits("USD"), locale), locale)!!
            assertEquals(row.quantity, quantity)
            assertEquals(row.unitPrice, cost)
            assertSame(ledger, ledger.adjustPosition("ABC", HoldingInput(quantity, cost, "USD"), 2))
            assertEquals(0, "40.123".toBigDecimal().compareTo(
                Fmt.parseDecimal(Fmt.plainDecimal("40.123".toBigDecimal(), locale), locale)!!,
            ))
        }
        val edited = HoldingInput("0.123456789012345788".toBigDecimal(), "88.123456789123456789123456789123456788".toBigDecimal(), "USD")
        val reopened = LedgerCodec.decode(LedgerCodec.encode(ledger.adjustPosition("ABC", edited, 2)))
        val position = reopened.displayHoldings().getValue("ABC")
        assertEquals(edited.quantity, position.quantityExact)
        assertEquals(edited.averageCost, position.averageCostExact)
    }

    @Test
    fun minorUnitMigrationAndTradesUseMajorCurrencyWithoutScalingCostTwice() {
        for ((minor, major) in listOf("GBp" to "GBP", "ZAc" to "ZAR", "ILA" to "ILS")) {
            val quote = Quote("ABC", price = 400.0, currency = minor)
            val legacy = migrateHoldings(mapOf("ABC" to Holding(2.0, 250.0)), MarketData(mapOf("ABC" to quote)), 1)
            val opening = legacy.transactions.single()
            assertEquals(major, opening.currency)
            assertEquals(0, "2.50".toBigDecimal().compareTo(opening.unitPrice))
            val sell = row("sell", TransactionType.SELL, 2, "1", "4").copy(currency = major)
            val buy = row("more", TransactionType.BUY, 3, "1", "350").copy(currency = minor)
            val ledger = legacy.copy(transactions = listOf(opening, sell, buy))
            val position = ledgerPositions(ledger.transactions).getValue("ABC")
            assertFalse(position.hasInconsistency)
            assertEquals(0, "1.50".toBigDecimal().compareTo(position.realizedGain))
            assertEquals(0, "6.00".toBigDecimal().compareTo(position.investedAmount))
            val holding = ledger.displayHoldings().getValue("ABC")
            assertEquals(0, "300".toBigDecimal().compareTo(holding.costInQuoteUnits(minor)))
            assertEquals(6.0, Portfolio.position(holding, quote).cost, 0.0001)
            assertSame(ledger, ledger.adjustPosition("ABC", HoldingInput("2".toBigDecimal(), "300".toBigDecimal(), minor), 4))
        }
    }

    private fun row(id: String, type: TransactionType, time: Long, quantity: String? = null, price: String? = null) =
        Transaction(id, "ABC", type, time, quantity?.toBigDecimal(), price?.toBigDecimal(), "USD")
}
