package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiversificationTest {

    private fun holding(shares: Double) = Holding(shares = shares, avgCost = 0.0)

    private fun quote(
        symbol: String,
        price: Double,
        currency: String = "USD",
        type: String = "EQUITY",
        exchange: String = "NMS",
    ) = Quote(symbol = symbol, price = price, currency = currency, type = type, exchange = exchange)

    @Test
    fun singleHoldingIsFullyConcentrated() {
        val report = Diversification.analyze(
            holdings = mapOf("A" to holding(10.0)),
            quotes = mapOf("A" to quote("A", 100.0)),
            fx = emptyMap(),
            home = "USD",
        )!!
        assertEquals(1_000.0, report.total, 1e-9)
        assertEquals(1.0, report.top1!!, 1e-9)
        assertEquals(1.0, report.top3!!, 1e-9)
        assertEquals(1.0, report.herfindahl!!, 1e-9)
        assertEquals(1, report.counted)
        assertTrue(report.complete)
        assertNull(report.notes.firstOrNull { it.kind == ConcentrationNoteKind.TOP_THREE }?.currency?.ifEmpty { null })
    }

    @Test
    fun twoEqualHoldingsGiveHerfindahlOfOneHalf() {
        val report = Diversification.analyze(
            holdings = mapOf("A" to holding(10.0), "B" to holding(20.0)),
            quotes = mapOf("A" to quote("A", 100.0), "B" to quote("B", 50.0)),
            fx = emptyMap(),
            home = "USD",
        )!!
        assertEquals(2_000.0, report.total, 1e-9)
        assertEquals(0.5, report.top1!!, 1e-9)
        assertEquals(1.0, report.top3!!, 1e-9)
        assertEquals(0.5, report.herfindahl!!, 1e-9)
        assertEquals(listOf("A", "B"), report.weights.map { it.symbol })
        assertEquals(1.0, report.byCurrency.getValue("USD"), 1e-9)
        assertEquals(1.0, report.byType.getValue("EQUITY"), 1e-9)
        assertEquals(1.0, report.byExchange.getValue("NMS"), 1e-9)
    }

    @Test
    fun topThreeWeightCoversTheThreeLargest() {
        val report = Diversification.analyze(
            holdings = (1..4).associate { "S$it" to holding(10.0) },
            quotes = (1..4).associate { "S$it" to quote("S$it", it * 10.0) },
            fx = emptyMap(),
            home = "USD",
        )!!
        // Values 100, 200, 300, 400 of 1000: the top three are 90%.
        assertEquals(0.9, report.top3!!, 1e-9)
        assertEquals(0.4, report.top1!!, 1e-9)
        assertEquals(0.3, report.herfindahl!!, 1e-9)
    }

    @Test
    fun missingPriceIsListedNotCountedAsZero() {
        val report = Diversification.analyze(
            holdings = mapOf("A" to holding(10.0), "B" to holding(5.0), "C" to holding(2.0)),
            quotes = mapOf("A" to quote("A", 100.0), "B" to quote("B", 0.0), "C" to quote("C", 10.0)),
            fx = emptyMap(),
            home = "USD",
        )!!
        assertEquals(listOf("B"), report.missing)
        assertFalse(report.complete)
        assertEquals(2, report.counted)
        assertEquals(1_020.0, report.total, 1e-9)
    }

    @Test
    fun missingFxRateLeavesTheHoldingOut() {
        val report = Diversification.analyze(
            holdings = mapOf("A" to holding(10.0), "B" to holding(10.0)),
            quotes = mapOf("A" to quote("A", 100.0), "B" to quote("B", 50.0, currency = "EUR")),
            fx = emptyMap(),
            home = "USD",
        )!!
        assertEquals(listOf("B"), report.missing)
        assertEquals(1_000.0, report.total, 1e-9)
    }

    @Test
    fun minorUnitsAndUnknownTypeAreHandled() {
        val report = Diversification.analyze(
            holdings = mapOf("HSBA.L" to holding(100.0)),
            quotes = mapOf("HSBA.L" to quote("HSBA.L", 650.0, currency = "GBp", type = "", exchange = "")),
            fx = emptyMap(),
            home = "GBP",
        )!!
        // 650p = £6.50 a share, 100 shares = £650.
        assertEquals(650.0, report.total, 1e-9)
        assertEquals(1.0, report.byCurrency.getValue("GBP"), 1e-9)
        assertEquals(1.0, report.byType.getValue("—"), 1e-9)
        assertEquals(1.0, report.byExchange.getValue("—"), 1e-9)
    }

    @Test
    fun singleCurrencyNoteAppearsOnlyWhenOneCurrencyDominates() {
        val dominant = Diversification.analyze(
            holdings = mapOf("A" to holding(90.0), "B" to holding(10.0)),
            quotes = mapOf("A" to quote("A", 100.0, currency = "USD"), "B" to quote("B", 100.0, currency = "EUR")),
            fx = mapOf("EURUSD" to 1.0),
            home = "USD",
        )!!
        val note = dominant.notes.first { it.kind == ConcentrationNoteKind.SINGLE_CURRENCY }
        assertEquals("USD", note.currency)
        assertEquals(0.9, note.value, 1e-9)

        val split = Diversification.analyze(
            holdings = mapOf("A" to holding(50.0), "B" to holding(50.0)),
            quotes = mapOf("A" to quote("A", 100.0, currency = "USD"), "B" to quote("B", 100.0, currency = "EUR")),
            fx = mapOf("EURUSD" to 1.0),
            home = "USD",
        )!!
        assertTrue(split.notes.none { it.kind == ConcentrationNoteKind.SINGLE_CURRENCY })
    }

    @Test
    fun emptyOrValuelessPortfolioReturnsNull() {
        assertNull(Diversification.analyze(emptyMap(), emptyMap(), emptyMap(), "USD"))
        assertNull(Diversification.analyze(mapOf("A" to holding(0.0)), mapOf("A" to quote("A", 100.0)), emptyMap(), "USD"))
        assertNull(
            Diversification.analyze(
                mapOf("A" to holding(1.0)),
                mapOf("A" to quote("A", 0.0)),
                emptyMap(),
                "USD",
            ),
        )
    }

    @Test
    fun herfindahlNormalizesRawWeights() {
        assertEquals(0.375, Diversification.herfindahl(listOf(1.0, 1.0, 2.0))!!, 1e-12)
        assertEquals(1.0, Diversification.herfindahl(listOf(7.0))!!, 1e-12)
        assertNull(Diversification.herfindahl(emptyList()))
        assertNull(Diversification.herfindahl(listOf(0.0, -1.0, Double.NaN)))
    }
}
