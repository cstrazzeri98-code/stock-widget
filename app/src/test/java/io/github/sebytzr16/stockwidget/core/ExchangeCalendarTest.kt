package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month

class ExchangeCalendarTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun date(year: Int, month: Month, day: Int) = LocalDate.of(year, month, day)

    private val nyse = ExchangeCalendars.us
    private val london = ExchangeCalendars.london

    @Test
    fun nyseHolidays2026() {
        assertEquals(
            setOf(
                date(2026, Month.JANUARY, 1),
                date(2026, Month.JANUARY, 19),
                date(2026, Month.FEBRUARY, 16),
                date(2026, Month.APRIL, 3),
                date(2026, Month.MAY, 25),
                date(2026, Month.JUNE, 19),
                date(2026, Month.JULY, 3),
                date(2026, Month.SEPTEMBER, 7),
                date(2026, Month.NOVEMBER, 26),
                date(2026, Month.DECEMBER, 25),
            ),
            nyse.holidays(2026),
        )
    }

    @Test
    fun newYearOnASaturdayIsNotObservedOnFriday() {
        // Jan 1 2022 was a Saturday: NYSE traded on Friday Dec 31 2021.
        assertTrue(nyse.isTradingDay(date(2021, Month.DECEMBER, 31)))
        // Jan 1 2023 was a Sunday: Monday Jan 2 was the holiday.
        assertTrue(nyse.holidays(2023).contains(date(2023, Month.JANUARY, 2)))
        assertFalse(nyse.isTradingDay(date(2023, Month.JANUARY, 2)))
    }

    @Test
    fun nyseEarlyCloses2026() {
        assertEquals(LocalTime.of(13, 0), nyse.earlyClose(date(2026, Month.NOVEMBER, 27)))
        assertEquals(LocalTime.of(13, 0), nyse.earlyClose(date(2026, Month.DECEMBER, 24)))
        assertNull(nyse.earlyClose(date(2026, Month.JULY, 2)))
        assertNull(nyse.earlyClose(date(2026, Month.NOVEMBER, 25)))
        assertTrue(nyse.earlyClosesCovered)
        // Early closes shorten the regular session and the after-hours one.
        assertEquals(ms("2026-11-27T18:00:00Z"), nyse.regularSession(date(2026, Month.NOVEMBER, 27))!!.end)
        assertEquals(ms("2026-11-27T22:00:00Z"), nyse.postSession(date(2026, Month.NOVEMBER, 27))!!.end)
        assertEquals(ms("2026-11-27T14:30:00Z"), nyse.regularSession(date(2026, Month.NOVEMBER, 27))!!.start)
    }

    @Test
    fun easterAndGoodFriday() {
        assertEquals(date(2026, Month.APRIL, 3), nyse.holidays(2026).first { it.month == Month.APRIL })
        assertEquals(date(2027, Month.MARCH, 26), london.holidays(2027).first { it.month == Month.MARCH })
    }

    @Test
    fun nyseRegularOpenFollowsDst() {
        assertEquals(ms("2026-03-06T14:30:00Z"), nyse.regularSession(date(2026, Month.MARCH, 6))!!.start)
        assertEquals(ms("2026-03-09T13:30:00Z"), nyse.regularSession(date(2026, Month.MARCH, 9))!!.start)
        assertEquals(ms("2026-03-06T21:00:00Z"), nyse.regularSession(date(2026, Month.MARCH, 6))!!.end)
        assertEquals(ms("2026-03-09T20:00:00Z"), nyse.regularSession(date(2026, Month.MARCH, 9))!!.end)
    }

    @Test
    fun londonHolidays2026AndDst() {
        assertEquals(
            setOf(
                date(2026, Month.JANUARY, 1),
                date(2026, Month.APRIL, 3),
                date(2026, Month.APRIL, 6),
                date(2026, Month.MAY, 4),
                date(2026, Month.MAY, 25),
                date(2026, Month.AUGUST, 31),
                date(2026, Month.DECEMBER, 25),
                date(2026, Month.DECEMBER, 28),
            ),
            london.holidays(2026),
        )
        assertEquals(ms("2026-03-27T08:00:00Z"), london.regularSession(date(2026, Month.MARCH, 27))!!.start)
        assertEquals(ms("2026-03-30T07:00:00Z"), london.regularSession(date(2026, Month.MARCH, 30))!!.start)
    }

    @Test
    fun londonEarlyCloses() {
        assertTrue(london.earlyClosesCovered)
        assertEquals(LocalTime.of(12, 30), london.earlyClose(date(2026, Month.DECEMBER, 24)))
        assertEquals(LocalTime.of(12, 30), london.earlyClose(date(2026, Month.DECEMBER, 31)))
        assertNull(london.earlyClose(date(2026, Month.JUNE, 1)))
    }

    @Test
    fun torontoMovesWeekendHolidaysToTheNextWeekday() {
        // Dec 26 2026 is a Saturday, so the Boxing Day closure is Monday Dec 28.
        assertEquals(
            setOf(
                date(2026, Month.JANUARY, 1),
                date(2026, Month.FEBRUARY, 16),
                date(2026, Month.APRIL, 3),
                date(2026, Month.MAY, 18),
                date(2026, Month.JULY, 1),
                date(2026, Month.AUGUST, 3),
                date(2026, Month.SEPTEMBER, 7),
                date(2026, Month.OCTOBER, 12),
                date(2026, Month.DECEMBER, 25),
                date(2026, Month.DECEMBER, 28),
            ),
            ExchangeCalendars.toronto.holidays(2026),
        )
        assertTrue(ExchangeCalendars.toronto.earlyClosesCovered)
    }

    @Test
    fun xetraHasFixedClosuresAndNoEarlyCloses() {
        val xetra = ExchangeCalendars.xetra
        assertEquals(
            setOf(
                date(2026, Month.JANUARY, 1),
                date(2026, Month.APRIL, 3),
                date(2026, Month.APRIL, 6),
                date(2026, Month.MAY, 1),
                date(2026, Month.DECEMBER, 24),
                date(2026, Month.DECEMBER, 25),
                date(2026, Month.DECEMBER, 26),
                date(2026, Month.DECEMBER, 31),
            ),
            xetra.holidays(2026),
        )
        assertTrue(xetra.earlyClosesCovered)
        assertNull(xetra.earlyClose(date(2026, Month.DECEMBER, 24)))
        assertNull(xetra.regularSession(date(2026, Month.DECEMBER, 24)))
    }

    @Test
    fun euronextEarlyClosesAreLocalTimes() {
        val paris = ExchangeCalendars.paris
        val lisbon = ExchangeCalendars.lisbon
        assertEquals(
            setOf(
                date(2026, Month.JANUARY, 1),
                date(2026, Month.APRIL, 3),
                date(2026, Month.APRIL, 6),
                date(2026, Month.MAY, 1),
                date(2026, Month.DECEMBER, 25),
                date(2026, Month.DECEMBER, 26),
            ),
            paris.holidays(2026),
        )
        assertEquals(LocalTime.of(14, 5), paris.earlyClose(date(2026, Month.DECEMBER, 24)))
        assertEquals(LocalTime.of(13, 5), lisbon.earlyClose(date(2026, Month.DECEMBER, 24)))
        // Dec 24 2022 was a Saturday.
        assertNull(paris.earlyClose(date(2022, Month.DECEMBER, 24)))
        assertEquals(ms("2026-12-24T13:05:00Z"), paris.regularSession(date(2026, Month.DECEMBER, 24))!!.end)
        assertEquals(ms("2026-12-24T13:05:00Z"), lisbon.regularSession(date(2026, Month.DECEMBER, 24))!!.end)
    }

    @Test
    fun asxHolidaysAndEarlyCloses() {
        val asx = ExchangeCalendars.asx
        assertEquals(
            setOf(
                date(2026, Month.JANUARY, 1),
                date(2026, Month.JANUARY, 26),
                date(2026, Month.APRIL, 3),
                date(2026, Month.APRIL, 6),
                date(2026, Month.APRIL, 25),
                date(2026, Month.JUNE, 8),
                date(2026, Month.DECEMBER, 25),
                date(2026, Month.DECEMBER, 28),
            ),
            asx.holidays(2026),
        )
        assertEquals(LocalTime.of(14, 10), asx.earlyClose(date(2026, Month.DECEMBER, 24)))
        assertEquals(ms("2026-12-24T03:10:00Z"), asx.regularSession(date(2026, Month.DECEMBER, 24))!!.end)
        // Australia Day 2025 fell on a Sunday and was observed on Monday the 27th.
        assertTrue(asx.holidays(2025).contains(date(2025, Month.JANUARY, 27)))
    }

    @Test
    fun asiaCalendarsKnowWeekendsAndHoursOnly() {
        val tokyo = ExchangeCalendars.tokyo
        assertFalse(tokyo.holidaysCovered)
        assertFalse(tokyo.earlyClosesCovered)
        assertTrue(tokyo.holidays(2026).isEmpty())
        assertFalse(tokyo.isTradingDay(date(2026, Month.JANUARY, 3)))
        assertTrue(tokyo.isTradingDay(date(2026, Month.JANUARY, 5)))
        assertEquals(ms("2026-01-05T00:00:00Z"), tokyo.regularSession(date(2026, Month.JANUARY, 5))!!.start)
        assertEquals(ms("2026-01-05T06:30:00Z"), tokyo.regularSession(date(2026, Month.JANUARY, 5))!!.end)
        assertNull(tokyo.preSession(date(2026, Month.JANUARY, 5)))
        assertNull(tokyo.postSession(date(2026, Month.JANUARY, 5)))
    }

    @Test
    fun nextRegularOpenSkipsHolidaysAndWeekends() {
        // Thursday Apr 2 2026 after the close; Good Friday and the weekend follow.
        assertEquals(ms("2026-04-06T13:30:00Z"), nyse.nextRegularOpen(ms("2026-04-02T21:00:00Z")))
        // Before the Bell on a normal Monday.
        assertEquals(ms("2026-04-06T13:30:00Z"), nyse.nextRegularOpen(ms("2026-04-06T12:00:00Z")))
        // London: Christmas Day, the Boxing Day substitute and New Year's Day 2027 are all closed.
        assertEquals(ms("2027-01-04T08:00:00Z"), london.nextRegularOpen(ms("2026-12-31T13:00:00Z")))
    }

    @Test
    fun weekendChristmasAndBoxingDayBothMoveForward() {
        // 2022: Christmas Day was a Sunday and Boxing Day the Monday, so both the 26th and 27th closed.
        for (calendar in listOf(london, ExchangeCalendars.toronto, ExchangeCalendars.asx)) {
            assertTrue(calendar.id, calendar.holidays(2022).contains(date(2022, Month.DECEMBER, 26)))
            assertTrue(calendar.id, calendar.holidays(2022).contains(date(2022, Month.DECEMBER, 27)))
            assertFalse(calendar.id, calendar.isTradingDay(date(2022, Month.DECEMBER, 27)))
        }
    }

    @Test
    fun asxObservesWeekendNewYearsDay() {
        val asx = ExchangeCalendars.asx
        // Jan 1 2022 was a Saturday: the exchange was closed on the Monday substitute, Jan 3.
        assertTrue(asx.holidays(2022).contains(date(2022, Month.JANUARY, 3)))
        assertFalse(asx.isTradingDay(date(2022, Month.JANUARY, 3)))
    }

    @Test
    fun torontoEarlyCloseOnChristmasEve() {
        val toronto = ExchangeCalendars.toronto
        assertTrue(toronto.earlyClosesCovered)
        assertEquals(LocalTime.of(13, 0), toronto.earlyClose(date(2026, Month.DECEMBER, 24)))
        assertEquals(ms("2026-12-24T18:00:00Z"), toronto.regularSession(date(2026, Month.DECEMBER, 24))!!.end)
        // Dec 24 2022 was a Saturday, so there was no session to shorten.
        assertNull(toronto.earlyClose(date(2022, Month.DECEMBER, 24)))
    }

    @Test
    fun londonPublished2028EarlyCloses() {
        assertEquals(LocalTime.of(12, 30), london.earlyClose(date(2028, Month.DECEMBER, 22)))
        assertEquals(LocalTime.of(12, 30), london.earlyClose(date(2028, Month.DECEMBER, 29)))
        assertEquals(ms("2028-12-22T12:30:00Z"), london.regularSession(date(2028, Month.DECEMBER, 22))!!.end)
    }

    @Test
    fun xetraEarlyCloseOnDecember30_2026() {
        val xetra = ExchangeCalendars.xetra
        assertEquals(LocalTime.of(14, 0), xetra.earlyClose(date(2026, Month.DECEMBER, 30)))
        assertEquals(ms("2026-12-30T13:00:00Z"), xetra.regularSession(date(2026, Month.DECEMBER, 30))!!.end)
    }

    @Test
    fun mapsVentureFrankfurtMilanAndOslo() {
        assertSame(ExchangeCalendars.toronto, ExchangeCalendars.forQuote(Quote("ABC.V", exchange = "TSX Venture")))
        assertSame(ExchangeCalendars.toronto, ExchangeCalendars.forQuote(Quote("ABC.V", exchange = "VAN")))
        assertSame(ExchangeCalendars.frankfurt, ExchangeCalendars.forQuote(Quote("SAP", exchange = "Frankfurt")))
        assertSame(ExchangeCalendars.frankfurt, ExchangeCalendars.forQuote(Quote("SAP", exchange = "FRA")))
        assertSame(ExchangeCalendars.milan, ExchangeCalendars.forQuote(Quote("ENI.MI", exchange = "Milan")))
        assertSame(ExchangeCalendars.milan, ExchangeCalendars.forQuote(Quote("ENI.MI", exchange = "MIL")))
        assertSame(ExchangeCalendars.oslo, ExchangeCalendars.forQuote(Quote("EQNR.OL", exchange = "Oslo")))
        assertSame(ExchangeCalendars.oslo, ExchangeCalendars.forQuote(Quote("EQNR.OL", exchange = "OSL")))
    }

    @Test
    fun frankfurtTradesLateAndSharesXetraHolidays() {
        val frankfurt = ExchangeCalendars.frankfurt
        assertEquals(ExchangeCalendars.xetra.holidays(2026), frankfurt.holidays(2026))
        assertEquals(ms("2026-06-15T06:00:00Z"), frankfurt.regularSession(date(2026, Month.JUNE, 15))!!.start)
        assertEquals(ms("2026-06-15T20:00:00Z"), frankfurt.regularSession(date(2026, Month.JUNE, 15))!!.end)
        assertNull(frankfurt.regularSession(date(2026, Month.DECEMBER, 24)))
    }

    @Test
    fun milanAndOsloCloseOnChristmasEveAndNewYearsEve() {
        val milan = ExchangeCalendars.milan
        val oslo = ExchangeCalendars.oslo
        assertTrue(milan.holidays(2026).contains(date(2026, Month.DECEMBER, 24)))
        assertTrue(milan.holidays(2026).contains(date(2026, Month.DECEMBER, 31)))
        assertNull(milan.regularSession(date(2026, Month.DECEMBER, 24)))
        assertNull(milan.regularSession(date(2026, Month.DECEMBER, 31)))
        assertNull(oslo.regularSession(date(2026, Month.DECEMBER, 24)))
        assertNull(oslo.regularSession(date(2026, Month.DECEMBER, 31)))
        assertFalse(milan.earlyClosesCovered)
        assertFalse(oslo.earlyClosesCovered)
        assertEquals(ms("2026-06-15T14:20:00Z"), oslo.regularSession(date(2026, Month.JUNE, 15))!!.end)
    }

    @Test
    fun mapsQuotesToCalendars() {
        assertSame(ExchangeCalendars.us, ExchangeCalendars.forQuote(Quote("AAPL", exchange = "NASDAQ")))
        assertSame(ExchangeCalendars.us, ExchangeCalendars.forQuote(Quote("AAPL", exchange = "NMS")))
        assertSame(ExchangeCalendars.us, ExchangeCalendars.forQuote(Quote("IBM", exchange = "NYSE")))
        assertSame(ExchangeCalendars.us, ExchangeCalendars.forQuote(Quote("^GSPC", exchange = "S&P")))
        assertSame(ExchangeCalendars.toronto, ExchangeCalendars.forQuote(Quote("SHOP.TO", exchange = "Toronto (TSX)")))
        assertSame(ExchangeCalendars.london, ExchangeCalendars.forQuote(Quote("HSBA.L", exchange = "London")))
        assertSame(ExchangeCalendars.xetra, ExchangeCalendars.forQuote(Quote("SAP.DE", exchange = "XETRA")))
        assertSame(ExchangeCalendars.paris, ExchangeCalendars.forQuote(Quote("AI.PA", exchange = "Paris")))
        assertSame(ExchangeCalendars.asx, ExchangeCalendars.forQuote(Quote("BHP.AX", exchange = "ASX")))
        assertSame(ExchangeCalendars.tokyo, ExchangeCalendars.forQuote(Quote("7203.T", exchange = "Tokyo")))
        assertFalse(ExchangeCalendars.forQuote(Quote("7203.T", exchange = "Tokyo"))!!.holidaysCovered)
    }

    @Test
    fun unknownExchangesAndNonEquitiesHaveNoCalendar() {
        assertNull(ExchangeCalendars.forQuote(Quote("XYZ", exchange = "Nowhere")))
        assertNull(ExchangeCalendars.forQuote(Quote("XYZ")))
        assertNull(ExchangeCalendars.forQuote(Quote("BTC-USD", type = "CRYPTOCURRENCY", exchange = "Crypto")))
        assertNull(ExchangeCalendars.forQuote(Quote("EURUSD=X", type = "CURRENCY", exchange = "FX")))
    }
}
