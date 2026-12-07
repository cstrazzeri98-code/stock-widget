package io.github.sebytzr16.stockwidget.core.dividends

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class DripTest {

    private fun dividend(
        id: String = "div-1",
        quantity: String? = "10",
        price: String = "2.00",
    ) = Transaction(
        id = id,
        symbol = "KO",
        type = TransactionType.DIVIDEND,
        tradeTime = 1_700_000_000_000L,
        quantity = quantity?.toBigDecimal(),
        unitPrice = price.toBigDecimal(),
        currency = "USD",
    )

    @Test
    fun cashIsSharesTimesPerShareOrTheTotal() {
        assertEquals(0, Drip.cash(dividend(quantity = "10", price = "2.00")).compareTo(BigDecimal("20.00")))
        // No quantity means unitPrice already holds the total dividend cash.
        assertEquals(0, Drip.cash(dividend(quantity = null, price = "12.50")).compareTo(BigDecimal("12.50")))
    }

    @Test
    fun shareCountDividesCashByPrice() {
        val shares = Drip.shareCount(BigDecimal("20.00"), BigDecimal("40.00"))!!
        assertEquals(0, shares.compareTo(BigDecimal("0.500000")))
    }

    @Test
    fun shareCountRoundsHalfUpToSixPlaces() {
        // 10 / 3 = 3.333333333... rounds to 3.333333
        assertEquals(0, Drip.shareCount(BigDecimal("10"), BigDecimal("3"))!!.compareTo(BigDecimal("3.333333")))
        // 1 / 8 = 0.125 exactly
        assertEquals(0, Drip.shareCount(BigDecimal("1"), BigDecimal("8"))!!.compareTo(BigDecimal("0.125000")))
    }

    @Test
    fun shareCountRejectsUnusableInputs() {
        assertNull(Drip.shareCount(BigDecimal.ZERO, BigDecimal("10")))
        assertNull(Drip.shareCount(BigDecimal("10"), BigDecimal.ZERO))
        assertNull(Drip.shareCount(BigDecimal("10"), BigDecimal("-1")))
        // Cash small enough to round to zero at six places yields nothing.
        assertNull(Drip.shareCount(BigDecimal("0.0001"), BigDecimal("1000")))
    }

    @Test
    fun buyForCreatesALinkedConfirmedBuy() {
        val source = dividend(quantity = "10", price = "2.00")
        val buy = Drip.buyFor(source, BigDecimal("40.00"))!!
        assertEquals(TransactionType.BUY, buy.type)
        assertEquals(TransactionSource.DRIP, buy.source)
        assertEquals("KO", buy.symbol)
        assertEquals("USD", buy.currency)
        assertEquals(source.tradeTime, buy.tradeTime)
        assertEquals(source.id, buy.linkedId)
        assertEquals(0, buy.quantity!!.compareTo(BigDecimal("0.500000")))
        assertEquals(0, buy.unitPrice!!.compareTo(BigDecimal("40.00")))
    }

    @Test
    fun buyForNormalizesMinorAndMajorUnitsBeforeDividing() {
        // A £10 dividend (recorded in GBP) against a 500p close (quote currency GBp) buys 2 shares.
        val source = Transaction(
            id = "d", symbol = "VOD.L", type = TransactionType.DIVIDEND, tradeTime = 1L,
            quantity = null, unitPrice = BigDecimal("10"), currency = "GBP",
        )
        val buy = Drip.buyFor(source, BigDecimal("500"), quoteCurrency = "GBp")!!
        assertEquals(0, buy.quantity!!.compareTo(BigDecimal("2.000000")))
        assertEquals(0, buy.unitPrice!!.compareTo(BigDecimal("5.00")))
        assertEquals("GBP", buy.currency)
    }

    @Test
    fun closeOnRejectsACloseFarFromThePayDate() {
        val day = 86_400_000L
        val points = listOf(PricePoint(1_000_000_000_000L, 42.0))
        assertNull(Drip.closeOn(points, 1_000_000_000_000L + 60 * day))
    }

    @Test
    fun buyForIsNullWhenThePriceIsUnusable() {
        assertNull(Drip.buyFor(dividend(), BigDecimal.ZERO))
        assertNull(Drip.buyFor(dividend(), BigDecimal("-5")))
    }

    @Test
    fun closeOnPicksTheLatestCloseOnOrBeforeThePayDate() {
        val day = 86_400_000L
        val base = 1_700_000_000_000L
        val points = listOf(
            PricePoint(base, 40.0),
            PricePoint(base + day, 41.0),
            PricePoint(base + 2 * day, 42.0),
        )
        // A half-day of slack tames the local-vs-UTC midnight difference.
        val close = Drip.closeOn(points, base + day)!!
        assertEquals(0, close.compareTo(BigDecimal("41.0")))
    }

    @Test
    fun closeOnIsNullWhenNoBarIsEarlyEnough() {
        val points = listOf(PricePoint(2_000_000_000_000L, 42.0))
        assertNull(Drip.closeOn(points, 1_000_000_000_000L))
    }

    @Test
    fun closeOnMatchesThePayDateEvenWhenTheBarIsLaterInTheDay() {
        val day = 86_400_000L
        val payTime = 1_700_000_000_000L
        val midnight = java.time.Instant.ofEpochMilli(payTime)
            .atZone(java.time.ZoneOffset.UTC).toLocalDate()
            .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        // Yahoo stamps the daily bar at the session open, later than the midnight pay timestamp.
        val points = listOf(
            PricePoint(midnight - day, 39.0),
            PricePoint(midnight + 14 * 3_600_000L, 40.0),
        )
        val close = Drip.closeOn(points, midnight)!!
        assertEquals(0, close.compareTo(BigDecimal("40.0")))
    }
}
