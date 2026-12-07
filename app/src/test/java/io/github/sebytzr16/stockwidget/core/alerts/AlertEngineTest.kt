package io.github.sebytzr16.stockwidget.core.alerts

import io.github.sebytzr16.stockwidget.core.AlertKind
import io.github.sebytzr16.stockwidget.core.PORTFOLIO_SYMBOL
import io.github.sebytzr16.stockwidget.core.PriceAlert
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

class AlertEngineTest {

    private val now = 1_798_000_000_000L
    private val day = 86_400_000L

    private fun quote(
        price: Double = 100.0,
        previousClose: Double? = null,
        marketTime: Long = now,
        fetchedAt: Long = now,
        yearHigh: Double? = null,
        yearLow: Double? = null,
        yearHighPrior: Double? = null,
        yearLowPrior: Double? = null,
        earnings: Long? = null,
        dividend: Long? = null,
        volume: Long? = null,
        averageVolume: Long? = null,
    ) = Quote(
        symbol = "AAPL",
        price = price,
        previousClose = previousClose,
        fetchedAt = fetchedAt,
        marketTime = marketTime,
        yearHigh = yearHigh,
        yearLow = yearLow,
        yearHighPrior = yearHighPrior,
        yearLowPrior = yearLowPrior,
        earningsDate = earnings,
        dividendDate = dividend,
        volume = volume,
        averageVolume = averageVolume,
    )

    private fun run(
        alert: PriceAlert,
        q: Quote,
        closes: List<PricePoint> = emptyList(),
        at: Long = now,
    ) = AlertEngine.evaluate(listOf(alert), mapOf("AAPL" to q), mapOf("AAPL" to closes), at, 30)

    @Test
    fun priceAboveFiresOnceAndRearmsAfterMargin() {
        val alert = PriceAlert(1, "AAPL", AlertKind.ABOVE, 100.0)
        val first = run(alert, quote(price = 101.0))
        assertEquals(listOf(1L), first.hits.map { it.alert.id })
        assertFalse(first.updated[0].armed)

        // Still above the threshold: no repeat and no re-arm.
        val still = run(first.updated[0], quote(price = 100.4))
        assertTrue(still.hits.isEmpty())
        assertFalse(still.updated[0].armed)

        // Back below threshold less the 0.5% margin: re-armed, but nothing fires.
        val rearmed = run(still.updated[0], quote(price = 99.4))
        assertTrue(rearmed.hits.isEmpty())
        assertTrue(rearmed.updated[0].armed)

        val again = run(rearmed.updated[0], quote(price = 101.0))
        assertEquals(1, again.hits.size)
    }

    @Test
    fun priceBelowFiresOnceAndRearmsAfterMargin() {
        val alert = PriceAlert(2, "AAPL", AlertKind.BELOW, 100.0)
        val first = run(alert, quote(price = 99.0))
        assertEquals(1, first.hits.size)
        assertFalse(first.updated[0].armed)

        val still = run(first.updated[0], quote(price = 99.8))
        assertTrue(still.hits.isEmpty())
        assertFalse(still.updated[0].armed)

        val rearmed = run(still.updated[0], quote(price = 100.6))
        assertTrue(rearmed.hits.isEmpty())
        assertTrue(rearmed.updated[0].armed)
    }

    @Test
    fun staleQuoteNeverFiresAndIsReportedWaiting() {
        val alert = PriceAlert(3, "AAPL", AlertKind.ABOVE, 100.0)
        // Ten days old with no live session: far past the four-day closed-market window.
        val result = run(alert, quote(price = 101.0, fetchedAt = now - 10 * day, marketTime = now - 10 * day))
        assertTrue(result.hits.isEmpty())
        assertEquals(setOf(3L), result.waiting)
        assertTrue(result.updated[0].armed)
    }

    @Test
    fun missingQuoteIsWaiting() {
        val alert = PriceAlert(4, "AAPL", AlertKind.ABOVE, 100.0)
        val result = AlertEngine.evaluate(listOf(alert), emptyMap(), emptyMap(), now, 30)
        assertTrue(result.hits.isEmpty())
        assertEquals(setOf(4L), result.waiting)
    }

