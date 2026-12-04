package io.github.sebytzr16.stockwidget.core.ledger

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class LedgerCodecTest {
    private val purchase = Transaction(
        id = "buy-1",
        symbol = "BTC-USD",
        type = TransactionType.BUY,
        tradeTime = 1_700_000_000_123,
        quantity = "0.12345678".toBigDecimal(),
        unitPrice = "0.1".toBigDecimal() + "0.2".toBigDecimal(),
        currency = "USD",
        fees = "0.00000000000100".toBigDecimal(),
        fxRate = "1.345678901234567890".toBigDecimal(),
        source = TransactionSource.IMPORTED,
        status = TransactionStatus.ESTIMATED,
        occurrenceId = "occ-1",
        note = "test",
    )

    @Test
    fun roundTripsDecimalStringsPlansAndOccurrences() {
        val plan = RecurringPlan(
            "plan-1", "BTC-USD", Cadence.Custom(5), LocalDate.parse("2026-01-01"),
            LocalDate.parse("2027-02-01"), ZoneId.of("America/Toronto"), LocalTime.parse("09:30"),
            amountCash = "1E+3".toBigDecimal(), fundingCurrency = "CAD", fractionalScale = 8,
            holidayPolicy = HolidayPolicy.NEXT, paused = true,
        )
        val occurrence = OccurrenceState(
            OccurrenceKey(plan.id, LocalDateTime.parse("2026-02-01T09:30")),
            TransactionStatus.ESTIMATED,
            purchase.id,
        )
        val correction = Transaction("cancel", purchase.symbol, TransactionType.CORRECTION,
            purchase.tradeTime + 1, reversedId = purchase.id)
        val ledger = Ledger(listOf(purchase, correction), listOf(plan, plan.copy(
            id = "plan-2", cadence = Cadence.Weekly, amountCash = null, shares = "0.00000001".toBigDecimal(),
        )), listOf(occurrence))
        val encoded = LedgerCodec.encode(ledger)
        val row = JSONObject(encoded).getJSONArray("transactions").getJSONObject(0)
        assertEquals("0.3", row.get("unitPrice"))
        assertEquals("0.12345678", row.get("quantity"))
        assertEquals(purchase.fees.toString(), row.get("fees"))
        assertEquals(ledger, LedgerCodec.decode(encoded))
    }

    @Test
    fun brokerReferenceIsOptionalAndDecodesOldRows() {
        val json = JSONObject(LedgerCodec.encode(Ledger(listOf(purchase))))
        // An old file has no brokerRef key: it still decodes, with no execution id.
        assertNull(LedgerCodec.decode(json.toString()).transactions.single().brokerRef)
        json.getJSONArray("transactions").getJSONObject(0).put("brokerRef", "EX-42")
        assertEquals("EX-42", LedgerCodec.decode(json.toString()).transactions.single().brokerRef)
    }

    @Test
    fun malformedRowsDoNotDiscardValidTransactions() {
        val second = purchase.copy(id = "buy-2")
        val json = JSONObject(LedgerCodec.encode(Ledger(listOf(purchase, second))))
        val rows = json.getJSONArray("transactions")
        rows.put(JSONObject(rows.getJSONObject(1).toString()).put("quantity", "bad"))
        rows.put(JSONObject(rows.getJSONObject(1).toString()).put("quantity", 0.1))
        rows.put(JSONObject(rows.getJSONObject(1).toString()).apply { remove("id") })
        rows.put(JSONObject(rows.getJSONObject(1).toString()).put("type", "UNRECOGNIZED"))
        rows.put(JSONObject(rows.getJSONObject(1).toString()).apply { remove("unitPrice") })
        rows.put(second.id)
        assertEquals(listOf(purchase, second), LedgerCodec.decode(json.toString()).transactions)
    }
}
