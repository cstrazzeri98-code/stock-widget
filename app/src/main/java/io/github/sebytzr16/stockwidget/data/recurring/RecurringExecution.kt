package io.github.sebytzr16.stockwidget.data.recurring

import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.Currencies
import io.github.sebytzr16.stockwidget.core.Portfolio
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.RecurringMarket
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.recurring.EstimateHistory
import io.github.sebytzr16.stockwidget.core.recurring.RecurringHistoryProvider
import io.github.sebytzr16.stockwidget.core.recurring.ScheduledOccurrence
import io.github.sebytzr16.stockwidget.core.recurring.calendar
import io.github.sebytzr16.stockwidget.core.recurring.dueOccurrences
import io.github.sebytzr16.stockwidget.core.recurring.estimatePrice
import io.github.sebytzr16.stockwidget.core.recurring.estimateTransaction
import io.github.sebytzr16.stockwidget.core.recurring.hasTradingCurrency
import io.github.sebytzr16.stockwidget.core.recurring.isValid
import io.github.sebytzr16.stockwidget.core.recurring.processedOccurrenceIds
import io.github.sebytzr16.stockwidget.core.recurring.recurringMarket
import io.github.sebytzr16.stockwidget.core.recurring.usesStoredSessionTimes
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit

internal enum class RecurringRun { FINISHED, RETRY }

/** Outcome of persisting one plan's estimates. A stale plan was edited during the run and must not retry. */
internal enum class RecurringSave { SAVED, STALE, FAILED }

internal class RecurringExecution(
    private val provider: MarketDataProvider,
    private val cachedMarket: (String) -> RecurringMarket?,
    private val save: (RecurringPlan, List<Pair<ScheduledOccurrence, Transaction>>) -> RecurringSave,
) {
    suspend fun run(ledger: Ledger, home: String, now: Long): RecurringRun {
        val requests = RunHistory(provider)
        val processed = ledger.processedOccurrenceIds()
        var retry = false
        for (plan in ledger.plans) {
            if (plan.paused || plan.resumeAt?.let { it > now } == true) continue
            if (plan.startDate > Instant.ofEpochMilli(now).atZone(plan.zone).toLocalDate().plusDays(1)) continue
            val (market, lookupError) = resolveMarket(plan)
            if (lookupError is ProviderError.RateLimited) return RecurringRun.RETRY
            if (lookupError != null) retry = retry || lookupError.isTransient
            if (market == null) continue
            val calendar = market.calendar()
            if (calendar == null && market.type != "CRYPTOCURRENCY") continue
            val resolvedPlan = plan.copy(market = market)
            val due = dueOccurrences(resolvedPlan, now, calendar, processed)
            if (due.isEmpty()) continue
            val rows = mutableListOf<Pair<ScheduledOccurrence, Transaction>>()
            try {
                val intraday = newestBarsBySession(requests, resolvedPlan, due, now)
                val needsClose = due.filter {
                    plan.allowCloseFallback && now >= it.session.end && intraday[it].orEmpty().isEmpty()
                }
                val daily = if (needsClose.isEmpty()) emptyList() else requests.daily(
                    plan.symbol, needsClose.minOf { it.session.start }, needsClose.maxOf { it.session.end },
                )
                val dailyByDate = daily.groupBy { Instant.ofEpochMilli(it.time).atZone(due.first().exchangeZone).toLocalDate() }
                val currency = Currencies.unit(market.currency).major
                val firstSession = due.minOf { it.session.start }
                for (occurrence in due) {
                    val history = EstimateHistory(
                        market.currency, intraday[occurrence].orEmpty(), dailyByDate[occurrence.sessionDate].orEmpty(),
                    )
                    val price = estimatePrice(plan, occurrence, history, now)
                    if (price == null && occurrence.session.end > now) continue
                    val needsFunding = plan.amountCash != null || plan.estimatedFees.signum() > 0
                    val fundingFx = if (price != null && needsFunding) {
                        requests.fx(currency, plan.fundingCurrency, firstSession, price.time, now)
                    } else null
                    val homeFx = if (price != null) {
                        try {
                            requests.fx(currency, home, firstSession, price.time, now)
                        } catch (e: RetryHistory) {
                            if (e.rateLimited) throw e
                            // Historical home FX is optional when it was not needed to size the buy.
                            null
                        }
                    } else null
                    val row = estimateTransaction(plan, occurrence, history, now, fundingFx, homeFx)
                    if (row.status != TransactionStatus.PENDING || occurrence.session.end <= now) {
                        rows.add(occurrence to row)
                    }
                }
            } catch (e: RetryHistory) {
                retry = true
                if (e.rateLimited) {
                    if (rows.isNotEmpty()) save(resolvedPlan, rows)
                    return RecurringRun.RETRY
                }
            }
            if (rows.isNotEmpty() && save(resolvedPlan, rows) == RecurringSave.FAILED) retry = true
        }
        return if (retry) RecurringRun.RETRY else RecurringRun.FINISHED
    }

    /**
     * Plans keep the exchange metadata resolved when they were created. Exchanges without a
     * built-in calendar only stored one quote's session times, so prefer the latest cached quote
     * (or a fresh one) instead of trusting early-close times forever.
     */
    private suspend fun resolveMarket(plan: RecurringPlan): Pair<RecurringMarket?, ProviderError?> {
        val stored = plan.market
        if (stored != null && !stored.usesStoredSessionTimes()) return stored to null
        cachedMarket(plan.symbol)?.takeIf { it.hasTradingCurrency() }?.let { return it to null }
        return when (val quote = provider.quote(plan.symbol)) {
            is ProviderResult.Success -> (quote.value.recurringMarket() ?: stored) to null
            // Stored times are better than skipping the purchase when only refreshing them failed.
            is ProviderResult.Failure -> if (stored != null) stored to null else null to quote.error
        }
    }

    private suspend fun newestBarsBySession(
        requests: RunHistory,
        plan: RecurringPlan,
        due: List<ScheduledOccurrence>,
        now: Long,
    ): Map<ScheduledOccurrence, List<PricePoint>> {
        val bars = mutableMapOf<ScheduledOccurrence, List<PricePoint>>()
        val today = Instant.ofEpochMilli(now).atZone(due.first().exchangeZone).toLocalDate()
        val ranges = listOf(
            Triple(ChartRange.D1, 0L, 5L),
            Triple(ChartRange.W1, 7L, 15L),
            Triple(ChartRange.M1, 30L, 60L),
        )
        for ((range, days, minutes) in ranges) {
            val candidates = due.filter {
                it !in bars && it.sessionDate >= today.minusDays(days) &&
                    it.expectedAt < it.session.end && now >= minOf(it.session.start + minutes * 60_000, it.session.end)
            }
            if (candidates.isEmpty()) continue
            val points = requests.intraday(plan.symbol, range)
            for (occurrence in candidates) {
                val matches = points.filter {
                    it.isValid && it.time in occurrence.session && it.time >= occurrence.expectedAt &&
                        minOf(it.time + minutes * 60_000, occurrence.session.end) <= now
                }
                if (matches.isNotEmpty()) bars[occurrence] = matches
            }
        }
        return bars
    }
}

