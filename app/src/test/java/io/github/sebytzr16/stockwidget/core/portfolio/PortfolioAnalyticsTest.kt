package io.github.sebytzr16.stockwidget.core.portfolio

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Session
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.ledger.HoldingInput
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.adjustPosition
import io.github.sebytzr16.stockwidget.core.tools.SplitEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

class PortfolioAnalyticsTest {

    private fun buy(
        id: String,
        symbol: String,
        quantity: String,
        price: String,
        currency: String,
        time: Long = 0L,
        fees: String = "0",
    ) = Transaction(
        id = id,
        symbol = symbol,
        type = TransactionType.BUY,
        tradeTime = time,
        quantity = BigDecimal(quantity),
        unitPrice = BigDecimal(price),
        currency = currency,
        fees = BigDecimal(fees),
    )

    @Test
    fun summaryFlagsMissingFxAndKeepsKnownTotalsPartial() {
        val transactions = listOf(
            buy("1", "AAPL", "10", "100", "USD"),
            buy("2", "SAP", "5", "100", "EUR"),
        )
        val quotes = mapOf(
            "AAPL" to Quote("AAPL", price = 120.0, previousClose = 118.0, currency = "USD", type = "EQUITY"),
            "SAP" to Quote("SAP", price = 110.0, previousClose = 108.0, currency = "EUR", type = "EQUITY"),
        )
        val summary = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "EUR")

