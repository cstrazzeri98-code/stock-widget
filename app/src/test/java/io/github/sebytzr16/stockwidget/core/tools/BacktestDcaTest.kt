package io.github.sebytzr16.stockwidget.core.tools

import io.github.sebytzr16.stockwidget.core.PricePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

class BacktestDcaTest {

    private fun day(date: String): Long =
        LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun point(date: String, price: Double) = PricePoint(day(date), price)

    // Friday, then the following Monday (weekend skipped), then the next month's Monday.
    private val series = listOf(
        point("2026-01-30", 10.0),
        point("2026-02-02", 20.0),
        point("2026-03-02", 25.0),
    )

    @Test
    fun fillsOnTheNextCloseWhenTheScheduledDayIsNotATradingDay() {
        val result = BacktestDca.run(
            DcaInput(
                amount = BigDecimal("100"),
                cadence = DcaCadence.MONTHLY,
                startDate = LocalDate.of(2026, 1, 31),
                series = series,
            ),
        )
        assertEquals(2, result.purchases.size)
        val first = result.purchases[0]
        assertEquals(LocalDate.of(2026, 1, 31), first.scheduled)
        assertEquals(LocalDate.of(2026, 2, 2), first.traded)
        assertEquals(0, first.price.compareTo(BigDecimal("20.0")))
        assertEquals(0, first.shares.compareTo(BigDecimal("5")))
        // 28 Feb 2026 is a Saturday, so the buy fills on 2 March.
        assertEquals(LocalDate.of(2026, 3, 2), result.purchases[1].traded)
        assertEquals(0, result.invested.compareTo(BigDecimal("200.00")))
        assertEquals(0, result.shares.compareTo(BigDecimal("9")))
        assertEquals(0, result.value!!.compareTo(BigDecimal("225.00")))
        assertEquals(0, result.gain!!.compareTo(BigDecimal("25.00")))
        assertEquals(12.5, result.returnPercent!!, 1e-9)
        assertEquals(LocalDate.of(2026, 3, 2), result.lastDate)
    }

    @Test
    fun weeklyCadenceKeepsBuyingUntilTheSeriesEnds() {
        val result = BacktestDca.run(
            DcaInput(
                amount = BigDecimal("50"),
                cadence = DcaCadence.WEEKLY,
                startDate = LocalDate.of(2026, 1, 26),
                series = series,
            ),
        )
        // 26 Jan and 2 Feb; 9 Feb and later fill at the last close (2 Mar) and are included too.
        assertEquals(6, result.purchases.size)
        assertEquals(0, result.invested.compareTo(BigDecimal("300.00")))
        assertEquals(LocalDate.of(2026, 3, 2), result.purchases.last().traded)
    }

    @Test
    fun pricesAfterTheStartUseTheFirstCloseOnOrAfterTheDate() {
        val result = BacktestDca.run(
            DcaInput(
                amount = BigDecimal("10"),
                cadence = DcaCadence.MONTHLY,
                startDate = LocalDate.of(2026, 1, 30),
                series = series,
            ),
        )
        val first = result.purchases.first()
        assertEquals(LocalDate.of(2026, 1, 30), first.scheduled)
        assertEquals(LocalDate.of(2026, 1, 30), first.traded)
        assertEquals(0, first.price.compareTo(BigDecimal("10.0")))
    }

    @Test
    fun noSeriesMeansNoResultRatherThanZero() {
        val result = BacktestDca.run(
            DcaInput(BigDecimal("100"), DcaCadence.MONTHLY, LocalDate.of(2026, 1, 1), emptyList()),
        )
        assertEquals(0, result.purchases.size)
        assertNull(result.value)
        assertNull(result.gain)
        assertNull(result.returnPercent)
        assertNull(result.lastDate)
    }

    @Test
    fun invalidPricesAreIgnored() {
        val dirty = series + point("2026-02-10", 0.0) + PricePoint(day("2026-02-11"), Double.NaN)
        val result = BacktestDca.run(
            DcaInput(BigDecimal("100"), DcaCadence.MONTHLY, LocalDate.of(2026, 1, 31), dirty),
        )
        assertEquals(2, result.purchases.size)
        assertEquals(0, result.value!!.compareTo(BigDecimal("225.00")))
    }

    @Test
    fun aSeriesThatEndsBeforeTheFirstPurchaseIsEmptyNotZero() {
        val result = BacktestDca.run(
            DcaInput(BigDecimal("100"), DcaCadence.MONTHLY, LocalDate.of(2030, 1, 1), series),
        )
        assertTrue(result.purchases.isEmpty())
        assertTrue(result.empty)
        assertNull(result.value)
        assertNull(result.gain)
        assertNull(result.returnPercent)
    }

    @Test
    fun onlyInstrumentsInTheHomeCurrencyAreComparable() {
        val symbols = listOf("KO", "MC.PA", "HSBA.L", "VOD.L", "0700.HK")
        val currencyOf = mapOf(
            "KO" to "USD",
            "MC.PA" to "EUR",
            "HSBA.L" to "GBp",
            "VOD.L" to "GBP",
            "0700.HK" to "HKD",
        )
        assertEquals(listOf("KO"), BacktestDca.sameCurrencySymbols(symbols, currencyOf, "USD"))
        // Pence ("GBp") is not pounds, so it stays out of a pound backtest.
        assertEquals(listOf("VOD.L"), BacktestDca.sameCurrencySymbols(symbols, currencyOf, "GBP"))
        assertTrue(BacktestDca.sameCurrencySymbols(symbols, currencyOf, "JPY").isEmpty())
    }

    @Test
    fun scheduleClampsMonthlyDatesToShorterMonths() {
        assertEquals(LocalDate.of(2026, 2, 28), BacktestDca.scheduleAt(LocalDate.of(2026, 1, 31), DcaCadence.MONTHLY, 1))
        assertEquals(LocalDate.of(2026, 2, 7), BacktestDca.scheduleAt(LocalDate.of(2026, 1, 31), DcaCadence.WEEKLY, 1))
    }
}
