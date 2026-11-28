package io.github.sebytzr16.stockwidget.recurring

import io.github.sebytzr16.stockwidget.core.ChartRange
import io.github.sebytzr16.stockwidget.core.NewsItem
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.RangeSeries
import io.github.sebytzr16.stockwidget.core.SearchResult
import io.github.sebytzr16.stockwidget.core.Session
import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.HolidayPolicy
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.RecurringMarket
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.provider.MarketDataProvider
import io.github.sebytzr16.stockwidget.core.provider.ProviderError
import io.github.sebytzr16.stockwidget.core.provider.ProviderResult
import io.github.sebytzr16.stockwidget.core.recurring.RecurringHistoryProvider
import io.github.sebytzr16.stockwidget.core.recurring.calendar
import io.github.sebytzr16.stockwidget.core.recurring.occurrences
import io.github.sebytzr16.stockwidget.core.recurring.recordOccurrences
import io.github.sebytzr16.stockwidget.core.recurring.recordRecurringRun
import io.github.sebytzr16.stockwidget.data.recurring.RecurringExecution
import io.github.sebytzr16.stockwidget.data.recurring.RecurringRun
import io.github.sebytzr16.stockwidget.data.recurring.RecurringSave
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class RecurringExecutionTest {
    private val start = LocalDate.parse("2025-02-01")
    private val now = Instant.parse("2025-02-11T00:00:00Z").toEpochMilli()
    private val plan = RecurringPlan(
        id = "crypto", symbol = "BTC-USD", cadence = Cadence.Daily, startDate = start,
        endDate = start.plusDays(9), zone = ZoneOffset.UTC, expectedTime = LocalTime.NOON,
        amountCash = BigDecimal("50"), fundingCurrency = "USD", fractionalScale = 4,
        holidayPolicy = HolidayPolicy.SKIP,
        market = RecurringMarket("CCC", "CRYPTOCURRENCY", "USD", ZoneOffset.UTC),
    )

    @Test fun catchUpFetchesOnlyDueSymbolsAndTheNextRunMakesNoRequests() = runBlocking {
        val bars = occurrences(plan, start, start.plusDays(9), null).map { PricePoint(it.expectedAt, 20.0) }
        val provider = HistoryStub(ProviderResult.Success(bars))
        var ledger = Ledger(plans = listOf(
            plan,
            plan.copy(id = "paused", symbol = "ETH-USD", paused = true),
            plan.copy(id = "future", symbol = "SOL-USD", startDate = start.plusDays(20), endDate = null),
        ))
        val runner = RecurringExecution(provider, { null }) { _, rows ->
            ledger = ledger.recordOccurrences(rows)
            RecurringSave.SAVED
        }
        assertEquals(RecurringRun.FINISHED, runner.run(ledger, "USD", now))
        assertEquals(10, ledger.transactions.size)
        assertTrue(ledger.transactions.all { it.status == TransactionStatus.ESTIMATED })
        assertEquals(setOf(plan.symbol), provider.requestedSymbols.toSet())
        val snapshot = ledger
        provider.requestedSymbols.clear()
        assertEquals(RecurringRun.FINISHED, runner.run(ledger, "USD", now))
        assertEquals(snapshot, ledger)
        assertTrue(provider.requestedSymbols.isEmpty())
    }

    @Test fun stalePlanFinishesWithoutRetrying() = runBlocking {
        val bars = occurrences(plan, start, start.plusDays(9), null).map { PricePoint(it.expectedAt, 20.0) }
        val provider = HistoryStub(ProviderResult.Success(bars))
        val runner = RecurringExecution(provider, { null }) { _, _ -> RecurringSave.STALE }
        assertEquals(RecurringRun.FINISHED, runner.run(Ledger(plans = listOf(plan)), "USD", now))
    }

    @Test fun marketlessPlanPersistsTheResolvedMarketOnFirstRun() = runBlocking {
        val bars = occurrences(plan, start, start.plusDays(9), null).map { PricePoint(it.expectedAt, 20.0) }
        val provider = HistoryStub(ProviderResult.Success(bars))
        val resolved = requireNotNull(plan.market)
        val marketless = plan.copy(market = null)
        var ledger = Ledger(plans = listOf(marketless))
        val runner = RecurringExecution(provider, { resolved }) { stored, rows ->
            val updated = ledger.recordRecurringRun(stored, rows, now)
            if (updated == null) RecurringSave.STALE else {
                ledger = updated
                RecurringSave.SAVED
            }
        }
        assertEquals(RecurringRun.FINISHED, runner.run(ledger, "USD", now))
        assertEquals(resolved, ledger.plans.single().market)
        assertEquals(10, ledger.transactions.size)
        val snapshot = ledger
        assertEquals(RecurringRun.FINISHED, runner.run(ledger, "USD", now))
        assertEquals(snapshot, ledger)
    }

    @Test fun fallbackExchangeTimesComeFromTheLatestCachedQuote() = runBlocking {
        val stale = RecurringMarket("UNKNOWNX", "EQUITY", "USD", ZoneOffset.UTC, LocalTime.of(9, 0), LocalTime.of(13, 0))
        val fresh = stale.copy(currency = "CAD", close = LocalTime.of(17, 0))
        val equity = plan.copy(symbol = "ABC", market = stale, fundingCurrency = "CAD")
        val bars = occurrences(equity, start, start.plusDays(9), stale.calendar()).map { PricePoint(it.expectedAt, 20.0) }
        val provider = HistoryStub(ProviderResult.Success(bars))
        var ledger = Ledger(plans = listOf(equity))
        val runner = RecurringExecution(provider, { fresh }) { _, rows ->
            ledger = ledger.recordOccurrences(rows)
            RecurringSave.SAVED
        }
        assertEquals(RecurringRun.FINISHED, runner.run(ledger, "CAD", now))
        assertEquals(setOf("CAD"), ledger.transactions.map { it.currency }.toSet())
    }

    @Test fun fallbackExchangeTimesCanComeFromAFreshQuote() = runBlocking {
        val stale = RecurringMarket("UNKNOWNX", "EQUITY", "USD", ZoneOffset.UTC, LocalTime.of(9, 0), LocalTime.of(13, 0))
        val equity = plan.copy(symbol = "ABC", market = stale, fundingCurrency = "CAD")
        val day = start
        val quote = Quote(
            symbol = "ABC", currency = "CAD", exchange = "UNKNOWNX", type = "EQUITY", exchangeZone = "UTC",
            regular = Session(
                day.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
                day.atTime(17, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            ),
        )
        val bars = occurrences(equity, start, start.plusDays(9), stale.calendar()).map { PricePoint(it.expectedAt, 20.0) }
        val provider = HistoryStub(ProviderResult.Success(bars), ProviderResult.Success(quote))
        var ledger = Ledger(plans = listOf(equity))
        val runner = RecurringExecution(provider, { null }) { _, rows ->
            ledger = ledger.recordOccurrences(rows)
            RecurringSave.SAVED
        }
        assertEquals(RecurringRun.FINISHED, runner.run(ledger, "CAD", now))
        assertEquals(setOf("CAD"), ledger.transactions.map { it.currency }.toSet())
    }

    @Test fun rateLimitRetriesWithoutRecordingUnprocessedOccurrences() = runBlocking {
        val provider = HistoryStub(ProviderResult.Failure(ProviderError.RateLimited(60_000)))
        val runner = RecurringExecution(provider, { null }) { _, _ -> error("Rate limited rows cannot be recorded") }
        assertEquals(RecurringRun.RETRY, runner.run(Ledger(plans = listOf(plan)), "USD", now))
        assertEquals(listOf(plan.symbol), provider.requestedSymbols)
    }

    private class HistoryStub(
        private val result: ProviderResult<List<PricePoint>>,
        private val quoteResult: ProviderResult<Quote>? = null,
    ) : MarketDataProvider, RecurringHistoryProvider {
        val requestedSymbols = mutableListOf<String>()

        override suspend fun recurringIntraday(symbol: String, range: ChartRange): ProviderResult<List<PricePoint>> {
            requestedSymbols.add(symbol)
            return result
        }

        override suspend fun recurringDaily(symbol: String, from: Long, until: Long): ProviderResult<List<PricePoint>> =
            error("Daily close requires consent")

        override suspend fun quote(symbol: String, name: String?, previous: Quote?): ProviderResult<Quote> =
            quoteResult ?: error("Plans already have exchange metadata")

        override suspend fun history(symbol: String, range: ChartRange): ProviderResult<RangeSeries> =
            error("Recurring estimates require raw bars")

        override suspend fun search(query: String): ProviderResult<List<SearchResult>> = error("Unexpected search")

        override suspend fun news(symbol: String, includeRss: Boolean): ProviderResult<List<NewsItem>> = error("Unexpected news request")
    }
}
