package io.github.sebytzr16.stockwidget.core.fundamentals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixtures in `src/test/resources/fundamentals` are live `v10/finance/quoteSummary` responses
 * captured with the cookie + crumb handshake (see the README there). They are frozen, so these
 * assertions pin the real field names Yahoo uses today rather than a hand-written guess.
 */
class QuoteSummaryParserTest {

    private val now = 1_800_000_000_000L

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/fundamentals/$name.json")).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun parse(name: String, symbol: String = name.uppercase()): Fundamentals =
        requireNotNull(QuoteSummaryParser.parse(fixture(name), symbol, now))

    @Test
    fun equityParsesEverySectionAndKeepsFormattingOutOfTheData() {
        val f = parse("aapl", "AAPL")
        assertEquals("AAPL", f.symbol)
        assertEquals(now, f.fetchedAt)
        assertEquals("USD", f.currency)
        assertEquals("USD", f.financialCurrency)
        assertEquals("EQUITY", f.type)

        val stats = f.stats!!
        assertEquals(5_210_368_901_120.0, stats.marketCap!!, 1.0)
        assertEquals(5_248_125_501_440.0, stats.enterpriseValue!!, 1.0)
        assertEquals(22_683_910L, stats.volume)
        assertEquals(43_833_079L, stats.averageVolume3m)
        assertEquals(14_532_182_000L, stats.sharesOutstanding)
        assertEquals(14_507_477_291L, stats.floatShares)
        assertEquals(1.089, stats.beta!!, 1e-9)
        assertEquals(143_471_087L, stats.sharesShort)
        assertEquals(3.04, stats.shortRatio!!, 1e-9)
        assertEquals(360.83, stats.week52High!!, 1e-9)
        assertEquals(243.42, stats.week52Low!!, 1e-9)

        val company = f.company!!
        assertEquals("Technology", company.sector)
        assertEquals("United States", company.country)
        assertEquals("Consumer Electronics", company.industry)
        assertEquals("https://www.apple.com", company.website)
        assertEquals(167_000L, company.employees)
        assertTrue(company.description!!.startsWith("Apple Inc."))

        val financials = f.financials!!
        assertEquals(478_833_999_872.0, financials.revenue!!, 1.0)
        assertEquals(132_175_003_648.0, financials.earnings!!, 1.0)
        assertEquals(233_602_007_040.0, financials.grossProfit!!, 1.0)
        assertEquals(171_486_003_200.0, financials.ebitda!!, 1.0)
        assertEquals(8.98, financials.epsTrailing!!, 1e-9)
        assertEquals(10.57273, financials.epsForward!!, 1e-9)
        assertEquals(39.926506, financials.peTrailing!!, 1e-9)
        assertEquals(33.91177, financials.peForward!!, 1e-9)
        assertEquals(0.48786, financials.grossMargin!!, 1e-9)
        assertEquals(0.33009997, financials.operatingMargin!!, 1e-9)
        assertEquals(0.27604, financials.netMargin!!, 1e-9)
        assertEquals(56_722_001_920.0, financials.totalCash!!, 1.0)
        assertEquals(94_478_999_552.0, financials.totalDebt!!, 1.0)
        assertEquals(105_658_376_192.0, financials.freeCashFlow!!, 1.0)
        assertEquals(0.117, financials.revenueGrowth!!, 1e-9)
        assertEquals(0.141, financials.earningsGrowth!!, 1e-9)
        // The earliest upcoming report from earningsChart and calendarEvents.
        assertEquals(1_801_170_000_000L, financials.nextEarningsDate)
        assertEquals(4, financials.annual.size)
        assertEquals("2023", financials.annual.first().label)
        assertEquals(383_285_000_000.0, financials.annual.first().revenue!!, 1.0)
        assertEquals(4, financials.quarterly.size)
        assertEquals("4Q2025", financials.quarterly.first().label)
        assertEquals(143_756_000_000.0, financials.quarterly.first().revenue!!, 1.0)

        val dividends = f.dividends!!
        assertEquals(0.003, dividends.yield!!, 1e-9)
        assertEquals(1.08, dividends.rate!!, 1e-9)
        assertEquals(0.27, dividends.lastPayment!!, 1e-9)
        assertEquals(DividendFrequency.QUARTERLY, dividends.frequency)
        assertEquals(1_794_441_600_000L, dividends.exDate)
        assertEquals(1_794_787_200_000L, dividends.payDate)
        assertEquals(0.118, dividends.payoutRatio!!, 1e-9)

        val analysts = f.analysts!!
        assertEquals(2.17778, analysts.recommendationMean!!, 1e-9)
        assertEquals("buy", analysts.recommendationKey)
        assertEquals(39, analysts.count!!)
        assertEquals(250.0, analysts.targetLow!!, 1e-9)
        assertEquals(345.6313, analysts.targetMean!!, 1e-9)
        assertEquals(425.0, analysts.targetHigh!!, 1e-9)
        assertEquals(6, analysts.strongBuy!!)
        assertEquals(20, analysts.buy!!)
        assertEquals(13, analysts.hold!!)
        assertEquals(3, analysts.sell!!)
        assertEquals(3, analysts.strongSell!!)

        val ownership = f.ownership!!
        assertEquals(0.01686, ownership.insiders!!, 1e-9)
        assertEquals(0.66498, ownership.institutions!!, 1e-9)

        // Yahoo relays the filers as filerName / filerRelation / transactionText; the parser has
        // to read those names or the whole insider list silently disappears.
        assertEquals(89, f.insiderTransactions.size)
        val sale = f.insiderTransactions.first()
        assertEquals("NEWSTEAD JENNIFER", sale.name)
        assertEquals("General Counsel", sale.relation)
        assertEquals(1_795_478_400_000L, sale.date)
        assertEquals(2_398L, sale.shares)
        assertEquals(833_449.0, sale.value!!, 1.0)
        assertEquals("Sale at price 347.56 per share.", sale.text)
        assertEquals("Yahoo/SEC Form 4", sale.source)

        assertNull(f.etf)
        assertNull(f.crypto)

        // Earnings estimates and the four-quarter surprise history, from earningsChart.quarterly
        // and calendarEvents.earnings. surprisePct arrives as a string here, not a {raw} object.
        val earnings = f.earnings!!
        assertEquals(1_801_170_000_000L, earnings.nextDate)
        assertEquals(false, earnings.nextDateEstimate)
        assertEquals(2.91057, earnings.nextEpsEstimate!!, 1e-9)
        assertEquals(4, earnings.history.size)
        val first = earnings.history.first()
        assertEquals("4Q2025", first.label)
        assertEquals(2.84, first.actualEps!!, 1e-9)
        assertEquals(2.6708, first.estimateEps!!, 1e-9)
        assertEquals(6.34, first.surprisePercent!!, 1e-9)
    }