    @Test
    fun dailyMoveFiresAtMostOncePerDay() {
        val alert = PriceAlert(5, "AAPL", AlertKind.MOVE, 2.0)
        val first = run(alert, quote(price = 103.0, previousClose = 100.0))
        assertEquals(1, first.hits.size)
        assertEquals(3.0, first.hits[0].percent!!, 1e-9)
        assertEquals(AlertEngine.localDay(quote()), first.updated[0].lastFiredDay)

        val same = run(first.updated[0], quote(price = 103.0, previousClose = 100.0))
        assertTrue(same.hits.isEmpty())

        val tomorrow = quote(price = 103.0, previousClose = 100.0, marketTime = now + day, fetchedAt = now + day)
        val next = run(first.updated[0], tomorrow, at = now + day)
        assertEquals(1, next.hits.size)
    }

    @Test
    fun periodMoveUsesClosestEarlierCloseAcrossGaps() {
        val closes = listOf(
            PricePoint(now - 11 * day, 100.0),
            PricePoint(now - 8 * day, 105.0), // a three-day weekend gap
            PricePoint(now - 1 * day, 110.0),
        )
        val q = quote(price = 115.0)
        // Seven days back from the latest point is day -8, the closest earlier close.
        val percent = AlertEngine.periodPercent(closes, q, 7)!!
        assertEquals((115.0 - 105.0) / 105.0 * 100.0, percent, 1e-9)

        val alert = PriceAlert(6, "AAPL", AlertKind.PCT_PERIOD, 8.0, periodDays = 7)
        val result = run(alert, q, closes)
        assertEquals(1, result.hits.size)
        assertTrue(abs(result.hits[0].percent!! - percent) < 1e-9)
    }

    @Test
    fun periodMoveWithoutEnoughHistoryDoesNothing() {
        val alert = PriceAlert(7, "AAPL", AlertKind.PCT_PERIOD, 1.0, periodDays = 30)
        val result = run(alert, quote(price = 120.0), listOf(PricePoint(now - 2 * day, 100.0)))
        assertTrue(result.hits.isEmpty())
        assertNull(AlertEngine.periodPercent(listOf(PricePoint(now - 2 * day, 100.0)), quote(price = 120.0), 30))
    }

    @Test
    fun new52WeekHighNeedsToBeatTheStoredBaseline() {
        val alert = PriceAlert(8, "AAPL", AlertKind.HIGH_52W, 0.0, baseline = 100.0)
        // A real break: the price is above the pre-refresh high even though the rolling high
        // in the same response is equal to the price.
        val broken = run(alert, quote(price = 101.0, yearHigh = 101.0))
        assertEquals(1, broken.hits.size)
        assertEquals(101.0, broken.updated[0].baseline!!, 1e-9)

        // A mere touch of the old high is not a new high.
        assertTrue(run(alert, quote(price = 100.0, yearHigh = 100.0)).hits.isEmpty())
        // A quote that only knows the rolling high cannot be compared with itself.
        assertTrue(run(alert.copy(baseline = null), quote(price = 101.0, yearHigh = 101.0)).hits.isEmpty())
    }

    @Test
    fun new52WeekHighFallsBackToThePriorRefreshExtreme() {
        val alert = PriceAlert(14, "AAPL", AlertKind.HIGH_52W, 0.0)
        val result = run(alert, quote(price = 101.0, yearHigh = 101.0, yearHighPrior = 100.0))
        assertEquals(1, result.hits.size)
        assertEquals(101.0, result.updated[0].baseline!!, 1e-9)
        // Next day at the same level: it already fired at 101, so no repeat without a higher high.
        val tomorrow = quote(
            price = 101.0, yearHigh = 101.0, yearHighPrior = 101.0,
            marketTime = now + day, fetchedAt = now + day,
        )
        assertTrue(run(result.updated[0], tomorrow, at = now + day).hits.isEmpty())
    }

    @Test
    fun new52WeekLowNeedsToBeatTheStoredBaseline() {
        val alert = PriceAlert(9, "AAPL", AlertKind.LOW_52W, 0.0, baseline = 60.0)
        val broken = run(alert, quote(price = 59.0, yearLow = 59.0))
        assertEquals(1, broken.hits.size)
        assertEquals(59.0, broken.updated[0].baseline!!, 1e-9)
        // Touching the old low is not a new low.
        assertTrue(run(alert, quote(price = 60.0, yearLow = 60.0)).hits.isEmpty())
        assertTrue(run(alert.copy(baseline = null), quote(price = 59.0, yearLow = 59.0)).hits.isEmpty())
    }

