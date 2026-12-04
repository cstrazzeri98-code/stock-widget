package io.github.sebytzr16.stockwidget.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Header detection, column mapping and quirks of the broker CSV import presets. */
class BrokerPresetTest {

    private fun fixture(path: String): String =
        requireNotNull(javaClass.getResource(path)).readText(Charsets.UTF_8)

    /** Mirror the import screen: detect the preset, then let it fix the generic column guesses. */
    private fun plan(path: String): CsvImportPlan {
        val table = CsvTables.parse(fixture(path))
        val profile = CsvProfiles.detect(table.headers)
        val mapping = profile.withColumns(CsvMappingRules.suggest(table.headers))
        val style = CsvTables.detectDecimalStyle(
            table.rows.flatMap { row ->
                listOf(CsvField.QUANTITY, CsvField.PRICE, CsvField.COST, CsvField.FEES)
                    .mapNotNull { mapping.column(it) }
                    .mapNotNull { row.getOrNull(it) }
            },
        )
        return planImport(Ledger(), table, mapping, style, profile = profile)
    }

    private fun at(day: String): Long =
        LocalDate.parse(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun questradeActivityIsRecognisedAndMapsTrades() {
        val plan = plan("/questrade/activity.csv")
        assertEquals(CsvSource.QUESTRADE, plan.source)
        assertTrue(CsvField.TYPE in plan.mapping.columns)
        // Two buys, the dividend and the sell import; the deposit is skipped as a cash move.
        assertEquals(4, plan.importable.size)
        assertTrue(plan.rows.any { CsvIssue.IGNORED_ACTION in it.issues })

        val buy = plan.importable[0].draft!!
        assertEquals("XEQT.TO", buy.symbol)
        assertEquals(TransactionType.BUY, buy.type)
        assertEquals(0, BigDecimal("10").compareTo(buy.quantity))
        assertEquals(0, BigDecimal("33.50").compareTo(buy.unitPrice))
        // Commission is stored as a negative charge; the fee keeps its size.
        assertEquals(0, BigDecimal("4.95").compareTo(buy.fees))
        assertEquals("CAD", buy.currency)
        assertEquals(at("2024-01-15"), buy.tradeTime)

        // A US listing stays bare.
        assertEquals("AAPL", plan.importable[1].draft!!.symbol)

        val dividend = plan.importable[2].draft!!
        assertEquals(TransactionType.DIVIDEND, dividend.type)
        assertEquals(0, BigDecimal("12.34").compareTo(dividend.unitPrice))

        // A negative file quantity is a sell, stored as a positive size.
        val sell = plan.importable[3].draft!!
        assertEquals(TransactionType.SELL, sell.type)
        assertEquals(0, BigDecimal("4").compareTo(sell.quantity))
    }

    @Test
    fun interactiveBrokersFlexTradesMapBuySellAndExchange() {
        val plan = plan("/ibkr/flex-trades.csv")
        assertEquals(CsvSource.INTERACTIVE_BROKERS, plan.source)
        // Buy, buy, sell import. The "Other" row has no Buy/Sell word and is reported.
        assertEquals(3, plan.importable.size)
        assertTrue(plan.rows.any { CsvIssue.UNKNOWN_TYPE in it.issues })

        val canadian = plan.importable[0].draft!!
        // The listing exchange TSE gives the Yahoo .TO suffix.
        assertEquals("XEQT.TO", canadian.symbol)
        assertEquals(TransactionType.BUY, canadian.type)
        assertEquals(0, BigDecimal("33.50").compareTo(canadian.unitPrice))
        // IB Commission is negative cash; the charge is its size.
        assertEquals(0, BigDecimal("1.00").compareTo(canadian.fees))

        val sell = plan.importable[2].draft!!
        assertEquals(TransactionType.SELL, sell.type)
        assertEquals(0, BigDecimal("4").compareTo(sell.quantity))
        assertEquals("XEQT.TO", sell.symbol)
    }

    @Test
    fun tdDirectInvestingScientificQuantityAndDates() {
        val plan = plan("/td/activity.csv")
        assertEquals(CsvSource.TD_DIRECT_INVESTING, plan.source)
        assertEquals(4, plan.importable.size)

        val buy = plan.importable[0].draft!!
        // 1E+2 in the file is 100 shares, not 1.
        assertEquals(0, BigDecimal("100").compareTo(buy.quantity))
        assertEquals("XEQT.TO", buy.symbol)
        assertEquals(TransactionType.BUY, buy.type)
        assertEquals(at("2026-09-29"), buy.tradeTime)

        // A dividend with no quantity carries its cash as the unit price.
        val dividend = plan.importable[2].draft!!
        assertEquals(TransactionType.DIVIDEND, dividend.type)
        assertEquals(0, BigDecimal("12.34").compareTo(dividend.unitPrice))

        val sell = plan.importable[3].draft!!
        assertEquals(TransactionType.SELL, sell.type)
        assertEquals(0, BigDecimal("25").compareTo(sell.quantity))
    }

    @Test
    fun rbcDirectInvestingCurrencyDrivesTheSuffix() {
        val plan = plan("/rbc/activity.csv")
        assertEquals(CsvSource.RBC_DIRECT_INVESTING, plan.source)
        // Buy, buy, dividend and sell import; the cash transfer is skipped.
        assertEquals(4, plan.importable.size)
        assertTrue(plan.rows.any { CsvIssue.IGNORED_ACTION in it.issues })

        val canadian = plan.importable[0].draft!!
        assertEquals("XEQT.TO", canadian.symbol)
        assertEquals("CAD", canadian.currency)
        assertEquals(0, BigDecimal("33.50").compareTo(canadian.unitPrice))

        val us = plan.importable[1].draft!!
        assertEquals("AAPL", us.symbol)
        assertEquals("USD", us.currency)

        val sell = plan.importable[3].draft!!
        assertEquals(TransactionType.SELL, sell.type)
        assertEquals(0, BigDecimal("25").compareTo(sell.quantity))
    }

    @Test
    fun yahooPortfolioIsAnOpeningBalanceSnapshot() {
        val today = at("2026-12-03")
        val table = CsvTables.parse(fixture("/yahoo/portfolio.csv"))
        val profile = CsvProfiles.detect(table.headers, today)
        assertEquals(CsvSource.YAHOO_PORTFOLIO, profile.source)
        assertTrue(profile.typeIsKnown)
        val mapping = profile.withColumns(CsvMappingRules.suggest(table.headers))
        assertEquals(11, mapping.column(CsvField.QUANTITY))
        assertEquals(10, mapping.column(CsvField.PRICE))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)
        assertFalse(plan.needsTypeConfirmation)
        assertEquals(2, plan.importable.size)

        val first = plan.importable[0].draft!!
        assertEquals(TransactionType.OPENING_BALANCE, first.type)
        // Quantity is the holdings column, not the Volume column.
        assertEquals(0, BigDecimal("10").compareTo(first.quantity))
        assertEquals(0, BigDecimal("33.50").compareTo(first.unitPrice))
        // A Yahoo symbol keeps its suffix; a US one stays bare.
        assertEquals("XEQT.TO", first.symbol)
        assertEquals("AAPL", plan.importable[1].draft!!.symbol)
    }