    @Test
    fun fundsAndIndicesHaveNoEarningsSection() {
        // ETFs, indices and crypto carry no earnings module, so the card stays hidden.
        assertNull(parse("spy", "SPY").earnings)
        assertNull(parse("gspc", "^GSPC").earnings)
        assertNull(parse("btc-usd", "BTC-USD").earnings)
    }

    @Test
    fun earningsHistoryModuleIsUsedWhenTheChartHasNoQuarterly() {
        // A payload that carries earningsHistory instead of earningsChart.quarterly still parses.
        // surprisePercent is a fraction here (0.0452 is 4.52%), unlike earningsChart's string.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY"},
            "earningsHistory":{"history":[
                {"quarter":{"raw":1767139200,"fmt":"2025-12-31"},"epsActual":{"raw":1.20},"epsEstimate":{"raw":1.10},"surprisePercent":{"raw":0.0909},"currency":"USD","period":"-1q"},
                {"quarter":{"raw":1759190400,"fmt":"2025-09-30"},"epsActual":{"raw":1.30},"epsEstimate":{"raw":1.25},"surprisePercent":{"raw":0.04},"currency":"USD","period":"-2q"}
            ]}
        }]}}"""
        val f = QuoteSummaryParser.parse(json, "X", now)!!
        val earnings = f.earnings!!
        assertEquals(2, earnings.history.size)
        // Oldest first by quarter-end date, and the fraction becomes percentage points.
        assertEquals("2025-09-30", earnings.history.first().label)
        assertEquals(4.0, earnings.history.first().surprisePercent!!, 1e-9)
        assertEquals("USD", earnings.history.first().currency)
        assertEquals(9.09, earnings.history.last().surprisePercent!!, 1e-9)
    }

    @Test
    fun aPartialChartQuarterMergesWithHistoryByQuarterEndDate() {
        // earningsChart can publish one quarter while earningsHistory has the rest; the merge must
        // keep every quarter and fill the figures each module omits.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY"},
            "earnings":{"earningsChart":{"quarterly":[
                {"date":"1Q2026","actual":{"raw":2.0},"estimate":{"raw":1.9},
                 "surprisePct":"5.26","periodEndDate":{"raw":1774915200}}
            ]}},
            "earningsHistory":{"history":[
                {"quarter":{"raw":1774915200,"fmt":"2026-03-31"},"epsActual":{"raw":2.0},
                 "epsEstimate":{"raw":1.9},"surprisePercent":{"raw":0.0526},"currency":"USD"},
                {"quarter":{"raw":1767139200,"fmt":"2025-12-31"},"epsActual":{"raw":1.5},
                 "epsEstimate":{"raw":1.4},"surprisePercent":{"raw":0.0714},"currency":"GBP"}
            ]}
        }]}}"""
        val earnings = QuoteSummaryParser.parse(json, "X", now)!!.earnings!!
        assertEquals(2, earnings.history.size)
        val latest = earnings.history.last()
        assertEquals("1Q2026", latest.label)
        assertEquals(2.0, latest.actualEps!!, 1e-9)
        assertEquals(5.26, latest.surprisePercent!!, 1e-9)
        assertEquals("USD", latest.currency)
        val older = earnings.history.first()
        assertEquals("2025-12-31", older.label)
        assertEquals(7.14, older.surprisePercent!!, 1e-9)
        // The history row's own currency is preserved for a cross-listed issuer.
        assertEquals("GBP", older.currency)
    }

    @Test
    fun theEstimateFlagComesFromTheSourceThatSuppliedTheDate() {
        // A calendar object without a date must not force its default flag onto a chart date.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY"},
            "calendarEvents":{"earnings":{"earningsAverage":{"raw":3.0}}},
            "earnings":{"earningsChart":{
                "earningsDate":[{"raw":1801170000}],
                "isEarningsDateEstimate":true
            }}
        }]}}"""
        val earnings = QuoteSummaryParser.parse(json, "X", now)!!.earnings!!
        assertEquals(1_801_170_000_000L, earnings.nextDate)
        assertEquals(true, earnings.nextDateEstimate)
    }

    @Test
    fun expiredDatesAreDroppedAndAFutureChartDateWinsOverAPastCalendarDate() {
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY"},
            "calendarEvents":{"earnings":{
                "earningsDate":[{"raw":1700000000}],
                "isEarningsDateEstimate":true
            }},
            "earnings":{"earningsChart":{
                "earningsDate":[{"raw":1801170000}],
                "isEarningsDateEstimate":false
            }}
        }]}}"""
        val f = QuoteSummaryParser.parse(json, "X", now)!!
        val earnings = f.earnings!!
        // The past calendar date is ignored; the future chart date and its own flag are used.
        assertEquals(1_801_170_000_000L, earnings.nextDate)
        assertEquals(false, earnings.nextDateEstimate)
        assertEquals(1_801_170_000_000L, f.financials!!.nextEarningsDate)
    }

    @Test
    fun bothCardsUseTheSameEarliestUpcomingReportDate() {
        // chart says 28 Jan, calendar says 30 Jan: both cards must show the earliest (28 Jan).
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY"},
            "calendarEvents":{"earnings":{
                "earningsDate":[{"raw":1801342800}],
                "isEarningsDateEstimate":false
            }},
            "earnings":{"earningsChart":{
                "earningsDate":[{"raw":1801170000}],
                "isEarningsDateEstimate":true
            }}
        }]}}"""
        val f = QuoteSummaryParser.parse(json, "X", now)!!
        assertEquals(1_801_170_000_000L, f.financials!!.nextEarningsDate)
        assertEquals(1_801_170_000_000L, f.earnings!!.nextDate)
        assertEquals(true, f.earnings!!.nextDateEstimate)
    }

    @Test
    fun aQuarterWithoutAQuarterEndDateNeverEvictsADatedQuarter() {
        // Four dated chart quarters plus one keyless history row: the keyless row cannot be
        // ordered, so it must not be treated as the newest and push a dated quarter out.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY"},
            "earnings":{"earningsChart":{"quarterly":[
                {"date":"1Q2024","actual":{"raw":1.0},"periodEndDate":{"raw":1704067200}},
                {"date":"2Q2024","actual":{"raw":1.1},"periodEndDate":{"raw":1711929600}},
                {"date":"3Q2024","actual":{"raw":1.2},"periodEndDate":{"raw":1719792000}},
                {"date":"4Q2024","actual":{"raw":1.3},"periodEndDate":{"raw":1727740800}}
            ]}},
            "earningsHistory":{"history":[
                {"quarter":"2024-03-31","epsActual":{"raw":9.9}}
            ]}
        }]}}"""
        val history = QuoteSummaryParser.parse(json, "X", now)!!.earnings!!.history
        assertEquals(4, history.size)
        assertEquals(listOf("1Q2024", "2Q2024", "3Q2024", "4Q2024"), history.map { it.label })
    }

    @Test
    fun etfParsesFundFactsAndLeavesMissingSectionsEmpty() {
        val f = parse("spy", "SPY")
        assertEquals("ETF", f.type)
        assertEquals(40_442_229L, f.stats!!.volume)
        assertEquals(48_928_233L, f.stats!!.averageVolume3m)
        // Yahoo sends an empty object for a value it does not publish; that is not a zero.
        assertNull(f.stats!!.marketCap)
        assertNull(f.stats!!.enterpriseValue)
        assertNull(f.stats!!.sharesShort)
        assertEquals(781.62, f.stats!!.week52High!!, 1e-9)
        assertEquals(629.28, f.stats!!.week52Low!!, 1e-9)

        val etf = f.etf!!
        assertEquals(0.000945, etf.expenseRatio!!, 1e-12)
        assertEquals(796_865_200_128.0, etf.totalAssets!!, 1.0)
        assertEquals(0.01, etf.yield!!, 1e-9)
        assertEquals(listOf("AAPL", "NVDA", "MSFT"), etf.topHoldings.take(3).map { it.symbol })
        assertEquals(0.0770069, etf.topHoldings.first().weight!!, 1e-9)
        assertEquals("technology", etf.sectorWeights.first().sector)
        assertEquals(0.3823, etf.sectorWeights.first().weight!!, 1e-9)
        assertEquals(0.9994, etf.stockWeight!!, 1e-9)

        // A fund has a profile summary but no company facts, analyst coverage or insider filings.
        assertNotNull(f.company)
        assertNull(f.company!!.sector)
        assertNull(f.company!!.employees)
        assertNull(f.analysts)
        assertNull(f.ownership)
        assertNull(f.crypto)
        assertTrue(f.insiderTransactions.isEmpty())
        // The fund quotes a trailing P/E, so the financials section exists with that one value.
        assertEquals(23.171015, f.financials!!.peTrailing!!, 1e-9)
        assertNull(f.financials!!.revenue)
        // The fund's yield is published under summaryDetail.yield, not as a per-share rate.
        val dividends = f.dividends!!
        assertNull(dividends.yield)
        assertEquals(5.662, dividends.rate!!, 1e-9)
        assertNull(dividends.lastPayment)
        assertEquals(DividendFrequency.UNKNOWN, dividends.frequency)
        // Funds publish no statement currency, so the quote currency is used.
        assertEquals("", f.financialCurrency)
        assertEquals("USD", f.statementCurrency)
    }

    @Test
    fun indexKeepsOnlyWhatTheSourcePublishesAndNoCompanyFigures() {
        val f = parse("gspc", "^GSPC")
        assertEquals("INDEX", f.type)
        assertEquals(1_715_427_000L, f.stats!!.volume)
        assertEquals(5_305_867_142L, f.stats!!.averageVolume3m)
        assertEquals(7_844.52, f.stats!!.week52High!!, 1e-9)
        assertEquals(6_316.91, f.stats!!.week52Low!!, 1e-9)
        assertNull(f.stats!!.marketCap)
        assertNull(f.financials)
        assertNull(f.company)
        assertNull(f.analysts)
        assertNull(f.ownership)
        assertNull(f.dividends)
        assertNull(f.etf)
        assertNull(f.crypto)

        val kind = FundamentalsRules.instrument("^GSPC", f.type)
        assertEquals(InstrumentKind.INDEX, kind)
        assertFalse(FundamentalsCard.FINANCIALS in FundamentalsRules.cards(kind))
        assertFalse(FundamentalsCard.COMPANY in FundamentalsRules.cards(kind))
    }

    @Test
    fun cryptoParsesSupplyMarketCapAndTwentyFourHourVolume() {
        val f = parse("btc-usd", "BTC-USD")
        assertEquals("CRYPTOCURRENCY", f.type)
        val crypto = f.crypto!!
        assertEquals(20_117_924.0, crypto.circulatingSupply!!, 1e-9)
        assertEquals(1_193_278_439_424.0, crypto.marketCap!!, 1.0)
        assertEquals(13_708_468_224.0, crypto.volume24h!!, 1.0)
        assertEquals(97_860.6, f.stats!!.week52High!!, 1e-9)
        assertEquals(55_149.566, f.stats!!.week52Low!!, 1e-9)
        // Bitcoin's live assetProfile carries a website and nothing else, so the parsed company
        // has a single non-null fact; the card renders only that row and crypto shows no card.
        val company = f.company!!
        assertEquals("https://bitcoin.org/", company.website)
        assertNull(company.sector)
        assertNull(company.industry)
        assertNull(company.employees)
        assertNull(company.description)
        assertFalse(FundamentalsCard.COMPANY in FundamentalsRules.cards(FundamentalsRules.instrument("BTC-USD", f.type)))
        assertNull(f.financials)
        assertNull(f.dividends)
        assertNull(f.etf)
        assertNull(f.analysts)
        assertNull(f.ownership)
    }

    @Test
    fun statementsKeepTheirOwnCurrencyWhenTheQuoteIsInAMinorUnit() {
        // London quotes come in pence while the statements stay in pounds; mixing them up makes
        // every reported total 100× too small.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"GBp","quoteType":"EQUITY","marketCap":{"raw":4090000000}},
            "summaryDetail":{"currency":"GBp"},
            "financialData":{"financialCurrency":"GBP","totalRevenue":{"raw":250000000},
                "totalCash":{"raw":12000000}},
            "defaultKeyStatistics":{"trailingEps":{"raw":4.5}},
            "earnings":{"financialCurrency":"GBP"}
        }]}}"""
        val f = QuoteSummaryParser.parse(json, "GAW.L", now)!!
        assertEquals("GBp", f.currency)
        assertEquals("GBP", f.financialCurrency)
        assertEquals("GBP", f.statementCurrency)
        assertEquals(4.5, f.financials!!.epsTrailing!!, 1e-9)
    }

    @Test
    fun withoutAStatementCurrencyTheMajorUnitOfTheQuoteIsUsed() {
        // No financialData module: the statements still cannot be in pence.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"GBp","quoteType":"EQUITY"},
            "summaryDetail":{"currency":"GBp","fiftyTwoWeekLow":{"raw":10.0},"fiftyTwoWeekHigh":{"raw":20.0}}
        }]}}"""
        val f = QuoteSummaryParser.parse(json, "XYZ.L", now)!!
        assertEquals("GBp", f.currency)
        assertEquals("", f.financialCurrency)
        assertEquals("GBP", f.statementCurrency)
    }

    @Test
    fun aForeignIssuerKeepsTheTradingCurrencyForTheQuoteAndItsOwnForStatements() {
        // A company listed in New York reports in yuan: the market cap and EPS stay in dollars,
        // the statements in yuan. Only the statement figures may use financialCurrency.
        val json = """{"quoteSummary":{"result":[{
            "price":{"currency":"USD","quoteType":"EQUITY","marketCap":{"raw":2100000000000}},
            "summaryDetail":{"currency":"USD"},
            "defaultKeyStatistics":{"trailingEps":{"raw":5.23}},
            "financialData":{"financialCurrency":"CNY","totalRevenue":{"raw":900000000000}}
        }]}}"""
        val f = QuoteSummaryParser.parse(json, "BABA", now)!!
        assertEquals("USD", f.currency)
        assertEquals("CNY", f.financialCurrency)
        assertEquals("CNY", f.statementCurrency)
        assertEquals(2_100_000_000_000.0, f.stats!!.marketCap!!, 1.0)
        assertEquals(900_000_000_000.0, f.financials!!.revenue!!, 1.0)
    }

    @Test
    fun missingAndExplicitlyNullValuesStayNull() {
        val json = """{"quoteSummary":{"result":[{"price":{"quoteType":"EQUITY","currency":"USD","marketCap":null},
            "summaryDetail":{"volume":null,"beta":{"raw":null},"dividendYield":null}}]}}"""
        val f = QuoteSummaryParser.parse(json, "X", now)!!
        assertEquals("EQUITY", f.type)
        assertEquals("", f.financialCurrency)
        assertNull(f.stats)
        assertNull(f.company)
        assertNull(f.financials)
        assertNull(f.dividends)
        assertNull(f.analysts)
        assertNull(f.ownership)
        assertNull(f.etf)
        assertNull(f.crypto)
    }

    @Test
    fun refusedAndEmptyResponsesAreNull() {
        assertNull(QuoteSummaryParser.parse("""{"quoteSummary":{"result":null,"error":{"code":"Unauthorized","description":"Invalid Crumb"}}}""", "AAPL", now))
        assertNull(QuoteSummaryParser.parse("""{"quoteSummary":{"result":[]}}""", "AAPL", now))
        assertNull(QuoteSummaryParser.parse("""{"finance":{"result":[]}}""", "AAPL", now))
    }
}