    @Test
    fun earningsReminderFiresOnceInsideItsWindow() {
        val date = now + 2 * day
        val alert = PriceAlert(10, "AAPL", AlertKind.EARNINGS, 0.0, periodDays = 3)
        val first = run(alert, quote(earnings = date))
        assertEquals(1, first.hits.size)
        val again = run(first.updated[0], quote(earnings = date))
        assertTrue(again.hits.isEmpty())
        // Outside the window: too early.
        val early = run(alert, quote(earnings = now + 10 * day))
        assertTrue(early.hits.isEmpty())
    }

    @Test
    fun dividendReminderNeedsADateAndDays() {
        val alert = PriceAlert(11, "AAPL", AlertKind.DIVIDEND, 0.0, periodDays = 1)
        assertTrue(run(alert, quote(dividend = null)).hits.isEmpty())
        assertEquals(1, run(alert, quote(dividend = now + day)).hits.size)
        assertTrue(run(alert.copy(periodDays = 0), quote(dividend = now + day)).hits.isEmpty())
    }

    @Test
    fun disabledAlertNeverFiresOrWaits() {
        val alert = PriceAlert(12, "AAPL", AlertKind.ABOVE, 100.0, enabled = false)
        val result = run(alert, quote(price = 101.0))
        assertTrue(result.hits.isEmpty())
        assertTrue(result.waiting.isEmpty())
    }

    @Test
    fun staleQuoteNeverFiresMovePeriodOr52WeekKinds() {
        val old = now - 10 * day
        val closes = listOf(PricePoint(old - 10 * day, 50.0))
        val alerts = listOf(
            PriceAlert(20, "AAPL", AlertKind.MOVE, 1.0),
            PriceAlert(21, "AAPL", AlertKind.PCT_PERIOD, 1.0, periodDays = 5),
            PriceAlert(22, "AAPL", AlertKind.HIGH_52W, 0.0, baseline = 50.0),
            PriceAlert(23, "AAPL", AlertKind.LOW_52W, 0.0, baseline = 500.0),
        )
        val q = quote(
            price = 200.0, previousClose = 100.0, fetchedAt = old, marketTime = old,
            yearHigh = 200.0, yearLow = 50.0,
        )
        val result = AlertEngine.evaluate(alerts, mapOf("AAPL" to q), mapOf("AAPL" to closes), now, 30)
        assertTrue(result.hits.isEmpty())
        assertEquals(setOf(20L, 21L, 22L, 23L), result.waiting)
    }

    @Test
    fun dailyMoveFiresAgainOnTheNextSessionWhileTheMarketIsClosed() {
        val alert = PriceAlert(24, "AAPL", AlertKind.MOVE, 2.0)
        val first = run(alert, quote(price = 103.0, previousClose = 100.0))
        assertEquals(1, first.hits.size)
        val nextDay = now + day
        val nextQuote = quote(
            price = 104.0, previousClose = 100.0,
            marketTime = nextDay, fetchedAt = nextDay,
        )
        val next = run(first.updated[0], nextQuote, at = nextDay)
        assertEquals(1, next.hits.size)
        assertEquals(4.0, next.hits[0].percent!!, 1e-9)
    }

    @Test
    fun periodMoveRejectsABaseCloseOlderThanTheWindow() {
        // The only older close is two months back: measuring from it would report a 5-day move
        // that is really a 60-day move.
        val closes = listOf(PricePoint(now - 60 * day, 100.0))
        val q = quote(price = 120.0)
        assertNull(AlertEngine.periodPercent(closes, q, 5))
        val alert = PriceAlert(25, "AAPL", AlertKind.PCT_PERIOD, 5.0, periodDays = 5)
        assertTrue(run(alert, q, closes).hits.isEmpty())
    }