        assertEquals(0, summary.marketValue?.compareTo(BigDecimal("550")))
        assertEquals(0, summary.invested?.compareTo(BigDecimal("500")))
        assertTrue(summary.missingFx.contains("AAPL"))
        assertTrue(summary.missingPrices.isEmpty())
        assertFalse(summary.complete)
        assertEquals(2, summary.holdings.size)
        val sap = summary.holdings.single { it.symbol == "SAP" }
        assertEquals(0, sap.averageCost?.compareTo(BigDecimal("100")))
        assertNull(summary.holdings.single { it.symbol == "AAPL" }.marketValue)
        assertEquals(0, summary.dailyChange?.compareTo(BigDecimal("10")))
        assertFalse(summary.dailyChangeComplete)
    }

    @Test
    fun summaryLeavesMarketValueNullWhenEveryPriceIsMissing() {
        val summary = PortfolioAnalytics.summary(
            listOf(buy("1", "AAPL", "10", "100", "USD")), emptyMap(), emptyMap(), "USD",
        )

        assertNull(summary.marketValue)
        assertEquals(0, summary.invested?.compareTo(BigDecimal("1000")))
        assertNull(summary.unrealizedGain)
        assertTrue(summary.missingPrices.contains("AAPL"))
        assertFalse(summary.complete)
    }

    @Test
    fun unrealizedIsUnknownWhenOnePricedHoldingHidesAnotherUnpricedOne() {
        val transactions = listOf(
            buy("1", "AAPL", "10", "100", "USD"),
            buy("2", "SAP", "5", "100", "EUR"),
        )
        val quotes = mapOf(
            "SAP" to Quote("SAP", price = 110.0, previousClose = 108.0, currency = "EUR", type = "EQUITY"),
        )
        val summary = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "EUR")

        // AAPL's cost is known but its value is not: the total must not become cost - priced value.
        assertEquals(0, summary.marketValue?.compareTo(BigDecimal("550")))
        assertNull(summary.unrealizedGain)
        assertNull(summary.holdings.single { it.symbol == "AAPL" }.unrealized)
        assertTrue(summary.missingPrices.contains("AAPL"))
        assertFalse(summary.complete)
    }

    @Test
    fun onlyStandaloneFeesAreAdditionalExpenses() {
        val transactions = listOf(
            buy("1", "AAPL", "10", "100", "USD", fees = "5"),
            Transaction(
                id = "2", symbol = "AAPL", type = TransactionType.FEE, tradeTime = 1L,
                unitPrice = BigDecimal("7"), currency = "USD",
            ),
        )
        val quotes = mapOf("AAPL" to Quote("AAPL", price = 110.0, previousClose = 100.0, currency = "USD"))
        val summary = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD")

        // Cost basis already holds the 5.00 buy fee: 1100 value - 1005 cost.
        assertEquals(0, summary.unrealizedGain?.compareTo(BigDecimal("95")))
        assertEquals(0, summary.invested?.compareTo(BigDecimal("1005")))
        assertEquals(0, summary.fees?.compareTo(BigDecimal("7")))
        assertTrue(summary.flowsComplete)
        // The trade fee must not be subtracted a second time; only the standalone 7.00 is.
        assertEquals(0, PortfolioAnalytics.totalReturn(summary)?.compareTo(BigDecimal("88")))
    }

    @Test
    fun totalReturnCountsTradeFeesOnlyInsideTheCostBasis() {
        val transactions = listOf(buy("1", "AAPL", "10", "100", "USD", fees = "5"))
        val quotes = mapOf("AAPL" to Quote("AAPL", price = 110.0, previousClose = 100.0, currency = "USD"))
        val summary = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD")

        assertEquals(0, summary.fees?.compareTo(BigDecimal.ZERO))
        assertEquals(0, PortfolioAnalytics.totalReturn(summary)?.compareTo(BigDecimal("95")))
    }

    @Test
    fun flowsWithUnknownCurrencyAreNullInsteadOfZero() {
        val transactions = listOf(
            buy("1", "SAP", "5", "100", "EUR"),
            Transaction(
                id = "2", symbol = "SAP", type = TransactionType.SELL, tradeTime = 10L,
                quantity = BigDecimal("1"), unitPrice = BigDecimal("120"), currency = "EUR",
            ),
        )
        val quotes = mapOf("SAP" to Quote("SAP", price = 110.0, previousClose = 108.0, currency = "EUR"))
        val summary = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "USD")

        assertNull(summary.realizedGain)
        assertNull(summary.dividends)
        assertNull(summary.fees)
        assertFalse(summary.flowsComplete)
        assertTrue(summary.missingFx.isNotEmpty())
    }

    @Test
    fun allocationGroupsSmallSlicesAndKeepsUnknownSeparate() {
        fun holding(symbol: String, value: String, type: String) = HoldingAnalytics(
            symbol = symbol,
            currency = "USD",
            quantity = BigDecimal.ONE,
            averageCost = BigDecimal.ONE,
            price = BigDecimal(value),
            marketValue = BigDecimal(value),
            costBasis = BigDecimal.ONE,
            unrealized = null,
            dayChange = null,
            allocationPercent = null,
            containsEstimates = false,
            hasInconsistency = false,
            assetType = type,
            exchange = "NASDAQ",
        )
        val holdings = listOf(
            holding("BIG", "900", "EQUITY"),
            holding("EDGE", "30", "MUTUALFUND"),
            holding("SMALL1", "11", "ETF"),
            holding("SMALL2", "9", "ETF"),
            holding("ODD", "50", ""),
        )
        val result = PortfolioAnalytics.allocation(holdings, AllocationDimension.ASSET_TYPE)

        assertEquals(0, result.total?.compareTo(BigDecimal("1000")))
        val other = result.slices.single { it.key == PortfolioAnalytics.OTHER_KEY }
        assertEquals(listOf("SMALL1", "SMALL2"), other.symbols)
        assertEquals(0, other.value.compareTo(BigDecimal("20")))
        val unknown = result.slices.single { it.key == PortfolioAnalytics.UNKNOWN_KEY }
        assertEquals(listOf("ODD"), unknown.symbols)
        assertEquals(listOf("BIG"), result.slices.first().symbols)
        assertEquals(result.slices.size, result.slices.map { it.colorIndex }.toSet().size)
        assertTrue(result.slices.indexOf(other) < result.slices.indexOf(unknown))
    }

    @Test
    fun cachedCompanyProfilesAndEtfWeightsFeedSectorAndCountryAllocation() {
        val trades = listOf("AAPL", "FUND", "ETF").map { buy(it, it, "1", "100", "USD") }
        val quotes = trades.associate { it.symbol to Quote(it.symbol, price = 100.0, currency = "USD") }
        val cache = mapOf(
            "AAPL" to Fundamentals("AAPL", 1, company = Fundamentals.Company(sector = "Technology", country = "United States")),
            "FUND" to Fundamentals("FUND", 1, etf = Fundamentals.Etf(
                sectorWeights = listOf(Fundamentals.SectorWeight("technology", 1.0)),
                stockWeight = 0.8,
            )),
        )
        val summary = PortfolioAnalytics.summary(trades, quotes, emptyMap(), "USD", cache)
        val sectors = PortfolioAnalytics.allocation(summary.holdings, AllocationDimension.SECTOR)
        assertEquals(0, sectors.slices.single { it.key == "Technology" }.value.compareTo(BigDecimal("180")))
        assertEquals(0, sectors.slices.single { it.key == PortfolioAnalytics.UNKNOWN_KEY }.value.compareTo(BigDecimal("120")))
        val countries = PortfolioAnalytics.allocation(summary.holdings, AllocationDimension.COUNTRY)
        assertEquals(listOf("AAPL"), countries.slices.single { it.key == "United States" }.symbols)
        assertEquals(setOf("FUND", "ETF"), countries.unknownSymbols.toSet())
    }

    @Test
    fun historyCarriesTheLastCloseForward() {
        val day = { d: Int -> LocalDate.of(2026, 1, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val transactions = listOf(buy("1", "AAPL", "10", "100", "USD", day(1)))
        val closes = mapOf(
            "AAPL" to listOf(PricePoint(day(1), 100.0), PricePoint(day(3), 110.0)),
        )
        val quotes = mapOf("AAPL" to Quote("AAPL", price = 110.0, currency = "USD", type = "EQUITY"))
        val history = PortfolioAnalytics.history(
            transactions, closes, quotes, emptyMap(), "USD",
            LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 3),
        )

        assertEquals(3, history.points.size)
        assertFalse(history.partial)
        assertEquals(0, history.points[0].marketValue?.compareTo(BigDecimal("1000")))
        assertEquals(0, history.points[1].marketValue?.compareTo(BigDecimal("1000")))
        assertEquals(0, history.points[2].marketValue?.compareTo(BigDecimal("1100")))
        history.points.forEach { point ->
            assertEquals(0, point.contributions?.compareTo(BigDecimal("1000")))
            assertTrue(point.complete)
        }
    }

    @Test
    fun performanceUsesDailyTradesDividendsAndFeesBeforeChartSampling() {
        val start = LocalDate.of(2026, 1, 1)
        fun time(day: Long) = start.plusDays(day).toEpochDay() * 86_400_000
        val trades = listOf(
            buy("1", "AAPL", "10", "10", "USD", time(1)),
            buy("2", "AAPL", "10", "11", "USD", time(2)),
            Transaction("3", "AAPL", TransactionType.DIVIDEND, time(3), unitPrice = BigDecimal("5"), currency = "USD"),
            Transaction("4", "AAPL", TransactionType.FEE, time(3), fees = BigDecimal.ONE, currency = "USD"),
        )
        val quotes = mapOf("AAPL" to Quote("AAPL", price = 11.0, currency = "USD"))
        val closes = mapOf("AAPL" to listOf(PricePoint(time(1), 10.0), PricePoint(time(2), 11.0)))
        val history = PortfolioAnalytics.history(
            trades, closes, quotes, emptyMap(), "USD", start, start.plusDays(4), maxPoints = 3,
        )
        assertEquals(3, history.points.size)
        assertEquals(224.0 / 210.0 - 1.0, history.performance.twr!!.toDouble(), 1e-12)
        assertNotNull(history.performance.xirr)
    }

    @Test
    fun reversingACorrectionRestoresTheOriginalBuyAndItsCashFlow() {
        val trade = buy("1", "AAPL", "1", "100", "USD")
        val reversal = Transaction("2", "AAPL", TransactionType.CORRECTION, 1L, reversedId = "1")
        val restored = Transaction("3", "AAPL", TransactionType.CORRECTION, 2L, reversedId = "2")
        val transactions = listOf(trade, reversal, restored)
        val summary = PortfolioAnalytics.summary(transactions, emptyMap(), emptyMap(), "USD")
        assertEquals(0, BigDecimal("100").compareTo(summary.netContributions))
        assertEquals(BigDecimal.ONE, summary.holdings.single().quantity)

        val start = LocalDate.ofEpochDay(0)
        val history = PortfolioAnalytics.history(
            transactions, mapOf("AAPL" to listOf(PricePoint(0L, 100.0), PricePoint(365 * 86_400_000L, 110.0))),
            emptyMap(), emptyMap(), "USD", start, start.plusDays(365), chartCurrency = mapOf("AAPL" to "USD"),
        )
        assertEquals(0, BigDecimal("100").compareTo(history.points.last().contributions))
        assertEquals(0, BigDecimal("0.10").compareTo(history.performance.twr))
        assertEquals(0.10, history.performance.xirr!!, 1e-10)
    }

    @Test
    fun historyMarksDaysWithoutAnyPricePartial() {
        val day = LocalDate.of(2026, 2, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val transactions = listOf(buy("1", "AAPL", "2", "50", "USD", day))
        val history = PortfolioAnalytics.history(
            transactions, emptyMap(), mapOf("AAPL" to Quote("AAPL", price = 60.0, currency = "USD")),
            emptyMap(), "USD", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 2),
        )

        assertTrue(history.partial)
        assertNull(history.points.first().marketValue)
        assertNotNull(history.points.first().contributions)
        assertFalse(history.timeWeighted)
    }

    @Test
    fun historyUsesTheChartCurrencyForMinorUnitBars() {
        val day = { d: Int -> LocalDate.of(2026, 3, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val transactions = listOf(buy("1", "VOD.L", "10", "1", "GBP", day(1)))
        // Yahoo returns LSE bars in pence; there is no live quote to borrow the currency from.
        val closes = mapOf("VOD.L" to listOf(PricePoint(day(1), 100.0), PricePoint(day(2), 110.0)))
        val history = PortfolioAnalytics.history(
            transactions, closes, emptyMap(), emptyMap(), "GBP",
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 2),
            chartCurrency = mapOf("VOD.L" to "GBp"),
        )

        assertFalse(history.partial)
        assertEquals(0, history.points[0].marketValue?.compareTo(BigDecimal("10")))
        assertEquals(0, history.points[1].marketValue?.compareTo(BigDecimal("11")))
    }

    @Test
    fun reverseSplitDoesNotCreateAnEarlyMarketValueSpike() {
        val start = LocalDate.of(2026, 9, 1)
        fun time(days: Long) = start.plusDays(days).toEpochDay() * 86_400_000
        val transactions = listOf(
            buy("1", "FUND.TO", "100", "9", "CAD", time(0)),
            Transaction("2", "FUND.TO", TransactionType.SPLIT, time(1), quantity = BigDecimal("0.1")),
        )
        val history = PortfolioAnalytics.history(
            transactions,
            mapOf("FUND.TO" to listOf(PricePoint(time(0), 90.0), PricePoint(time(1), 94.0))),
            emptyMap(), emptyMap(), "CAD", start, start.plusDays(1),
            chartCurrency = mapOf("FUND.TO" to "CAD"),
            chartSplits = mapOf("FUND.TO" to listOf(
                SplitEvent("FUND.TO", time(1), BigDecimal.ONE, BigDecimal.TEN),
            )),
        )
        assertEquals(listOf(900.0, 940.0), history.points.map { it.marketValue?.toDouble() })
        val quotes = mapOf("FUND.TO" to Quote("FUND.TO", price = 94.0, currency = "CAD"))
        val dashboard = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "CAD")
        assertEquals(0, history.points.last().marketValue!!.compareTo(dashboard.marketValue))
        assertEquals(40.0 / 900.0, history.performance.twr!!.toDouble(), 1e-12)
        assertNotNull(history.performance.xirr)
    }

    @Test
    fun historyReconcilesARoundedOneForThreeSplit() {
        val start = LocalDate.of(2026, 9, 1)
        val opening = start.toEpochDay() * 86_400_000L
        val closing = opening + 86_400_000L
        val symbol = "FUND.TO"
        val history = PortfolioAnalytics.history(
            listOf(
                buy("1", symbol, "30", "10", "CAD", opening),
                Transaction("2", symbol, TransactionType.SPLIT, closing, quantity = BigDecimal("0.33333333")),
            ),
            mapOf(symbol to listOf(PricePoint(opening, 30.0), PricePoint(closing, 32.0))),
            emptyMap(), emptyMap(), "CAD", start, start.plusDays(1),
            chartCurrency = mapOf(symbol to "CAD"),
            chartSplits = mapOf(symbol to listOf(SplitEvent(symbol, closing, BigDecimal.ONE, BigDecimal("3")))),
        )
        assertFalse(history.partial)
        assertEquals(300.0, history.points.first().marketValue!!.toDouble(), 1e-10)
        assertEquals(320.0, history.points.last().marketValue!!.toDouble(), 0.00001)
        assertNotNull(history.performance.twr)
    }

    @Test
    fun missingOrDelayedSplitRowsLeaveUnreconciledValuesUnknown() {
        val start = LocalDate.of(2026, 9, 1)
        fun time(days: Long) = start.plusDays(days).toEpochDay() * 86_400_000
        val symbol = "FUND.TO"
        val split = SplitEvent(symbol, time(1), BigDecimal.ONE, BigDecimal.TEN)
        val bars = listOf(90.0, 92.0, 94.0).mapIndexed { day, price -> PricePoint(time(day.toLong()), price) }
        fun history(trades: List<Transaction>, from: LocalDate = start) = PortfolioAnalytics.history(
            trades, mapOf(symbol to bars), emptyMap(), emptyMap(), "CAD", from, start.plusDays(2),
            chartCurrency = mapOf(symbol to "CAD"), chartSplits = mapOf(symbol to listOf(split)),
        )

        val opening = buy("1", symbol, "10", "9", "CAD", time(0))
        assertEquals(listOf(90.0, null, null), history(listOf(opening)).points.map { it.marketValue?.toDouble() })
        assertNull(history(listOf(opening), start.plusDays(2)).points.single().marketValue)

        val splitRow = Transaction("2", symbol, TransactionType.SPLIT, time(2), quantity = BigDecimal("0.1"))
        val adjustment = Ledger(transactions = listOf(opening))
            .adjustPosition(symbol, HoldingInput(BigDecimal.ONE, BigDecimal("90"), "CAD"), time(2))
            .transactions.last()
        for (row in listOf(splitRow, adjustment)) {
            val delayed = history(listOf(opening, row))
            assertEquals(listOf(90.0, null, 94.0), delayed.points.map { it.marketValue?.toDouble() })
            assertEquals(4.0 / 90.0, delayed.performance.twr!!.toDouble(), 1e-12)
        }
    }

    @Test
    fun fourImportedHoldingsComputeReturnsAfterTheFirstCompleteValuation() {
        val start = LocalDate.of(2026, 9, 1)
        fun time(days: Long) = start.plusDays(days).toEpochDay() * 86_400_000
        val symbols = listOf("AAA.TO", "BBB.TO", "CCC.TO", "DDD.TO")
        val transactions = symbols.map {
            buy(it, it, "1", "225", "CAD", time(0)).copy(source = TransactionSource.IMPORTED)
        } + buy("extra", symbols.first(), "1", "240", "CAD", time(30))
        val closes = symbols.associateWith { symbol ->
            listOf(PricePoint(time(if (symbol == symbols.last()) 1 else 0), 225.0), PricePoint(time(91), 235.0))
        }
        val history = PortfolioAnalytics.history(
            transactions, closes, emptyMap(), emptyMap(), "CAD", start, start.plusDays(91),
            chartCurrency = symbols.associateWith { "CAD" },
        )
        assertNull(history.points.first().marketValue)
        assertEquals(900.0, history.points.first().contributions!!.toDouble(), 0.0)
        assertTrue(history.performance.shortened)
        assertNotNull(history.performance.twr)
        assertNotNull(history.performance.xirr)
    }

    @Test
    fun fourHoldingsAddedInTheEditorStartReturnsAtTheLastAdjustmentClose() {
        val start = LocalDate.of(2026, 9, 1)
        fun time(day: Long) = start.plusDays(day).toEpochDay() * 86_400_000
        val symbols = listOf("AAA.TO", "BBB.TO", "CCC.TO", "DDD.TO")
        var ledger = Ledger()
        for ((index, symbol) in symbols.withIndex()) {
            ledger = ledger.adjustPosition(
                symbol, HoldingInput(BigDecimal.ONE, BigDecimal("225"), "CAD"), time(index.toLong()),
            )
        }
        val closes = symbols.associateWith { listOf(PricePoint(time(0), 225.0), PricePoint(time(33), 235.0)) }
        val history = PortfolioAnalytics.history(
            ledger.transactions, closes, emptyMap(), emptyMap(), "CAD", start, start.plusDays(33),
            chartCurrency = symbols.associateWith { "CAD" },
        )
        assertEquals(start.plusDays(3), history.performance.from)
        assertEquals(start.plusDays(33), history.performance.to)
        assertTrue(history.performance.shortened)
        assertEquals(940.0 / 900.0 - 1.0, history.performance.twr!!.toDouble(), 1e-12)
        assertNotNull(history.performance.xirr)
    }

    @Test
    fun newestQuoteUsesItsOwnCurrencyAndReconcilesWithTheDashboard() {
        val today = LocalDate.of(2026, 9, 2)
        val yesterday = today.minusDays(1).toEpochDay() * 86_400_000
        val transactions = listOf(buy("1", "VOD.L", "10", "1", "GBP", yesterday))
        val quotes = mapOf("VOD.L" to Quote("VOD.L", price = 110.0, currency = "GBp", marketTime = yesterday + 86_400_000))
        val history = PortfolioAnalytics.history(
            transactions, mapOf("VOD.L" to listOf(PricePoint(yesterday, 1.0))), quotes,
            emptyMap(), "GBP", today.minusDays(1), today, chartCurrency = mapOf("VOD.L" to "GBP"),
        )
        val dashboardValue = PortfolioAnalytics.summary(transactions, quotes, emptyMap(), "GBP").marketValue
        assertEquals(0, history.points.last().marketValue!!.compareTo(dashboardValue))
        assertEquals(11.0, dashboardValue!!.toDouble(), 0.0)
    }

    @Test
    fun cachedIntradayQuoteDoesNotReplaceTheCompletedClose() {
        val start = LocalDate.of(2026, 9, 1)
        val yesterday = start.toEpochDay() * 86_400_000
        val today = yesterday + 86_400_000
        val session = Session(today + 48_600_000, today + 72_000_000)
        val quote = Quote("ABC", price = 98.0, currency = "USD", marketTime = today + 54_000_000, regular = session)
        fun history(now: Long) = PortfolioAnalytics.history(
            listOf(buy("1", "ABC", "1", "100", "USD", yesterday)),
            mapOf("ABC" to listOf(PricePoint(yesterday, 100.0), PricePoint(session.start, 110.0))),
            mapOf("ABC" to quote), emptyMap(), "USD", start, start.plusDays(1), now = now,
        )
        assertEquals(110.0, history(session.end).points.last().marketValue!!.toDouble(), 0.0)
        assertEquals(98.0, history(quote.marketTime).points.last().marketValue!!.toDouble(), 0.0)
    }

    @Test
    fun closingQuoteReplacesAProvisionalDailyBar() {
        val start = LocalDate.of(2026, 9, 1)
        val yesterday = start.toEpochDay() * 86_400_000L
        val today = yesterday + 86_400_000L
        val session = Session(today + 48_600_000L, today + 72_000_000L)
        val sampledAt = session.start + 3_600_000L
        val closing = Quote("ABC", price = 110.0, currency = "USD", marketTime = session.end, regular = session)
        fun history(quote: Quote) = PortfolioAnalytics.history(
            listOf(buy("1", "ABC", "1", "100", "USD", yesterday)),
            mapOf("ABC" to listOf(PricePoint(yesterday, 100.0), PricePoint(session.start, 104.0))),
            mapOf("ABC" to quote), emptyMap(), "USD", start, start.plusDays(1), now = session.end,
            provisionalLastBars = mapOf("ABC" to sampledAt),
        )
        assertEquals(110.0, history(closing).points.last().marketValue!!.toDouble(), 0.0)
        assertEquals(104.0, history(closing.copy(marketTime = sampledAt - 1)).points.last().marketValue!!.toDouble(), 0.0)
    }

    @Test
    fun oldMigratedOpeningBalanceUsesMinorQuoteUnitsButABlankImportStaysUnknown() {
        val legacy = """
            {"version":1,"transactions":[{"id":"mig-VOD.L","symbol":"VOD.L","type":"OPENING_BALANCE",
            "tradeTime":0,"quantity":"10","unitPrice":"100","currency":"","fees":"0",
            "source":"MIGRATED","status":"CONFIRMED"}]}
        """.trimIndent()
        val trade = LedgerCodec.decode(legacy).transactions.single()
        val start = LocalDate.ofEpochDay(0)
        fun history(row: Transaction) = PortfolioAnalytics.history(
            listOf(row), mapOf("VOD.L" to listOf(PricePoint(0, 100.0))), emptyMap(),
            mapOf("GBP" to listOf(PricePoint(0, 1.5))), "CAD", start, start,
            chartCurrency = mapOf("VOD.L" to "GBp"),
        )
        val migrated = history(trade).points.single()
        assertTrue(migrated.complete)
        assertEquals(15.0, migrated.contributions!!.toDouble(), 0.0)
        val imported = history(trade.copy(source = TransactionSource.IMPORTED)).points.single()
        assertFalse(imported.complete)
        assertNull(imported.netInvestmentCash)
    }

    @Test
    fun liveEndpointUsesDashboardFxWhileCompletedPointsUseDatedFx() {
        val yesterday = LocalDate.of(2026, 9, 1)
        val today = yesterday.plusDays(1)
        val opening = yesterday.toEpochDay() * 86_400_000L
        val current = today.toEpochDay() * 86_400_000L
        val trades = listOf(buy("1", "ABC", "1", "100", "USD", opening))
        val quotes = mapOf("ABC" to Quote("ABC", price = 110.0, currency = "USD", marketTime = current))
        val liveFx = mapOf("USDCAD" to 1.5)
        val dashboard = PortfolioAnalytics.summary(trades, quotes, liveFx, "CAD")
        for (dailyFx in listOf(emptyMap(), mapOf("USD" to listOf(PricePoint(opening, 1.25))))) {
            val history = PortfolioAnalytics.history(
                trades, mapOf("ABC" to listOf(PricePoint(opening, 100.0))), quotes, dailyFx,
                "CAD", yesterday, today, now = current, liveFx = liveFx,
            )
            assertEquals(if (dailyFx.isEmpty()) null else 125.0, history.points.first().marketValue?.toDouble())
            assertEquals(0, history.points.last().marketValue!!.compareTo(dashboard.marketValue))
        }
    }

    @Test
    fun historicalCurrencyReturnsAndFlowsUseDatedRates() {
        val start = LocalDate.of(2025, 1, 1)
        val end = start.plusDays(365)
        val opening = start.toEpochDay() * 86_400_000
        val closing = end.toEpochDay() * 86_400_000
        val buy = buy("1", "ABC", "1", "100", "USD", opening)
        val fx = mapOf("USD" to listOf(PricePoint(opening, 1.25), PricePoint(closing, 1.5)))
        fun history(trades: List<Transaction>) = PortfolioAnalytics.history(
            trades, mapOf("ABC" to listOf(PricePoint(opening, 100.0))), emptyMap(), fx,
            "CAD", start, end, chartCurrency = mapOf("ABC" to "USD"),
        )
        val flatHolding = history(listOf(buy))
        assertEquals(125.0, flatHolding.points.first().marketValue!!.toDouble(), 0.0)
        assertEquals(150.0, flatHolding.points.last().marketValue!!.toDouble(), 0.0)
        assertEquals(0.2, flatHolding.performance.twr!!.toDouble(), 1e-12)
        assertEquals(0.2, flatHolding.performance.xirr!!, 1e-12)
        assertEquals(125.0, flatHolding.points.last().contributions!!.toDouble(), 0.0)
        val nextBuy = buy.copy(id = "2", tradeTime = closing, fxRate = BigDecimal("1.4"))
        assertEquals(265.0, history(listOf(buy, nextBuy)).points.last().contributions!!.toDouble(), 0.0)
    }

    @Test
    fun historyLeavesTheDayUnknownWhenOneHoldingHasNoClose() {
        val day = { d: Int -> LocalDate.of(2026, 4, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val transactions = listOf(
            buy("1", "AAPL", "10", "100", "USD", day(1)),
            buy("2", "SAP", "5", "100", "EUR", day(1)),
        )
        val closes = mapOf("AAPL" to listOf(PricePoint(day(1), 100.0), PricePoint(day(2), 110.0)))
        val history = PortfolioAnalytics.history(
            transactions, closes, mapOf("AAPL" to Quote("AAPL", price = 110.0, currency = "USD")),
            mapOf("EUR" to listOf(PricePoint(day(1), 1.1))), "USD",
            LocalDate.of(2026, 4, 2), LocalDate.of(2026, 4, 2),
        )

        // A sum over priced holdings only would draw a fake dip; the day is unknown instead.
        assertTrue(history.partial)
        assertNull(history.points.single().marketValue)
        assertFalse(history.points.single().complete)
    }

    @Test
    fun dripBuyDoesNotCountAsANewContribution() {
        val transactions = listOf(
            buy("1", "AAPL", "10", "100", "USD"),
            buy("2", "AAPL", "0.5", "100", "USD").copy(source = TransactionSource.DRIP),
        )
        val summary = PortfolioAnalytics.summary(transactions, emptyMap(), emptyMap(), "USD")

        // The manual $1000 is the only external contribution; the DRIP buy came from a dividend.
        assertEquals(0, summary.netContributions!!.compareTo(BigDecimal("1000")))
    }

    @Test
    fun performanceCountsAReinvestedDividendOnce() {
        val start = LocalDate.of(2025, 1, 1)
        val end = start.plusDays(365)
        val opening = start.toEpochDay() * 86_400_000L
        val closing = end.toEpochDay() * 86_400_000L
        val trades = listOf(
            buy("1", "AAPL", "10", "100", "USD", opening),
            Transaction(
                "2", "AAPL", TransactionType.DIVIDEND, closing,
                unitPrice = BigDecimal("50"), currency = "USD", fxRate = BigDecimal("1.2"),
            ),
            buy("3", "AAPL", "0.5", "100", "USD", closing).copy(source = TransactionSource.DRIP, linkedId = "2"),
        )
        val history = PortfolioAnalytics.history(
            trades, mapOf("AAPL" to listOf(PricePoint(opening, 100.0))),
            emptyMap(), mapOf("USD" to listOf(PricePoint(opening, 1.25))), "CAD", start, end,
            chartCurrency = mapOf("AAPL" to "USD"),
        )

        assertEquals(0, BigDecimal("1250").compareTo(history.points.last().contributions))
        assertEquals(0, BigDecimal("0.05").compareTo(history.performance.twr))
        assertEquals(0.05, history.performance.xirr!!, 1e-10)
    }
}