    @Test
    fun yahooRowWithoutATradeDateFallsBackToTheImportDay() {
        val today = at("2026-12-03")
        val csv = "Symbol,Current Price,Trade Date,Purchase Price,Quantity\nAAPL,230,,185,5\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers, today)
        assertEquals(CsvSource.YAHOO_PORTFOLIO, profile.source)
        val mapping = profile.withColumns(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)
        assertEquals(today, plan.importable.single().draft!!.tradeTime)
    }

    @Test
    fun unknownHeadersStillFallBackToTheGenericProfile() {
        val table = CsvTables.parse("Ticker,Shares,Avg Cost,Date\nAAPL,10,150.25,2026-01-10\n")
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.GENERIC, profile.source)
        assertTrue(profile.columns.isEmpty())
    }

    @Test
    fun scientificNotationParsesOnlyAsAPlainLiteral() {
        assertEquals(BigDecimal("100"), CsvNumbers.parse("1E+2", DecimalStyle.DOT))
        assertEquals(BigDecimal("1250"), CsvNumbers.parse("1.25E3", DecimalStyle.DOT))
        // A grouped value is never mistaken for an exponent.
        assertEquals(BigDecimal("1234.5"), CsvNumbers.parse("1,234.5", DecimalStyle.DOT))
        assertNull(CsvNumbers.parse("1,23", DecimalStyle.DOT))
    }

    @Test
    fun ibkrActivityStatementInfersSideAndCombinesTradeTime() {
        val plan = plan("/ibkr/activity-statement.csv")
        assertEquals(CsvSource.INTERACTIVE_BROKERS, plan.source)
        assertEquals(2, plan.importable.size)

        val buy = plan.importable[0].draft!!
        assertEquals(TransactionType.BUY, buy.type)
        assertEquals(0, BigDecimal("10").compareTo(buy.quantity))
        assertEquals(0, BigDecimal("33.50").compareTo(buy.unitPrice))
        // No ListingExchange in an Activity Statement; a CAD row still gets the .TO suffix.
        assertEquals("XEQT.TO", buy.symbol)
        // The split Trade Time column is folded into the date.
        val expected = LocalDateTime.of(LocalDate.parse("2024-01-15"), LocalTime.of(9, 31))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, buy.tradeTime)

        val sell = plan.importable[1].draft!!
        assertEquals(TransactionType.SELL, sell.type)
        assertEquals(0, BigDecimal("4").compareTo(sell.quantity))
    }

    @Test
    fun questradeBlankActionFallsBackToActivityType() {
        val plan = plan("/questrade/activity-blank-action.csv")
        assertEquals(CsvSource.QUESTRADE, plan.source)
        assertEquals(1, plan.importable.size)

        val dividend = plan.importable.single().draft!!
        assertEquals(TransactionType.DIVIDEND, dividend.type)
        assertEquals(0, BigDecimal("12.34").compareTo(dividend.unitPrice))
        assertTrue(plan.rows.any { CsvIssue.IGNORED_ACTION in it.issues })
    }

    @Test
    fun ibkrAggregateRowsAreSkippedAndDistinctExecutionIdsKept() {
        val csv = "Asset Class,Currency,Symbol,ListingExchange,Trade Date,Quantity,Trade Price," +
            "IB Commission,Net Cash,Buy/Sell,Level of Detail,Transaction ID\n" +
            "STK,USD,AAPL,NASDAQ,2024-01-15,5,185.00,-1.00,-926.00,BUY,EXECUTION,E1\n" +
            "STK,USD,AAPL,NASDAQ,2024-01-15,5,185.00,-1.00,-926.00,BUY,EXECUTION,E2\n" +
            "STK,USD,AAPL,NASDAQ,2024-01-15,10,185.00,-2.00,-1852.00,BUY,ORDER,\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.INTERACTIVE_BROKERS, profile.source)
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)
        // Two identical fills with different execution ids are two trades, not one duplicate.
        assertEquals(2, plan.importable.size)
        assertTrue(plan.rows.any { CsvIssue.IGNORED_ACTION in it.issues })
    }

    @Test
    fun distinctBrokerExecutionIdsAreNotDuplicates() {
        val day = at("2024-01-15")
        fun row(ref: String) = Transaction(
            id = ref,
            symbol = "AAPL",
            type = TransactionType.BUY,
            tradeTime = day,
            quantity = BigDecimal("5"),
            unitPrice = BigDecimal("185"),
            source = TransactionSource.IMPORTED,
            brokerRef = ref,
        )
        val existing = Ledger(transactions = listOf(row("E1")))
        assertTrue(existing.duplicateImportRows(listOf(row("E2"))).isEmpty())
        assertEquals(1, existing.duplicateImportRows(listOf(row("E1"))).size)
    }

    @Test
    fun rbcDividendUsesTotalCurrencyWhenPriceCurrencyBlank() {
        val csv = "Transaction Date,Settlement Date,Activity Description,Description,Symbol," +
            "Quantity,Price,Price Currency,Total Amount,Total Currency\n" +
            "2026-10-15,2026-10-15,Dividend,XEQT,XEQT,,,,12.34,CAD\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.RBC_DIRECT_INVESTING, profile.source)
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)

        val dividend = plan.importable.single().draft!!
        assertEquals("CAD", dividend.currency)
        assertEquals(0, BigDecimal("12.34").compareTo(dividend.unitPrice))
        assertEquals("XEQT.TO", dividend.symbol)
    }

    @Test
    fun tdExplicitExchangeWinsOverCanadianCurrency() {
        val csv = "Trade Date,Settle Date,Description,Symbol,Action,Quantity,Price,Commission," +
            "Net Amount,Security Type,Currency,Exchange\n" +
            "29-Sep-2026,1-Oct-2026,BUY,XEQT,Buy,10,33.50,-4.95,-339.95,ETF,CAD,NEO\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.TD_DIRECT_INVESTING, profile.source)
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)
        assertEquals("XEQT.NE", plan.importable.single().draft!!.symbol)
    }

    @Test
    fun netCashPriceExcludesTheCommission() {
        val csv = "Trade Date,Settle Date,Description,Symbol,Action,Quantity,Commission," +
            "Net Amount,Security Type,Currency\n" +
            "29-Sep-2026,1-Oct-2026,BUY,XEQT,Buy,10,-4.95,-339.95,ETF,CAD\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.TD_DIRECT_INVESTING, profile.source)
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)

        val buy = plan.importable.single().draft!!
        // Net cash -339.95 less the 4.95 fee over 10 shares, not 33.995.
        assertEquals(0, BigDecimal("33.50").compareTo(buy.unitPrice))
        assertEquals(0, BigDecimal("4.95").compareTo(buy.fees))
    }

    @Test
    fun savedMappingOverridesPresetDefaults() {
        val profile = CsvProfile(columns = mapOf(CsvField.DATE to 0))
        val suggested = CsvMapping(mapOf(CsvField.DATE to 1))
        val stored = CsvMapping(mapOf(CsvField.DATE to 2))
        assertEquals(0, profile.mapping(suggested).column(CsvField.DATE))
        assertEquals(2, profile.mapping(suggested, stored).column(CsvField.DATE))
    }

    @Test
    fun strictDatesRejectImpossibleDays() {
        assertNull(CsvTimes.parse("31-Feb-2026"))
        assertEquals(at("2026-09-29"), CsvTimes.parse("20260929"))
        assertEquals(at("2026-09-29"), CsvTimes.parse("29-Sep-2026"))
    }

    @Test
    fun symbolsNormaliseShareClassDotsAndKeepKnownSuffixes() {
        assertEquals("RCI-B.TO", CsvSymbols.yahoo("RCI.B", "TSX"))
        assertEquals("XEQT.TO", CsvSymbols.yahoo("XEQT.TO", "TSX"))
        assertEquals("BRK-B", CsvSymbols.yahoo("BRK.B", "NASDAQ"))
        // Canadian exchange aliases used by generic broker exports.
        assertEquals("XEQT.TO", CsvSymbols.yahoo("XEQT", "CDN"))
        assertEquals("XEQT.TO", CsvSymbols.yahoo("XEQT", "CA"))
        assertEquals("ABC.V", CsvSymbols.yahoo("ABC", "CVE"))
    }

    @Test
    fun fractionalQuantityDoesNotFlipTheDecimalStyle() {
        assertEquals(DecimalStyle.DOT, CsvTables.detectDecimalStyle(listOf("0.125", "10", "5")))
    }

    @Test
    fun shortOpenAliasesAreNotOrdinarySales() {
        assertNull(CsvTypes.parse("SELL_SHORT"))
        assertNull(CsvTypes.parse("SELL_TO_OPEN"))
        assertNull(CsvTypes.parse("SHORT_SELL"))
        assertEquals(TransactionType.SELL, CsvTypes.parse("SELL_TO_CLOSE"))
        // An option is one share in this ledger, so opening/closing words must not import as BUY.
        assertNull(CsvTypes.parse("BUY_TO_OPEN"))
        assertNull(CsvTypes.parse("BUY_TO_CLOSE"))
        assertNull(CsvTypes.parse("BUY_TO_COVER"))
    }

    @Test
    fun reinvestedDividendWordsAreDividends() {
        assertEquals(TransactionType.DIVIDEND, CsvTypes.parse("Reinvest"))
        assertEquals(TransactionType.DIVIDEND, CsvTypes.parse("Reinvested"))
        assertEquals(TransactionType.DIVIDEND, CsvTypes.parse("Reinvested Dividend"))
    }

    @Test
    fun sellNetCashAddsTheCommissionBackForTheUnitPrice() {
        val csv = "Trade Date,Settle Date,Description,Symbol,Action,Quantity,Commission," +
            "Net Amount,Security Type,Currency\n" +
            "20-Oct-2026,22-Oct-2026,SELL XEQT,XEQT,Sell,10,-9.99,890.01,ETF,CAD\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.TD_DIRECT_INVESTING, profile.source)
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)

        val sell = plan.importable.single().draft!!
        // Net proceeds 890.01 plus the 9.99 fee over 10 shares is the 90.00 traded price.
        assertEquals(0, BigDecimal("90.00").compareTo(sell.unitPrice))
        assertEquals(0, BigDecimal("9.99").compareTo(sell.fees))
    }

    @Test
    fun feeRowImportsItsAmountFromTheNetAmountColumn() {
        val csv = "Trade Date,Settle Date,Description,Symbol,Action,Quantity,Price,Commission," +
            "Net Amount,Security Type,Currency\n" +
            "20-Oct-2026,22-Oct-2026,FEE,XEQT,Fee,,,,-9.99,ETF,CAD\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.TD_DIRECT_INVESTING, profile.source)
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)

        val fee = plan.importable.single().draft!!
        assertEquals(TransactionType.FEE, fee.type)
        assertEquals(0, BigDecimal("9.99").compareTo(fee.unitPrice))
    }

    @Test
    fun activityTypeFallbackWorksWithoutAnActionColumn() {
        val csv = "Transaction Date,Symbol,Currency,Quantity,Price,Gross Amount,Net Amount,Activity Type\n" +
            "2024-05-01,XEQT,CAD,,,12.34,12.34,Dividends\n"
        val table = CsvTables.parse(csv)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.QUESTRADE, profile.source)
        assertNull(profile.columns[CsvField.TYPE])
        val mapping = profile.mapping(CsvMappingRules.suggest(table.headers))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)

        val dividend = plan.importable.single().draft!!
        assertEquals(TransactionType.DIVIDEND, dividend.type)
        assertEquals(0, BigDecimal("12.34").compareTo(dividend.unitPrice))
        assertEquals("XEQT.TO", dividend.symbol)
    }

    @Test
    fun sectionsBeforeTheHeaderAreNotDropped() {
        // The trades section has fewer known fields than a later summary header; choosing the
        // higher-scoring header would discard the trade row that comes before it.
        val csv = "Trades,Header,Symbol,Date/Time,Quantity,Comm/Fee\n" +
            "Trades,Data,XEQT,2024-01-15,10,-1.00\n" +
            "Summary,Header,Symbol,Currency,Date,Quantity,T. Price,Comm/Fee,Exchange\n" +
            "Summary,Data,XEQT,CAD,2024-01-15,10,33.50,-1.00,TSX\n"
        val table = CsvTables.parse(csv)
        assertEquals(
            listOf("Trades", "Header", "Symbol", "Date/Time", "Quantity", "Comm/Fee"),
            table.headers,
        )
        assertTrue(table.rows.any { it.getOrNull(2) == "XEQT" && it.getOrNull(3) == "2024-01-15" })
    }

    @Test
    fun tdWithoutSecurityTypeIsStillRecognised() {
        val csv = "Trade Date,Settle Date,Description,Symbol,Action,Quantity,Price,Commission," +
            "Net Amount,Currency\n" +
            "29-Sep-2026,1-Oct-2026,BUY,XEQT,Buy,10,33.50,-4.95,-339.95,CAD\n"
        val profile = CsvProfiles.detect(CsvTables.parse(csv).headers)
        assertEquals(CsvSource.TD_DIRECT_INVESTING, profile.source)
    }

    @Test
    fun rbcWithSecurityTypeAndNetAmountIsNotMistakenForTd() {
        val csv = "Transaction Date,Settlement Date,Activity Description,Description,Symbol," +
            "Quantity,Price,Price Currency,Total Amount,Total Currency,Security Type,Net Amount\n" +
            "2026-09-29,2026-10-01,Buy,XEQT,XEQT,10,33.50,CAD,-335.00,CAD,ETF,-335.00\n"
        val profile = CsvProfiles.detect(CsvTables.parse(csv).headers)
        assertEquals(CsvSource.RBC_DIRECT_INVESTING, profile.source)
    }

    @Test
    fun onlyUserOverridesArePersisted() {
        val suggested = CsvMapping(mapOf(CsvField.DATE to 0, CsvField.PRICE to 1))
        val profile = CsvProfile(columns = mapOf(CsvField.PRICE to 2, CsvField.COST to 3))
        val preset = profile.withColumns(suggested)
        val edited = preset.with(CsvField.QUANTITY, 4)
        assertEquals(mapOf(CsvField.QUANTITY to 4), edited.overrides(preset).columns)
    }
}