    @Test
    fun dateRemindersRunWithAStalePriceAndClosedMarket() {
        val earnings = now + 2 * day
        val alert = PriceAlert(26, "AAPL", AlertKind.EARNINGS, 0.0, periodDays = 3)
        val stale = quote(fetchedAt = now - 10 * day, marketTime = now - 10 * day, earnings = earnings)
        // The price pass refuses a stale quote...
        assertTrue(run(alert, stale).hits.isEmpty())
        // ...but the date-only pass still evaluates the reminder.
        val result = AlertEngine.evaluateDateReminders(listOf(alert), mapOf("AAPL" to stale), now)
        assertEquals(1, result.hits.size)
        assertTrue(result.waiting.isEmpty())
    }

    @Test
    fun missingOrOldTradeCannotFireOrRearmEvenWhenTheMarketIsClosed() {
        val alert = PriceAlert(30, "AAPL", AlertKind.ABOVE, 100.0)
        val armed = run(alert, quote(price = 105.0, marketTime = 0))
        val unarmed = run(alert.copy(armed = false), quote(price = 90.0, marketTime = now - 4 * day - 1))
        assertTrue(armed.hits.isEmpty())
        assertEquals(setOf(alert.id), armed.waiting)
        assertEquals(setOf(alert.id), unarmed.waiting)
        assertFalse(unarmed.updated.single().armed)
        val lastClose = quote(price = 105.0, fetchedAt = now - 2 * day, marketTime = now - 3 * day)
        assertEquals(1, run(alert, lastClose).hits.size)
        val open = lastClose.copy(type = "CRYPTOCURRENCY", fetchedAt = now)
        assertTrue(run(alert, open).hits.isEmpty())
    }

    @Test
    fun rollingExtremesReplaceExpiredRecordsAndOnlyFireOncePerTradingDay() {
        val cases = listOf(
            PriceAlert(31, "AAPL", AlertKind.HIGH_52W, 0.0, baseline = 200.0) to
                quote(price = 105.0, yearHigh = 105.0, yearHighPrior = 100.0),
            PriceAlert(32, "AAPL", AlertKind.LOW_52W, 0.0, baseline = 1.0) to
                quote(price = 95.0, yearLow = 95.0, yearLowPrior = 100.0),
        )
        for ((alert, price) in cases) {
            val first = run(alert, price)
            assertEquals(1, first.hits.size)
            assertEquals(price.price, first.updated.single().baseline!!, 0.0)
            assertTrue(run(first.updated.single(), price).hits.isEmpty())
        }
    }

    @Test
    fun periodMoveUsesExchangeDatesAcrossUtcMidnightAndTheNewerSameDayPrice() {
        fun time(iso: String) = Instant.parse(iso).toEpochMilli()
        val closes = listOf(
            PricePoint(time("2026-11-25T14:30:00Z"), 80.0),
            PricePoint(time("2026-11-26T14:30:00Z"), 100.0),
            PricePoint(time("2026-11-27T14:30:00Z"), 110.0),
        )
        val q = quote(price = 120.0, marketTime = time("2026-11-28T00:05:00Z"))
            .copy(exchangeZone = "America/New_York")
        assertEquals("2026-11-27", AlertEngine.localDay(q))
        assertEquals(20.0, AlertEngine.periodPercent(closes, q, 1)!!, 0.0)
        assertEquals(20.0, AlertEngine.periodPercent(closes, q.copy(marketTime = time("2026-11-27T20:00:00Z")), 1)!!, 0.0)
        assertEquals(10.0, AlertEngine.periodPercent(closes, q.copy(marketTime = time("2026-11-27T14:00:00Z")), 1)!!, 0.0)
    }

    @Test
    fun remindersDeduplicateByAlertAndUtcEventDateAcrossReschedules() {
        val alert = PriceAlert(33, "AAPL", AlertKind.EARNINGS, 0.0, periodDays = 5)
        val other = alert.copy(id = 34)
        val event = now + 2 * day
        fun reminders(alerts: List<PriceAlert>, date: Long) =
            AlertEngine.evaluateDateReminders(alerts, mapOf("AAPL" to quote(earnings = date)), now)
        val first = reminders(listOf(alert), event)
        val repeated = reminders(first.updated + other, event + 1_000L)
        assertEquals(listOf(other.id), repeated.hits.map { it.alert.id })
        val moved = reminders(repeated.updated, event + day)
        assertEquals(listOf(alert.id, other.id), moved.hits.map { it.alert.id })
        assertTrue(reminders(moved.updated, event).hits.isEmpty())
    }

