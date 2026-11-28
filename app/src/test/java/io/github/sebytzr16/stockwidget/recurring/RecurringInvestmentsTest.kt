package io.github.sebytzr16.stockwidget.recurring

import io.github.sebytzr16.stockwidget.core.ExchangeCalendars
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.HolidayPolicy
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.LedgerEdit
import io.github.sebytzr16.stockwidget.core.ledger.OccurrenceState
import io.github.sebytzr16.stockwidget.core.ledger.RecordingMode
import io.github.sebytzr16.stockwidget.core.ledger.RecurringMarket
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.TransactionDraft
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.editTransaction
import io.github.sebytzr16.stockwidget.core.ledger.ledgerPositions
import io.github.sebytzr16.stockwidget.core.recurring.DAILY_CLOSE_NOTE
import io.github.sebytzr16.stockwidget.core.recurring.EstimateHistory
import io.github.sebytzr16.stockwidget.core.recurring.confirmOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.correctOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.deleteRecurringTransaction
import io.github.sebytzr16.stockwidget.core.recurring.dueOccurrences
import io.github.sebytzr16.stockwidget.core.recurring.estimateTransaction
import io.github.sebytzr16.stockwidget.core.recurring.hasTradingCurrency
import io.github.sebytzr16.stockwidget.core.recurring.id
import io.github.sebytzr16.stockwidget.core.recurring.occurrences
import io.github.sebytzr16.stockwidget.core.recurring.processedOccurrenceIds
import io.github.sebytzr16.stockwidget.core.recurring.pruneArchivedPlans
import io.github.sebytzr16.stockwidget.core.recurring.recordOccurrences
import io.github.sebytzr16.stockwidget.core.recurring.recordRecurringRun
import io.github.sebytzr16.stockwidget.core.recurring.recurringReviews
import io.github.sebytzr16.stockwidget.core.recurring.skipOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.updateRecurringPlan
import io.github.sebytzr16.stockwidget.core.recurring.usesStoredSessionTimes
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class RecurringInvestmentsTest {
    private val us = ExchangeCalendars.us
    private val clock = LocalTime.of(10, 0)
    private val start = LocalDate.parse("2025-02-01")
    private val plan = RecurringPlan(
        id = "plan", symbol = "ABC", cadence = Cadence.Daily, startDate = start, zone = ZoneOffset.UTC,
        expectedTime = clock, amountCash = BigDecimal("100"), fundingCurrency = "USD", fractionalScale = 3,
        holidayPolicy = HolidayPolicy.NEXT,
    )

    @Test fun monthlyClampsToMonthEndAndRecoversTheAnchor() {
        val monthly = plan.copy(startDate = LocalDate.parse("2024-01-31"), cadence = Cadence.Monthly)
        val dates = occurrences(monthly, monthly.startDate, LocalDate.parse("2024-04-30"), null)
        assertEquals(listOf("2024-01-31", "2024-02-29", "2024-03-31", "2024-04-30"), dates.map { it.sessionDate.toString() })
    }

    @Test fun weeklyKeepsWallClockTimeAcrossDst() {
        val first = LocalDate.parse("2025-03-03")
        val weekly = plan.copy(startDate = first, cadence = Cadence.Weekly, zone = us.zone)
        val dates = occurrences(weekly, first, first.plusWeeks(2), us)
        assertEquals(listOf(clock, clock, clock), dates.map { it.key.scheduledLocalDateTime.toLocalTime() })
        assertEquals(Instant.parse("2025-03-03T15:00:00Z"), Instant.ofEpochMilli(dates[0].expectedAt))
        assertEquals(Instant.parse("2025-03-10T14:00:00Z"), Instant.ofEpochMilli(dates[1].expectedAt))
        assertEquals("plan@2025-03-10T10:00", dates[1].key.id)
    }

    @Test fun holidayPoliciesHonorQueryBoundariesAndPlanDates() {
        val first = LocalDate.parse("2025-04-11")
        val through = first.plusWeeks(2)
        val weekly = plan.copy(startDate = first, cadence = Cadence.Weekly, zone = us.zone)
        fun dates(policy: HolidayPolicy) =
            occurrences(weekly.copy(holidayPolicy = policy), first, through, us).map { it.sessionDate.dayOfMonth }
        assertEquals(listOf(11, 21, 25), dates(HolidayPolicy.NEXT))
        assertEquals(listOf(11, 17, 25), dates(HolidayPolicy.PREVIOUS))
        assertEquals(listOf(11, 25), dates(HolidayPolicy.SKIP))

        val beforeHoliday = LocalDate.parse("2025-04-17")
        val afterHoliday = LocalDate.parse("2025-04-21")
        assertEquals(1, occurrences(weekly.copy(holidayPolicy = HolidayPolicy.PREVIOUS), beforeHoliday, beforeHoliday, us).size)
        assertEquals(1, occurrences(weekly, afterHoliday, afterHoliday, us).size)
        assertTrue(occurrences(weekly.copy(endDate = first.plusWeeks(1)), afterHoliday, through, us).isEmpty())
    }

    @Test fun dailyUsesOnlyExchangeSessionsWhileCryptoIncludesWeekends() {
        val friday = LocalDate.parse("2025-04-18")
        val monday = friday.plusDays(3)
        assertEquals(listOf(monday), occurrences(plan.copy(zone = us.zone), friday, monday, us).map { it.sessionDate })
        assertEquals(4, occurrences(plan, friday, monday, null).size)
    }

    @Test fun biweeklyAndCustomStayAnchoredInLaterQueries() {
        assertEquals(listOf(14L, 28L), occurrences(plan.copy(cadence = Cadence.Biweekly), start.plusDays(5), start.plusDays(28), null)
            .map { it.sessionDate.toEpochDay() - start.toEpochDay() })
        assertEquals(listOf(6L, 9L, 12L), occurrences(plan.copy(cadence = Cadence.Custom(3)), start.plusDays(5), start.plusDays(13), null)
            .map { it.sessionDate.toEpochDay() - start.toEpochDay() })
    }

    @Test fun planZoneControlsTheLocalDateEvenWhenTheSessionUsesAnotherDate() {
        val toronto = ZoneId.of("America/Toronto")
        val crypto = plan.copy(
            zone = toronto, expectedTime = LocalTime.of(22, 0),
            market = RecurringMarket("CCC", "CRYPTOCURRENCY", "USD", ZoneOffset.UTC),
        )
        val due = occurrences(crypto, start, start, null).single()
        assertEquals(start, due.key.scheduledLocalDateTime.toLocalDate())
        assertEquals(start.plusDays(1), due.sessionDate)
        assertTrue(due.expectedAt in due.session)
    }

    @Test fun catchUpIsIdempotentAndChecksBothLedgerSourcesForKeys() {
        val now = at(start.plusDays(9), clock)
        val blank = Ledger(plans = listOf(plan))
        val due = dueOccurrences(plan, now, null, blank.processedOccurrenceIds())
        assertEquals(10, due.size)
        val rows = due.map { it to estimateTransaction(plan, it, EstimateHistory("USD"), now) }
        val saved = blank.recordOccurrences(rows)
        assertEquals(10, saved.transactions.size)
        assertEquals(10, saved.occurrences.size)
        assertTrue(dueOccurrences(plan, now, null, saved.processedOccurrenceIds()).isEmpty())
        assertEquals(saved, saved.recordOccurrences(rows))
        val partial = Ledger(transactions = listOf(rows[0].second), occurrences = listOf(OccurrenceState(due[2].key, TransactionStatus.SKIPPED)))
        val remaining = dueOccurrences(plan, now, null, partial.processedOccurrenceIds())
        assertEquals(8, remaining.size)
        assertEquals(due[1].key, remaining.first().key)
    }

    @Test fun pauseResumeAndCancellationRespectTimeBoundaries() {
        val now = at(start.plusDays(3), clock)
        assertTrue(dueOccurrences(plan.copy(paused = true), now, null, emptySet()).isEmpty())
        val truncated = plan.copy(resumeAt = at(start.plusDays(1), clock) + 1, cancelledAt = now - 1)
        assertEquals(listOf(start.plusDays(2)), dueOccurrences(truncated, now, null, emptySet()).map { it.sessionDate })
    }

    @Test fun editingAndPausingPreserveOverdueSlotsFromTheOriginalSchedule() {
        val editTime = at(start.plusDays(1), LocalTime.NOON)
        val ledger = Ledger(plans = listOf(plan))
        val edited = ledger.updateRecurringPlan(plan.copy(expectedTime = LocalTime.of(13, 0)), plan, editTime) { "edited" }
        val old = edited.plans.single { it.superseded }
        val new = edited.plans.single { !it.superseded }
        val now = at(start.plusDays(2), LocalTime.NOON)
        assertEquals(listOf(start, start.plusDays(1)), dueOccurrences(old, now, null, emptySet()).map { it.sessionDate })
        // Today's slot was already due before the edit, so the new time must not create a second buy.
        assertTrue(dueOccurrences(new, at(start.plusDays(1), LocalTime.of(14, 0)), null, emptySet()).isEmpty())
        assertEquals(listOf(start.plusDays(2)), dueOccurrences(new, at(start.plusDays(2), LocalTime.of(14, 0)), null, emptySet())
            .map { it.sessionDate })
        val paused = ledger.updateRecurringPlan(plan.copy(paused = true), plan, editTime) { "paused" }
        val visible = paused.plans.single { !it.superseded }
        assertTrue(dueOccurrences(visible, now, null, emptySet()).isEmpty())
        assertEquals(2, dueOccurrences(paused.plans.single { it.superseded }, now, null, emptySet()).size)
        val resumed = paused.updateRecurringPlan(visible.copy(paused = false), visible, now) { "unused" }
        assertTrue(dueOccurrences(resumed.plans.single { !it.superseded }, now, null, emptySet()).isEmpty())
    }

    @Test fun cashUsesFeesFxAndDownwardRoundingAtTheNearestBarAfterExpectedTime() {
        val plan = plan.copy(fundingCurrency = "CAD", estimatedFees = BigDecimal("2.50"))
        val due = occurrences(plan, start, start, null).single()
        val history = EstimateHistory("USD", intraday = listOf(
            PricePoint(due.expectedAt + 120_000, 30.0),
            PricePoint(due.expectedAt - 60_000, 10.0),
            PricePoint(due.expectedAt + 60_000, 21.0),
            PricePoint(due.session.end, 1.0),
        ))
        val tx = estimateTransaction(plan, due, history, due.session.end, BigDecimal("1.25"), BigDecimal("1.25"))
        assertEquals(BigDecimal("3.714"), tx.quantity)
        assertEquals(0, BigDecimal("2.0").compareTo(tx.fees))
        assertEquals(BigDecimal("1.25"), tx.fxRate)
        assertEquals(21, tx.unitPrice?.toInt())
        assertEquals(due.expectedAt + 60_000, tx.tradeTime)
        assertEquals(TransactionStatus.ESTIMATED, tx.status)
        assertEquals(TransactionSource.ESTIMATED, tx.source)
    }

    @Test fun missingPriceAndFundingFxStayPending() {
        val due = occurrences(plan, start, start, null).single()
        val absent = estimateTransaction(plan, due, EstimateHistory("USD"), due.session.end)
        assertNull(absent.unitPrice)
        assertNull(absent.quantity)
        assertEquals(TransactionStatus.PENDING, absent.status)
        val fxMissing = estimateTransaction(
            plan.copy(fundingCurrency = "CAD"), due,
            EstimateHistory("USD", intraday = listOf(PricePoint(due.expectedAt, 20.0))), due.session.end,
        )
        assertEquals(TransactionStatus.PENDING, fxMissing.status)
        assertNull(fxMissing.quantity)
    }

    @Test fun fixedQuantityStaysExactAndCloseFallbackNeedsConsentAndCompletedSession() {
        val fixed = plan.copy(amountCash = null, shares = BigDecimal("0.12345"))
        val due = occurrences(fixed, start, start, null).single()
        val history = EstimateHistory("GBp", daily = listOf(
            PricePoint(due.session.start - 1, 50.0),
            PricePoint(due.session.start, 1234.0),
            PricePoint(due.session.end, 25.0),
        ))
        assertEquals(TransactionStatus.PENDING, estimateTransaction(fixed, due, history, due.session.end).status)
        val optedIn = fixed.copy(allowCloseFallback = true)
        assertEquals(TransactionStatus.PENDING, estimateTransaction(optedIn, due, history, due.session.end - 1).status)
        val tx = estimateTransaction(optedIn, due, history, due.session.end)
        assertEquals(BigDecimal("0.12345"), tx.quantity)
        assertEquals("GBP", tx.currency)
        assertEquals(0, BigDecimal("12.34").compareTo(tx.unitPrice))
        assertEquals(DAILY_CLOSE_NOTE, tx.note)
    }

    @Test fun confirmationUpdatesThePositionAndSkipRemovesTheEstimate() {
        val due = occurrences(plan, start, start, null).single()
        val row = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val ledger = Ledger(plans = listOf(plan)).recordOccurrences(listOf(due to row))
        assertTrue(ledgerPositions(ledger.transactions).getValue("ABC").containsEstimates)
        assertEquals(1, ledger.recurringReviews(promptOnly = true).size)
        val confirmed = ledger.confirmOccurrence(due.key.id)
        assertEquals(TransactionStatus.CONFIRMED, confirmed.occurrences.single().status)
        assertFalse(ledgerPositions(confirmed.transactions).getValue("ABC").containsEstimates)
        assertEquals(0, confirmed.recurringReviews(promptOnly = true).size)
        assertEquals(confirmed, confirmed.confirmOccurrence(due.key.id))
        val skipped = ledger.skipOccurrence(due.key.id)
        assertEquals(TransactionStatus.SKIPPED, skipped.transactions.single().status)
        assertEquals(TransactionStatus.SKIPPED, skipped.occurrences.single().status)
        assertTrue(ledgerPositions(skipped.transactions).isEmpty())
        assertEquals(skipped, skipped.recordOccurrences(listOf(due to row)))
    }

    @Test fun editingAConfirmedRecurringTradeKeepsItsOccurrenceLink() {
        val due = occurrences(plan, start, start, null).single()
        val row = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val confirmed = Ledger(plans = listOf(plan)).recordOccurrences(listOf(due to row)).confirmOccurrence(due.key.id)
        val target = confirmed.transactions.single()
        val draft = TransactionDraft(
            symbol = target.symbol,
            type = TransactionType.BUY,
            tradeTime = target.tradeTime,
            quantity = BigDecimal("3"),
            unitPrice = BigDecimal("21"),
            currency = "USD",
        )
        val edited = (confirmed.editTransaction(target.id, draft, due.session.end + 1) as LedgerEdit.Changed).ledger
        val replacement = edited.transactions.last()
        assertEquals(due.key.id, replacement.occurrenceId)
        assertEquals(replacement.id, edited.occurrences.single().transactionId)
        assertEquals(TransactionStatus.CONFIRMED, edited.occurrences.single().status)
    }

    @Test fun deletingARecurringTransactionReopensItsOccurrenceAndKeepsOtherRows() {
        val due = occurrences(plan, start, start, null).single()
        val row = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val confirmed = Ledger(plans = listOf(plan)).recordOccurrences(listOf(due to row)).confirmOccurrence(due.key.id)
        val target = confirmed.transactions.single()
        val unrelated = row.copy(
            id = "manual", occurrenceId = null, status = TransactionStatus.CONFIRMED,
            source = TransactionSource.MANUAL,
        )
        val ledger = confirmed.copy(transactions = confirmed.transactions + unrelated)
        val deleted = (ledger.deleteRecurringTransaction(target.id) as LedgerEdit.Changed).ledger
        assertEquals(listOf("manual"), deleted.transactions.map { it.id })
        assertTrue(deleted.occurrences.isEmpty())
        assertTrue(dueOccurrences(plan, due.expectedAt + 1, null, deleted.processedOccurrenceIds()).any { it.key == due.key })
        assertEquals(0, BigDecimal("5").compareTo(ledgerPositions(deleted.transactions).getValue("ABC").quantity))
    }

    @Test fun deletingACorrectedRecurringTradeRemovesItsWholeChain() {
        val due = occurrences(plan, start, start, null).single()
        val row = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val ledger = Ledger(plans = listOf(plan)).recordOccurrences(listOf(due to row))
        val imported = row.copy(
            id = "broker", occurrenceId = null, quantity = BigDecimal("2"),
            status = TransactionStatus.CONFIRMED, source = TransactionSource.IMPORTED,
        )
        val corrected = ledger.correctOccurrence(due.key.id, imported)
        val deleted = (corrected.deleteRecurringTransaction("broker") as LedgerEdit.Changed).ledger
        assertTrue(deleted.transactions.isEmpty())
        assertTrue(deleted.occurrences.isEmpty())
        assertTrue(dueOccurrences(plan, due.expectedAt + 1, null, deleted.processedOccurrenceIds()).any { it.key == due.key })
    }

    @Test fun autoModeCanBeReviewedWithoutPromptingEvenAfterEditingMode() {
        val due = occurrences(plan, start, start, null).single()
        val row = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val autoPlan = plan.copy(mode = RecordingMode.AUTO_ESTIMATE)
        val recorded = Ledger(plans = listOf(autoPlan)).recordOccurrences(listOf(due to row))
        val auto = recorded.updateRecurringPlan(plan, autoPlan, due.expectedAt + 1) { "unused" }
        assertEquals(plan.id, auto.plans.single().id)
        assertTrue(auto.recurringReviews(promptOnly = true).isEmpty())
        assertEquals(TransactionStatus.ESTIMATED, auto.recurringReviews(promptOnly = false).single().transaction.status)
    }

    @Test fun correctionReplacesAnEstimateWithAnExistingImportWithoutDoubleCounting() {
        val due = occurrences(plan, start, start, null).single()
        val estimate = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val imported = estimate.copy(
            id = "broker-buy", quantity = BigDecimal("2"), status = TransactionStatus.CONFIRMED,
            source = TransactionSource.IMPORTED, occurrenceId = null,
        )
        val ledger = Ledger(transactions = listOf(imported)).recordOccurrences(listOf(due to estimate))
        val corrected = ledger.correctOccurrence(due.key.id, imported)
        assertEquals(imported.id, corrected.occurrences.single().transactionId)
        assertEquals(estimate.id, corrected.transactions.single { it.type == TransactionType.CORRECTION }.reversedId)
        val position = ledgerPositions(corrected.transactions).getValue("ABC")
        assertEquals(BigDecimal("2"), position.quantity)
        assertFalse(position.containsEstimates)
        assertFalse(position.hasInconsistency)
        assertEquals(corrected, corrected.correctOccurrence(due.key.id, imported))
    }

    @Test fun pendingCanBeCorrectedButCannotBeConfirmedAsIs() {
        val due = occurrences(plan, start, start, null).single()
        val pending = estimateTransaction(plan, due, EstimateHistory("USD"), due.session.end)
        val ledger = Ledger().recordOccurrences(listOf(due to pending))
        assertEquals(ledger, ledger.confirmOccurrence(due.key.id))
        val actual = pending.copy(
            id = "manual", source = TransactionSource.MANUAL, status = TransactionStatus.CONFIRMED,
            unitPrice = BigDecimal("40"), quantity = BigDecimal("2"),
        )
        val result = ledger.correctOccurrence(due.key.id, actual)
        assertEquals(TransactionStatus.CONFIRMED, result.occurrences.single().status)
        val position = ledgerPositions(result.transactions).getValue("ABC")
        assertEquals(BigDecimal("2"), position.quantity)
        assertFalse(position.hasInconsistency)
    }

    @Test fun recordingOptionsRoundTripAndLegacyFieldsDefaultSafely() {
        val legacy = """{"version":1,"transactions":[],"plans":[{"id":"plan","symbol":"ABC","cadence":"DAILY",
            "startDate":"2025-02-01","zone":"Z","expectedTime":"10:00","amountCash":"100","fundingCurrency":"USD",
            "fractionalScale":3,"holidayPolicy":"NEXT","paused":false}]}"""
        assertEquals(plan, LedgerCodec.decode(legacy).plans.single())
        val configured = plan.copy(
            mode = RecordingMode.AUTO_ESTIMATE, estimatedFees = BigDecimal("1.50"), allowCloseFallback = true,
            market = RecurringMarket("NYSE", "EQUITY", "USD", us.zone, us.open, us.close),
            resumeAt = 1L, cancelledAt = 2L,
        )
        val ledger = Ledger(plans = listOf(configured), occurrences = listOf(
            OccurrenceState(occurrences(plan, start, start, null).single().key, TransactionStatus.PENDING, "row", false),
        ))
        assertEquals(ledger, LedgerCodec.decode(LedgerCodec.encode(ledger)))
    }

    @Test fun pendingEstimatesOfConfirmPlansArePromptedLikeOtherEstimates() {
        val due = occurrences(plan, start, start, null).single()
        val pending = estimateTransaction(plan, due, EstimateHistory("USD"), due.session.end)
        assertEquals(TransactionStatus.PENDING, pending.status)
        val confirm = Ledger(plans = listOf(plan)).recordOccurrences(listOf(due to pending))
        assertEquals(1, confirm.recurringReviews(promptOnly = true).size)
        val auto = Ledger(plans = listOf(plan.copy(mode = RecordingMode.AUTO_ESTIMATE)))
            .recordOccurrences(listOf(due to pending))
        assertTrue(auto.recurringReviews(promptOnly = true).isEmpty())
        assertEquals(1, auto.recurringReviews(promptOnly = false).size)
    }

    @Test fun dailyPlansNeverDoubleUpWhenAHolidaySlotMovesToTheNextSession() {
        val thursday = LocalDate.parse("2025-04-17")
        val monday = LocalDate.parse("2025-04-21")
        val daily = plan.copy(zone = us.zone, holidayPolicy = HolidayPolicy.NEXT)
        assertEquals(listOf(thursday, monday), occurrences(daily, thursday, monday, us).map { it.sessionDate })
    }

    @Test fun planMetadataHelpersDetectUnknownCalendarsAndMissingCurrency() {
        assertTrue(RecurringMarket("UNKNOWNX", "EQUITY", "USD", ZoneOffset.UTC).usesStoredSessionTimes())
        assertFalse(RecurringMarket("NYSE", "EQUITY", "USD", us.zone).usesStoredSessionTimes())
        assertFalse(RecurringMarket("CCC", "CRYPTOCURRENCY", "USD", ZoneOffset.UTC).usesStoredSessionTimes())
        assertFalse(RecurringMarket("IDX", "INDEX", "", ZoneOffset.UTC).hasTradingCurrency())
        assertTrue(RecurringMarket("NYSE", "EQUITY", "USD", us.zone).hasTradingCurrency())
    }

    @Test fun metadataEditsKeepThePlanIdAndScheduleEditsArchiveIt() {
        val ledger = Ledger(plans = listOf(plan))
        val editTime = at(start.plusDays(1), LocalTime.NOON)
        val feesOnly = ledger.updateRecurringPlan(plan.copy(estimatedFees = BigDecimal("1")), plan, editTime) { "unused" }
        assertEquals(listOf(plan.id), feesOnly.plans.map { it.id })
        assertEquals(BigDecimal("1"), feesOnly.plans.single().estimatedFees)
        val moved = ledger.updateRecurringPlan(plan.copy(expectedTime = LocalTime.of(13, 0)), plan, editTime) { "edited" }
        assertEquals(2, moved.plans.size)
        assertEquals("edited", moved.plans.single { !it.superseded }.id)
    }

    @Test fun finishedArchivedRevisionsArePrunedAfterTheirOverdueSlotsAreRecorded() {
        val editTime = at(start.plusDays(1), LocalTime.NOON)
        val ledger = Ledger(plans = listOf(plan))
            .updateRecurringPlan(plan.copy(expectedTime = LocalTime.of(13, 0)), plan, editTime) { "edited" }
        val archived = ledger.plans.single { it.superseded }
        val now = at(start.plusDays(2), LocalTime.NOON)
        val rows = dueOccurrences(archived, now, null, emptySet()).map { due ->
            due to estimateTransaction(archived, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), now)
        }
        assertEquals(2, rows.size)
        val saved = requireNotNull(ledger.recordRecurringRun(archived, rows, now))
        assertEquals(2, saved.transactions.size)
        assertTrue(saved.plans.any { it.superseded })
        val reviewed = saved.occurrences.fold(saved) { acc, state -> acc.confirmOccurrence(state.key.id) }
        val pruned = reviewed.pruneArchivedPlans(now)
        assertTrue(pruned.plans.none { it.superseded })
        assertEquals(pruned, pruned.pruneArchivedPlans(now))
    }

    @Test fun runsStoreResolvedMetadataAndAreDiscardedWhenTheStoredPlanChanged() {
        val due = occurrences(plan, start, start, null).single()
        val row = estimateTransaction(plan, due, EstimateHistory("USD", listOf(PricePoint(due.expectedAt, 20.0))), due.session.end)
        val market = RecurringMarket("CCC", "CRYPTOCURRENCY", "USD", ZoneOffset.UTC)
        val stored = requireNotNull(
            Ledger(plans = listOf(plan)).recordRecurringRun(plan.copy(market = market), listOf(due to row), at(start, clock)),
        )
        assertEquals(market, stored.plans.single().market)
        assertEquals(1, stored.transactions.size)
        val resumed = Ledger(plans = listOf(plan.copy(resumeAt = 1)))
        assertNull(resumed.recordRecurringRun(plan, listOf(due to row), at(start, clock)))
    }

    private fun at(date: LocalDate, time: LocalTime) = date.atTime(time).toInstant(ZoneOffset.UTC).toEpochMilli()
}