private class RetryHistory(val rateLimited: Boolean) : RuntimeException()

private val ProviderError.isTransient: Boolean
    get() = this == ProviderError.Network || this == ProviderError.Parse || this is ProviderError.RateLimited

private class RunHistory(private val provider: MarketDataProvider) {
    private val raw = provider as? RecurringHistoryProvider
    private val intraday = mutableMapOf<Pair<String, ChartRange>, ProviderResult<List<PricePoint>>>()
    private val daily = mutableMapOf<Triple<String, Long, Long>, ProviderResult<List<PricePoint>>>()

    suspend fun intraday(symbol: String, range: ChartRange): List<PricePoint> =
        intraday.getOrPut(symbol to range) {
            raw?.recurringIntraday(symbol, range) ?: chart(symbol, range)
        }.pointsOrRetry()

    suspend fun daily(symbol: String, from: Long, until: Long): List<PricePoint> =
        daily.getOrPut(Triple(symbol, from, until)) {
            raw?.recurringDaily(symbol, from, until) ?: chart(symbol, ChartRange.Y1)
        }.pointsOrRetry()

    suspend fun fx(from: String, to: String, firstSession: Long, at: Long, now: Long): BigDecimal? {
        if (from.isBlank() || to.isBlank()) return null
        if (from == to) return BigDecimal.ONE
        val symbol = Portfolio.fxSymbol(from, to)
        val atInstant = Instant.ofEpochMilli(at)
        if (ChronoUnit.HOURS.between(atInstant, Instant.ofEpochMilli(now)) in 0..24) {
            intraday(symbol, ChartRange.D1).asSequence()
                .filter { it.isValid && it.time >= at - 24 * 60 * 60_000L && it.time + 5 * 60_000 <= at }
                .maxByOrNull { it.time }?.let { return it.price.toBigDecimal() }
        }
        // Use a completed earlier daily FX bar. Daily candle timestamps denote their start.
        val cutoff = atInstant.minus(1, ChronoUnit.DAYS).toEpochMilli()
        val oldest = atInstant.minus(8, ChronoUnit.DAYS).toEpochMilli()
        return daily(symbol, Instant.ofEpochMilli(firstSession).minus(8, ChronoUnit.DAYS).toEpochMilli(), now)
            .asSequence().filter { it.isValid && it.time in oldest..cutoff }
            .maxByOrNull { it.time }?.price?.toBigDecimal()
    }

    private suspend fun chart(symbol: String, range: ChartRange): ProviderResult<List<PricePoint>> =
        when (val series = provider.history(symbol, range)) {
            is ProviderResult.Success -> ProviderResult.Success(series.value.points)
            is ProviderResult.Failure -> series
        }

    private fun ProviderResult<List<PricePoint>>.pointsOrRetry(): List<PricePoint> = when (this) {
        is ProviderResult.Success -> value
        is ProviderResult.Failure -> {
            if (error.isTransient) throw RetryHistory(error is ProviderError.RateLimited)
            emptyList()
        }
    }
}