    @Test
    fun commitRejectsChangedDisabledDeletedAndRecreatedAlerts() {
        val alerts = (1L..5L).map { PriceAlert(it, "AAPL", AlertKind.ABOVE, 100.0) }
        val result = AlertEngine.evaluate(alerts, mapOf("AAPL" to quote(price = 105.0)), now = now)
        val (keep, disabled, deleted, edited, recreated) = alerts
        val added = PriceAlert(6, "AAPL", AlertKind.ABOVE, 100.0)
        val current = listOf(keep, disabled.copy(enabled = false), edited.copy(value = 110.0), recreated.copy(), added)
        val committed = commitAlertEvaluation(current, alerts, result)
        assertEquals(listOf(keep.id), committed.hits.map { it.alert.id })
        assertEquals(result.updated.first(), committed.updated.first())
        assertEquals(current.drop(1), committed.updated.drop(1))
        assertTrue(committed.updated.none { it.id == deleted.id })
        assertTrue(commitAlertEvaluation(committed.updated, alerts, result).hits.isEmpty())
    }

    @Test
    fun reminderUsesExchangeMidnightForTheStartAndEndOfItsWindow() {
        fun time(iso: String) = Instant.parse(iso).toEpochMilli()
        val alert = PriceAlert(35, "AAPL", AlertKind.EARNINGS, 0.0, periodDays = 1)
        val q = quote(earnings = time("2026-12-02T18:00:00Z")).copy(exchangeZone = "Asia/Tokyo")
        fun at(now: String) = AlertEngine.evaluateDateReminders(listOf(alert), mapOf("AAPL" to q), time(now))
        assertTrue(at("2026-12-01T14:59:59Z").hits.isEmpty())
        assertEquals(1, at("2026-12-01T15:00:00Z").hits.size)
        assertTrue(at("2026-12-02T15:00:00Z").hits.isEmpty())
    }

    @Test
    fun legacyReminderFiringIsMigratedWithoutNotifyingAgain() {
        val event = now + 2 * day
        val alert = PriceAlert(35, "AAPL", AlertKind.EARNINGS, 0.0, periodDays = 4, lastFiredAt = now - day)
        val result = AlertEngine.evaluateDateReminders(listOf(alert), mapOf("AAPL" to quote(earnings = event)), now)
        assertTrue(result.hits.isEmpty())
        assertEquals(setOf(event / day), result.updated.single().remindedEventDays)
    }

    // ---- Fire once -------------------------------------------------------------------------

    @Test
    fun fireOnceAlertDisablesItselfAfterTheFirstTrigger() {
        val alert = PriceAlert(40, "AAPL", AlertKind.ABOVE, 100.0, fireOnce = true)
        val first = run(alert, quote(price = 101.0))
        assertEquals(1, first.hits.size)
        val after = first.updated.single()
        assertFalse(after.enabled)
        assertFalse(after.armed)

        // Even if the price crosses again, a disabled alert never fires.
        val rearmed = first.updated.single().copy(armed = true)
        assertTrue(run(rearmed, quote(price = 90.0)).hits.isEmpty())
        assertTrue(run(rearmed, quote(price = 105.0)).hits.isEmpty())
    }

    @Test
    fun defaultAlertStillRepeats() {
        val alert = PriceAlert(41, "AAPL", AlertKind.ABOVE, 100.0)
        assertFalse(alert.fireOnce)
        val first = run(alert, quote(price = 101.0))
        assertEquals(1, first.hits.size)
        assertTrue(first.updated.single().enabled)
    }

    // ---- Ladder ----------------------------------------------------------------------------

    private fun ladder(
        from: Double = 90.0,
        to: Double = 110.0,
        step: Double = 5.0,
        lastPrice: Double? = null,
    ) = PriceAlert(
        50, "AAPL", AlertKind.LADDER, 0.0,
        ladderFrom = from, ladderTo = to, ladderStep = step, lastPrice = lastPrice,
    )

    @Test
    fun ladderLevelsAreInclusiveAndSorted() {
        assertEquals(listOf(90.0, 95.0, 100.0, 105.0, 110.0), AlertEngine.ladderLevels(ladder())!!)
        // Reversed bounds produce the same ascending levels.
        assertEquals(
            AlertEngine.ladderLevels(ladder())!!,
            AlertEngine.ladderLevels(ladder(from = 110.0, to = 90.0))!!,
        )
    }

