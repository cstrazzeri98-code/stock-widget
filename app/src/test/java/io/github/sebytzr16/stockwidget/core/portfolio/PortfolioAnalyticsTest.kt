package io.github.sebytzr16.stockwidget.core.portfolio

import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.fundamentals.Fundamentals
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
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
        assertEquals(0.12, history.performance.twr!!.toDouble(), 1e-12)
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
    fun historyLeavesTheDayUnknownWhenOneHoldingHasNoClose() {
        val day = { d: Int -> LocalDate.of(2026, 4, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val transactions = listOf(
            buy("1", "AAPL", "10", "100", "USD", day(1)),
            buy("2", "SAP", "5", "100", "EUR", day(1)),
        )
        val closes = mapOf("AAPL" to listOf(PricePoint(day(1), 100.0), PricePoint(day(2), 110.0)))
        val history = PortfolioAnalytics.history(
            transactions, closes, mapOf("AAPL" to Quote("AAPL", price = 110.0, currency = "USD")),
            mapOf("EURUSD" to 1.1), "USD",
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
            emptyMap(), mapOf("USDCAD" to 1.25), "CAD", start, end, chartCurrency = mapOf("AAPL" to "USD"),
        )

        assertEquals(0, BigDecimal("1250").compareTo(history.points.last().contributions))
        assertEquals(0, BigDecimal("0.05").compareTo(history.performance.twr))
        assertEquals(0.05, history.performance.xirr!!, 1e-10)
    }
}
