package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MarketHoursTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    // Sessions cached on Friday 2026-10-23 for a New York listing (UTC-4).
    private val us = Quote(
        symbol = "AAPL",
        price = 1.0,
        type = "EQUITY",
        gmtOffsetSec = -14400,
        pre = Session(ms("2026-10-23T08:00:00Z"), ms("2026-10-23T13:30:00Z")),
        regular = Session(ms("2026-10-23T13:30:00Z"), ms("2026-10-23T20:00:00Z")),
        post = Session(ms("2026-10-23T20:00:00Z"), ms("2026-10-24T00:00:00Z")),
    )

    @Test
    fun projectsCachedSessionsOntoToday() {
        val s = MarketHours.status(us, ms("2026-10-26T15:00:00Z")) // Monday 11:00 New York
        assertEquals(MarketPhase.OPEN, s.phase)
        assertEquals(ms("2026-10-26T20:00:00Z"), s.until)
    }

    @Test
    fun preAndAfterHours() {
        assertEquals(MarketPhase.PRE, MarketHours.status(us, ms("2026-10-26T12:00:00Z")).phase)
        assertEquals(MarketPhase.POST, MarketHours.status(us, ms("2026-10-26T21:00:00Z")).phase)
    }

    @Test
    fun weekendIsClosedUntilMonday() {
        val s = MarketHours.status(us, ms("2026-10-24T16:00:00Z")) // Saturday
        assertEquals(MarketPhase.CLOSED, s.phase)
        assertEquals(ms("2026-10-26T13:30:00Z"), s.until)
    }

    @Test
    fun smartRefreshHasGraceAroundTheSession() {
        assertTrue(MarketHours.isActive(us, ms("2026-10-26T07:50:00Z")))  // 10 min before pre-market
        assertTrue(MarketHours.isActive(us, ms("2026-10-27T00:20:00Z")))  // 20 min after post ends
        assertFalse(MarketHours.isActive(us, ms("2026-10-27T03:00:00Z"))) // 23:00 New York
        assertFalse(MarketHours.isActive(us, ms("2026-10-25T15:00:00Z"))) // Sunday
    }

    @Test
    fun cryptoAndCurrencies() {
        val btc = Quote("BTC-USD", type = "CRYPTOCURRENCY")
        assertEquals(MarketPhase.ALWAYS, MarketHours.status(btc, ms("2026-10-25T03:00:00Z")).phase)
        assertTrue(MarketHours.isActive(btc, ms("2026-10-25T03:00:00Z")))
        val fx = Quote("EURUSD=X", type = "CURRENCY")
        assertTrue(MarketHours.isActive(fx, ms("2026-10-26T03:00:00Z")))
        assertFalse(MarketHours.isActive(fx, ms("2026-10-25T12:00:00Z")))
    }

    @Test
    fun anyActiveWhenNothingIsKnown() {
        assertTrue(MarketHours.anyActive(emptyList(), 0L))
        assertFalse(MarketHours.anyActive(listOf(us), ms("2026-10-25T15:00:00Z")))
    }

    // A US quote that knows its exchange, so MarketHours uses the exchange calendar.
    private val nasdaq = us.copy(exchange = "NASDAQ")

    @Test
    fun calendarSkipsGoodFriday() {
        val s = MarketHours.status(nasdaq, ms("2026-04-03T15:00:00Z")) // Friday holiday, 11:00 New York
        assertEquals(MarketPhase.CLOSED, s.phase)
        assertEquals(ms("2026-04-06T13:30:00Z"), s.until) // Monday, 09:30 New York
    }

    @Test
    fun calendarFindsTheNextOpenOnASaturday() {
        val s = MarketHours.status(nasdaq, ms("2026-04-04T16:00:00Z")) // Saturday noon New York
        assertEquals(MarketPhase.CLOSED, s.phase)
        assertEquals(ms("2026-04-06T13:30:00Z"), s.until)
    }

    @Test
    fun calendarIsDstCorrect() {
        val winter = MarketHours.status(nasdaq, ms("2026-03-06T14:35:00Z")) // Friday 09:35 EST
        assertEquals(MarketPhase.OPEN, winter.phase)
        assertEquals(ms("2026-03-06T21:00:00Z"), winter.until)             // 16:00 EST
        val summer = MarketHours.status(nasdaq, ms("2026-03-09T13:35:00Z")) // Monday 09:35 EDT
        assertEquals(MarketPhase.OPEN, summer.phase)
        assertEquals(ms("2026-03-09T20:00:00Z"), summer.until)             // 16:00 EDT
    }

    @Test
    fun calendarHonoursEarlyCloses() {
        val open = MarketHours.status(nasdaq, ms("2026-11-27T17:00:00Z"))  // 12:00 EST, day after Thanksgiving
        assertEquals(MarketPhase.OPEN, open.phase)
        assertEquals(ms("2026-11-27T18:00:00Z"), open.until)              // 13:00 EST close
        val post = MarketHours.status(nasdaq, ms("2026-11-27T21:00:00Z")) // 16:00 EST
        assertEquals(MarketPhase.POST, post.phase)
        assertEquals(ms("2026-11-27T22:00:00Z"), post.until)              // after-hours end at 17:00
    }

    @Test
    fun calendarSkipsRefreshOnHolidays() {
        assertFalse(MarketHours.isActive(nasdaq, ms("2026-04-03T15:00:00Z"))) // Good Friday
        assertTrue(MarketHours.isActive(nasdaq, ms("2026-04-06T13:00:00Z")))  // Monday 09:00 EDT, pre-market
    }

    @Test
    fun quotesOwnSessionsWinWhileTheyAreForToday() {
        // A one-off session Yahoo reports for today: pre 09:00-10:00, regular 10:00-16:30 New York.
        val oneOff = nasdaq.copy(
            pre = Session(ms("2026-10-26T13:00:00Z"), ms("2026-10-26T14:00:00Z")),
            regular = Session(ms("2026-10-26T14:00:00Z"), ms("2026-10-26T20:30:00Z")),
            post = null,
        )
        val s = MarketHours.status(oneOff, ms("2026-10-26T13:30:00Z"))
        assertEquals(MarketPhase.PRE, s.phase)
        assertEquals(ms("2026-10-26T14:00:00Z"), s.until)
    }

    @Test
    fun unknownExchangeFallsBackToCachedSessions() {
        val odd = us.copy(exchange = "Somewhere")
        val s = MarketHours.status(odd, ms("2026-04-03T15:00:00Z")) // projected Friday session, 11:00 New York
        assertEquals(MarketPhase.OPEN, s.phase)
        assertEquals(ms("2026-04-03T20:00:00Z"), s.until)
    }

    @Test
    fun calendarSameDaySessionUsesExchangeLocalDateNotReportedOffset() {
        // ASX Tuesday 2026-03-03 10:00 AEDT is 2026-03-02T23:00Z (previous UTC date); Yahoo left the offset at 0.
        val bhp = Quote(
            symbol = "BHP.AX",
            exchange = "ASX",
            gmtOffsetSec = 0,
            regular = Session(ms("2026-03-02T23:00:00Z"), ms("2026-03-03T05:00:00Z")),
        )
        val now = ms("2026-03-03T02:00:00Z") // 13:00 Sydney
        val s = MarketHours.status(bhp, now)
        assertEquals(MarketPhase.OPEN, s.phase)
        assertEquals(ms("2026-03-03T05:00:00Z"), s.until)
        assertTrue(MarketHours.isActive(bhp, now))
    }

    @Test
    fun closedUntilUsesTodaysYahooStartBeforeItOpens() {
        // Yahoo reports a 10:00 New York open, 30 minutes later than the calendar's 09:30 default.
        val lateOpen = Quote(
            symbol = "AAPL",
            exchange = "NASDAQ",
            gmtOffsetSec = -14400,
            regular = Session(ms("2026-10-26T14:00:00Z"), ms("2026-10-26T20:00:00Z")),
        )
        val s = MarketHours.status(lateOpen, ms("2026-10-26T13:45:00Z")) // 09:45 New York
        assertEquals(MarketPhase.CLOSED, s.phase)
        assertEquals(ms("2026-10-26T14:00:00Z"), s.until)
    }

    @Test
    fun holidaysCoveredFollowsTheExchange() {
        assertTrue(MarketHours.holidaysCovered(nasdaq))
        assertFalse(MarketHours.holidaysCovered(Quote("7203.T", exchange = "Tokyo")))
        assertFalse(MarketHours.holidaysCovered(Quote("BTC-USD", type = "CRYPTOCURRENCY", exchange = "Crypto")))
        assertFalse(MarketHours.holidaysCovered(us))
    }
}