    @Test
    fun ladderRejectsInvalidOrTooManyLevels() {
        assertNull(AlertEngine.ladderLevels(ladder(from = 0.0)))
        assertNull(AlertEngine.ladderLevels(ladder(step = 0.0)))
        assertNull(AlertEngine.ladderLevels(ladder(step = -1.0)))
        assertNull(AlertEngine.ladderLevels(PriceAlert(1, "AAPL", AlertKind.LADDER, 0.0)))
        // 2001 levels at a 0.01 step exceeds the cap.
        assertNull(AlertEngine.ladderLevels(ladder(from = 1.0, to = 21.0, step = 0.01)))
        assertEquals(2000, AlertEngine.ladderLevels(ladder(from = 1.0, to = 20.99, step = 0.01))!!.size)
    }

    @Test
    fun ladderFirstSightingOnlyRecordsThePrice() {
        val first = run(ladder(), quote(price = 103.0))
        assertTrue(first.hits.isEmpty())
        assertEquals(103.0, first.updated.single().lastPrice!!, 1e-9)
    }

    @Test
    fun ladderFiresWhenPriceCrossesALevelUpThenQuietsForFiveMinutes() {
        val alert = ladder(lastPrice = 98.0)
        val up = run(alert, quote(price = 102.0))
        assertEquals(1, up.hits.size)
        assertEquals(100.0, up.hits.single().level!!, 1e-9)
        assertEquals(102.0, up.updated.single().lastPrice!!, 1e-9)

        // A second crossing within the quiet window is silent but still tracked.
        val quiet = run(up.updated.single(), quote(price = 106.0), at = now + 60_000L)
        assertTrue(quiet.hits.isEmpty())
        assertEquals(106.0, quiet.updated.single().lastPrice!!, 1e-9)

        // After the quiet period a further crossing fires again (106 -> 111 crosses 110).
        val later = run(quiet.updated.single(), quote(price = 111.0), at = now + AlertEngine.LADDER_QUIET_MS + 1L)
        assertEquals(1, later.hits.size)
        assertEquals(110.0, later.hits.single().level!!, 1e-9)
    }

    @Test
    fun ladderFiresWhenPriceCrossesALevelDown() {
        val alert = ladder(lastPrice = 103.0)
        val down = run(alert, quote(price = 99.0))
        assertEquals(1, down.hits.size)
        // The crossed level closest to the current price, i.e. 100.
        assertEquals(100.0, down.hits.single().level!!, 1e-9)
    }

    @Test
    fun ladderIgnoresAPriceThatDoesNotCrossALevel() {
        val alert = ladder(lastPrice = 96.0)
        val result = run(alert, quote(price = 98.5))
        assertTrue(result.hits.isEmpty())
        assertEquals(98.5, result.updated.single().lastPrice!!, 1e-9)
    }

    @Test
    fun ladderLevelsAvoidBinaryArithmeticDrift() {
        // A 0.1 step must generate 0.3 exactly; 0.2 + 0.1 once read 0.30000000000000004.
        val alert = ladder(from = 0.1, to = 0.5, step = 0.1)
        val levels = AlertEngine.ladderLevels(alert)!!
        assertEquals(
            listOf("0.1", "0.2", "0.3", "0.4", "0.5"),
            levels.map { java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() },
        )
        // The count is exact too: 19.99 / 0.01 must be 1999 rungs, not 1998.
        assertEquals(1999, AlertEngine.ladderLevels(ladder(from = 0.01, to = 19.99, step = 0.01))!!.size)
    }

    @Test
    fun ladderFiresWhenTheQuoteLandsExactlyOnAStepLevel() {
        // last 0.25 -> price 0.3 is a genuine crossing of the 0.3 rung.
        val alert = ladder(from = 0.1, to = 0.5, step = 0.1, lastPrice = 0.25)
        val result = run(alert, quote(price = 0.3))
        assertEquals(1, result.hits.size)
        assertEquals(0.3, result.hits.single().level!!, 1e-12)
    }

    @Test
    fun ladderRejectsAnOlderQuoteThatWouldRollBackTheBaseline() {
        // A newer trade at 102 has already been accepted...
        val alert = ladder(lastPrice = 102.0).copy(lastSampleAt = now)
        // ...so an older sample at 98 must not fabricate a downward crossing of 100.
        val older = quote(price = 98.0, marketTime = now - 60_000L, fetchedAt = now)
        val result = run(alert, older)
        assertTrue(result.hits.isEmpty())
        assertEquals(102.0, result.updated.single().lastPrice!!, 1e-9)
        assertEquals(now, result.updated.single().lastSampleAt)
    }

    @Test
    fun ladderRecordsTheNewestAcceptedTradeTime() {
        val alert = ladder(lastPrice = 98.0)
        val trade = now - 5_000L
        val result = run(alert, quote(price = 102.0, marketTime = trade))
        assertEquals(1, result.hits.size)
        assertEquals(trade, result.updated.single().lastSampleAt)
    }

    @Test
    fun ladderQuietWindowTreatsAFutureStartAsExpired() {
        // The clock moved back: lastFiredAt is in the future, so the window must not last hours.
        val alert = ladder(lastPrice = 98.0).copy(lastFiredAt = now + day)
        val result = run(alert, quote(price = 102.0))
        assertEquals(1, result.hits.size)
    }

    // ---- Volume spike ----------------------------------------------------------------------

    @Test
    fun volumeSpikeFiresAtOrAboveTheMultipleOncePerTradingDay() {
        val alert = PriceAlert(60, "AAPL", AlertKind.VOLUME_SPIKE, 2.0)
        // 2.5× the average: fires and records the ratio.
        val first = run(alert, quote(volume = 2_500_000L, averageVolume = 1_000_000L))
        assertEquals(1, first.hits.size)
        assertEquals(2.5, first.hits.single().volumeRatio!!, 1e-9)
        assertEquals(AlertEngine.localDay(quote()), first.updated.single().lastFiredDay)

        // A second spike the same day is silent.
        val same = run(first.updated.single(), quote(volume = 3_000_000L, averageVolume = 1_000_000L))
        assertTrue(same.hits.isEmpty())

        // The next trading day fires again.
        val nextQuote = quote(
            volume = 2_000_000L, averageVolume = 1_000_000L,
            marketTime = now + day, fetchedAt = now + day,
        )
        assertEquals(1, run(first.updated.single(), nextQuote, at = now + day).hits.size)
    }

    @Test
    fun volumeSpikeBelowTheMultipleDoesNotFire() {
        val alert = PriceAlert(61, "AAPL", AlertKind.VOLUME_SPIKE, 2.0)
        val result = run(alert, quote(volume = 1_900_000L, averageVolume = 1_000_000L))
        assertTrue(result.hits.isEmpty())
        assertNull(result.updated.single().lastFiredDay)
    }

    @Test
    fun volumeSpikeWithMissingVolumeOrAverageNeverFires() {
        val alert = PriceAlert(62, "AAPL", AlertKind.VOLUME_SPIKE, 2.0)
        assertTrue(run(alert, quote(volume = null, averageVolume = 1_000_000L)).hits.isEmpty())
        assertTrue(run(alert, quote(volume = 5_000_000L, averageVolume = null)).hits.isEmpty())
        assertTrue(run(alert, quote(volume = 0L, averageVolume = 1_000_000L)).hits.isEmpty())
        assertTrue(run(alert, quote(volume = 5_000_000L, averageVolume = 0L)).hits.isEmpty())
    }

    @Test
    fun volumeSpikeDoesNotFireForAPriorSessionsVolumeOnAWeekend() {
        val alert = PriceAlert(63, "AAPL", AlertKind.VOLUME_SPIKE, 2.0)
        // Friday, 2026-12-04, is still "fresh" under the closed-market window on Sunday, but its
        // volume must not trigger a newly created alert on a non-trading day.
        val fridayClose = java.time.LocalDate.of(2026, 12, 4)
            .atTime(20, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        val sunday = java.time.LocalDate.of(2026, 12, 6)
            .atTime(12, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        val staleSession = quote(
            volume = 5_000_000L, averageVolume = 1_000_000L,
            marketTime = fridayClose, fetchedAt = sunday,
        )
        assertTrue(run(alert, staleSession, at = sunday).hits.isEmpty())
    }

    // ---- Portfolio alerts ------------------------------------------------------------------

    private fun portfolio(
        alerts: List<PriceAlert>,
        value: Double?,
        changePercent: Double?,
        at: Long = now,
        sessionDay: String? = null,
    ) = AlertEngine.evaluatePortfolio(alerts, value, changePercent, "USD", at, sessionDay)

    @Test
    fun portfolioAboveSeedsFromTheFirstSampleThenFiresOnACrossing() {
        val alert = PriceAlert(70, PORTFOLIO_SYMBOL, AlertKind.PORTFOLIO_ABOVE, 10_000.0)
        // The first sample already sits past the threshold: seed, do not announce a crossing.
        val seeded = portfolio(listOf(alert), 10_500.0, null)
        assertTrue(seeded.hits.isEmpty())
        assertFalse(seeded.updated.single().armed)

        // Still above: no repeat, no re-arm.
        val still = portfolio(seeded.updated, 10_400.0, null)
        assertTrue(still.hits.isEmpty())
        assertFalse(still.updated.single().armed)

        // Back below threshold less the margin: re-arms but does not fire.
        val rearmed = portfolio(still.updated, 9_900.0, null)
        assertTrue(rearmed.hits.isEmpty())
        assertTrue(rearmed.updated.single().armed)

        val fired = portfolio(rearmed.updated, 10_100.0, null)
        assertEquals(listOf(70L), fired.hits.map { it.alert.id })
        assertEquals(10_100.0, fired.hits.single().portfolioValue!!, 1e-9)
        assertFalse(fired.updated.single().armed)
    }

    @Test
    fun portfolioBelowSeedsFromTheFirstSampleThenFiresOnACrossing() {
        val alert = PriceAlert(71, PORTFOLIO_SYMBOL, AlertKind.PORTFOLIO_BELOW, 5_000.0)
        val seeded = portfolio(listOf(alert), 4_800.0, null)
        assertTrue(seeded.hits.isEmpty())
        assertFalse(seeded.updated.single().armed)

        val rearmed = portfolio(seeded.updated, 5_100.0, null)
        assertTrue(rearmed.hits.isEmpty())
        assertTrue(rearmed.updated.single().armed)

        val fired = portfolio(rearmed.updated, 4_900.0, null)
        assertEquals(1, fired.hits.size)
        assertFalse(fired.updated.single().armed)
    }

    @Test
    fun portfolioMoveFiresAtMostOncePerDay() {
        val alert = PriceAlert(72, PORTFOLIO_SYMBOL, AlertKind.PORTFOLIO_MOVE, 3.0)
        val first = portfolio(listOf(alert), 10_000.0, -3.5)
        assertEquals(1, first.hits.size)
        assertEquals(-3.5, first.hits.single().percent!!, 1e-9)

        // A further move the same day stays quiet.
        assertTrue(portfolio(first.updated, 10_000.0, -4.0).hits.isEmpty())
    }

    @Test
    fun portfolioMoveDeduplicatesByTheMarketSessionNotTheDeviceDate() {
        val alert = PriceAlert(75, PORTFOLIO_SYMBOL, AlertKind.PORTFOLIO_MOVE, 3.0)
        // Friday's close, evaluated just after midnight into Saturday: the session is unchanged.
        val first = portfolio(listOf(alert), 10_000.0, -4.0, at = now, sessionDay = "2026-12-04")
        assertEquals(1, first.hits.size)
        val afterMidnight = portfolio(first.updated, 10_000.0, -4.0, at = now + day, sessionDay = "2026-12-04")
        assertTrue(afterMidnight.hits.isEmpty())
    }

    @Test
    fun portfolioAlertsWithUnknownValueOrChangeNeverFire() {
        val above = PriceAlert(73, PORTFOLIO_SYMBOL, AlertKind.PORTFOLIO_ABOVE, 1.0)
        val move = PriceAlert(74, PORTFOLIO_SYMBOL, AlertKind.PORTFOLIO_MOVE, 1.0)
        val result = portfolio(listOf(above, move), null, null)
        assertTrue(result.hits.isEmpty())
        assertEquals(setOf(73L, 74L), result.waiting)
        assertTrue(result.updated.all { it.enabled })
    }
}
