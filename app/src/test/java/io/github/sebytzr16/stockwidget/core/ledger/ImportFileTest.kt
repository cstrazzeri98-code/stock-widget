package io.github.sebytzr16.stockwidget.core.ledger

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.backup.Backup
import io.github.sebytzr16.stockwidget.core.backup.BackupBundle
import io.github.sebytzr16.stockwidget.core.backup.BackupSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant

/** The import path must accept what a real file picker hands back, whatever the name says. */
class ImportFileTest {

    @Test
    fun decodesBomUtf16AndLatin1Bytes() {
        val csv = "symbol,quantity\nAAPL,3\n"
        assertEquals(csv, ImportFile.decode(csv.toByteArray(Charsets.UTF_8)))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + csv.toByteArray(Charsets.UTF_8)
        assertEquals(csv, ImportFile.decode(bom))
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + csv.toByteArray(Charsets.UTF_16LE)
        assertEquals(csv, ImportFile.decode(utf16))
        // A broker's Windows-1252 export with a non-UTF-8 accented name must still read.
        val latin1 = "symbol,note\nAAPL,Caf\u00e9\n".toByteArray(Charsets.ISO_8859_1)
        assertEquals("symbol,note\nAAPL,Caf\u00e9\n", ImportFile.decode(latin1))
    }

    @Test
    fun detectsBackupFromContentNotExtension() {
        val bundle = Backup.encode(
            BackupBundle(
                Instant.parse("2026-11-28T10:00:00Z"),
                "2.0",
                BackupSnapshot(Codec.encodeUser(UserData()), """{"version":1,"transactions":[],"plans":[],"occurrences":[]}"""),
            ),
        )
        val text = ImportFile.decode(bundle)
        assertEquals(ImportFile.Kind.BACKUP, ImportFile.kind(text))
        // A JSON backup picked with a .csv name still reads as a backup.
        assertTrue(ImportFile.kind("  \n" + text) == ImportFile.Kind.BACKUP)
        assertEquals(ImportFile.Kind.TABLE, ImportFile.kind("Symbol,Ticker,Quantity\nAAPL,AAPL,3\n"))
        assertEquals(ImportFile.Kind.TABLE, ImportFile.kind("Symbol\tQuantity\nAAPL\t3\n"))
        assertEquals(ImportFile.Kind.UNKNOWN, ImportFile.kind("Just a note about my portfolio"))
        assertEquals(ImportFile.Kind.UNKNOWN, ImportFile.kind("""{"hello":"world"}"""))
    }

    @Test
    fun genericFileWithAliasedHeadersImportsAsBuysAfterTypeIsConfirmed() {
        val csv = "Ticker,Shares,Avg Cost,Date\n" +
            "aapl,10,150.25,2026-01-10\n" +
            "MSFT,2,300,2026-01-11\n"
        val table = CsvTables.parse(csv)
        val mapping = CsvMappingRules.suggest(table.headers)
        assertEquals(0, mapping.column(CsvField.SYMBOL))
        assertEquals(1, mapping.column(CsvField.QUANTITY))
        assertEquals(2, mapping.column(CsvField.PRICE))
        assertEquals(3, mapping.column(CsvField.DATE))
        assertNull(mapping.column(CsvField.TYPE))
        assertTrue(mapping.isUsable())

        // No type column and no signed quantity: the preview must ask before importing as buys.
        val unconfirmed = planImport(Ledger(), table, mapping, DecimalStyle.DOT)
        assertTrue(unconfirmed.needsTypeConfirmation)
        assertFalse(unconfirmed.canImport)

        val plan = planImport(
            Ledger(), table, mapping, DecimalStyle.DOT,
            profile = CsvProfile(assumedType = TransactionType.BUY, typeIsKnown = true),
        )
        assertEquals(2, plan.importable.size)
        val first = plan.importable.first().toTransaction("x")!!
        assertEquals("AAPL", first.symbol)
        assertEquals(TransactionType.BUY, first.type)
        assertEquals(BigDecimal("10"), first.quantity)
        assertEquals(BigDecimal("150.25"), first.unitPrice)
    }

    @Test
    fun semicolonsDecimalCommasCrlfAndBomImportTogether() {
        val csv = "\uFEFFSymbol;Type;Date;Quantity;Price\r\n" +
            "AAPL;Bought;2026-01-10;2;1.250,50\r\n"
        val table = CsvTables.parse(ImportFile.decode(csv.toByteArray(Charsets.UTF_8)))
        assertEquals(';', table.delimiter)
        val mapping = CsvMappingRules.suggest(table.headers)
        assertTrue(mapping.isUsable())
        val style = CsvTables.detectDecimalStyle(table.rows.flatMap { it })
        assertEquals(DecimalStyle.COMMA, style)
        val plan = planImport(Ledger(), table, mapping, style)
        val row = plan.rows.single()
        assertEquals(2, row.line)
        assertTrue(row.issues.isEmpty())
        assertEquals(BigDecimal("1250.50"), row.draft?.unitPrice)
        assertEquals(BigDecimal("2"), row.draft?.quantity)
    }

    @Test
    fun badDateReportsTheRealFileLine() {
        val csv = "Date,Symbol,Type,Quantity,Price\r\n" +
            "\r\n" +
            "nope,AAPL,BUY,2,10\r\n"
        val table = CsvTables.parse(csv)
        val plan = planImport(Ledger(), table, CsvMappingRules.suggest(table.headers), DecimalStyle.DOT)
        assertEquals(3, plan.rows.single().line)
        assertTrue(CsvIssue.BAD_DATE in plan.rows.single().issues)
    }

    @Test
    fun quotedMultilineFieldKeepsTheReportedLine() {
        val csv = "symbol,type,date,quantity,price,note\n" +
            "AAPL,BUY,2026-01-10,1,10,\"first\nsecond\"\n" +
            "bad,BUY,2026-01-11,1,10,\"third\"\n"
        val plan = planImport(
            Ledger(),
            CsvTables.parse(csv),
            CsvMappingRules.suggest(listOf("symbol", "type", "date", "quantity", "price", "note")),
            DecimalStyle.DOT,
        )
        // The second data row starts on line 4 because the quoted note spans a line.
        assertEquals(listOf(2, 4), plan.rows.map { it.line })
        assertEquals("AAPL", plan.rows.first().draft?.symbol)
    }

    @Test
    fun textExportPreambleIsSkippedAndLineNumbersStayTrue() {
        val text = "My Portfolio as of 3 Feb\n" +
            "Symbol,Ticker,Quantity,Price,Date\n" +
            "AAPL,AAPL,4,20,2026-02-03\n"
        val table = CsvTables.parse(text)
        assertEquals(listOf("Symbol", "Ticker", "Quantity", "Price", "Date"), table.headers)
        val plan = planImport(Ledger(), table, CsvMappingRules.suggest(table.headers), DecimalStyle.DOT)
        assertEquals(3, plan.rows.single().line)
        assertEquals("AAPL", plan.rows.single().draft?.symbol)
    }

    @Test
    fun unknownTypeColumnStillReportsTheWord() {
        val csv = "symbol,type,date,quantity,price\nAAPL,DIVV,2026-01-10,1,10\n"
        val plan = planImport(
            Ledger(),
            CsvTables.parse(csv),
            CsvMappingRules.suggest(listOf("symbol", "type", "date", "quantity", "price")),
            DecimalStyle.DOT,
        )
        assertTrue(CsvIssue.UNKNOWN_TYPE in plan.rows.single().issues)
    }

    @Test
    fun holdingsExportReimportsAsBuysWithoutAQuantityZeroRow() {
        val positions = mapOf(
            "AAPL" to LedgerPosition(
                quantity = BigDecimal("10"),
                averageCost = BigDecimal("150.125"),
                currency = "USD",
            ),
            "CLOSED" to LedgerPosition(quantity = BigDecimal.ZERO),
        )
        val csv = CsvExport.encodeHoldings(positions)
        assertTrue(csv.startsWith("symbol,type,date,quantity,avg_cost,currency,invested"))
        assertTrue(!csv.contains("CLOSED"))
        val table = CsvTables.parse(csv)
        val mapping = CsvMappingRules.suggest(table.headers)
        assertTrue(mapping.isUsable())
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT)
        // The export now carries a date and a BUY type, so it re-imports as real rows.
        assertEquals(1, plan.importable.size)
        val imported = plan.importable.single().toTransaction("x")!!
        assertEquals("AAPL", imported.symbol)
        assertEquals(TransactionType.BUY, imported.type)
        assertEquals(BigDecimal("10"), imported.quantity)
        assertEquals(0, BigDecimal("150.125").compareTo(imported.unitPrice))
    }

    @Test
    fun fileWithoutTypeColumnAsksForATypeInsteadOfImportingBuys() {
        val csv = "Symbol,Quantity,Price,Date\nAAPL,10,150,2026-01-10\n"
        val table = CsvTables.parse(csv)
        val plan = planImport(Ledger(), table, CsvMappingRules.suggest(table.headers), DecimalStyle.DOT)
        assertNull(plan.mapping.column(CsvField.TYPE))
        // Without a sign or an assumed-but-confirmed type it must not silently become a buy.
        assertTrue(plan.needsTypeConfirmation)
        assertFalse(plan.canImport)
        // A buy type picked by the user then makes the same rows importable.
        val confirmed = planImport(
            Ledger(), table, CsvMappingRules.suggest(table.headers), DecimalStyle.DOT,
            profile = CsvProfile(assumedType = TransactionType.BUY, typeIsKnown = true),
        )
        assertFalse(confirmed.needsTypeConfirmation)
        assertEquals(1, confirmed.importable.size)
        assertEquals(TransactionType.BUY, confirmed.importable.single().draft?.type)
    }

    @Test
    fun signedQuantityWithoutTypeColumnInfersBuyAndSell() {
        val csv = "Symbol,Quantity,Price,Date\nAAPL,10,150,2026-01-10\nAAPL,-3,160,2026-01-11\n"
        val table = CsvTables.parse(csv)
        val plan = planImport(Ledger(), table, CsvMappingRules.suggest(table.headers), DecimalStyle.DOT)
        assertFalse(plan.needsTypeConfirmation)
        assertEquals(2, plan.importable.size)
        val buy = plan.importable[0].draft!!
        val sell = plan.importable[1].draft!!
        assertEquals(TransactionType.BUY, buy.type)
        assertEquals(BigDecimal("10"), buy.quantity)
        assertEquals(TransactionType.SELL, sell.type)
        assertEquals(0, BigDecimal("3").compareTo(sell.quantity))
    }

    @Test
    fun totalCostColumnDerivesTheUnitPrice() {
        val csv = "Symbol,Quantity,Book Value,Date\nAAPL,10,1500,2026-01-10\n"
        val table = CsvTables.parse(csv)
        val mapping = CsvMappingRules.suggest(table.headers)
        assertNull(mapping.column(CsvField.PRICE))
        assertEquals(2, mapping.column(CsvField.COST))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT)
        val draft = plan.importable.single().draft!!
        assertEquals(0, BigDecimal("150").compareTo(draft.unitPrice))
    }

    @Test
    fun legacyTradeCostColumnStillImportsAsACharge() {
        val table = CsvTables.parse("Date,Symbol,Type,Quantity,Price,Cost,Currency\n2026-01-10,AAPL,BUY,10,150,2,USD\n")
        val suggested = CsvMappingRules.suggest(table.headers)
        // A bare Cost beside a unit price is ambiguous; the user picks "fees" in the preview.
        val mapping = CsvMappingRules.assignColumn(suggested, CsvField.FEES, suggested.column(CsvField.COST))
        val draft = planImport(Ledger(), table, mapping, DecimalStyle.DOT).importable.single().draft!!
        assertEquals(0, BigDecimal("150").compareTo(draft.unitPrice))
        assertEquals(0, BigDecimal("2").compareTo(draft.fees))
    }

    @Test
    fun delimiterIsChosenFromTheHeaderNotFromADataNote() {
        // 1 header comma vs. 2 semicolons inside a data note: the header must win.
        val table = CsvTables.parse("symbol,note\nAAPL,a;b;c\n")
        assertEquals(',', table.delimiter)
        assertEquals(listOf("symbol", "note"), table.headers)
    }

    @Test
    fun wealthsimpleHoldingsReportIsRecognisedAndMapped() {
        val text = requireNotNull(javaClass.getResource("/wealthsimple/holdings-report.csv")).readText(Charsets.UTF_8)
        val table = CsvTables.parse(text)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.WEALTHSIMPLE_HOLDINGS, profile.source)
        val mapping = CsvMappingRules.suggest(table.headers)
        assertEquals(1, mapping.column(CsvField.SYMBOL))
        assertEquals(3, mapping.column(CsvField.QUANTITY))
        assertEquals(5, mapping.column(CsvField.COST))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)
        assertEquals(CsvSource.WEALTHSIMPLE_HOLDINGS, plan.source)
        assertFalse(plan.needsTypeConfirmation)
        assertEquals(3, plan.importable.size)
        val rows = plan.importable.map { it.draft!! }
        assertEquals("VFV.TO", rows[0].symbol)
        // Book value 1100 / 12.3456 quantity -> per-unit cost, derived not taken as price.
        assertEquals(0, BigDecimal("1100").divide(BigDecimal("12.3456"), java.math.MathContext.DECIMAL128).compareTo(rows[0].unitPrice))
        // A US listing keeps its bare symbol.
        assertEquals("AAPL", rows[1].symbol)
    }

    @Test
    fun wealthsimpleActivityStatementMapsTradesAndSkipsDeposits() {
        val text = requireNotNull(javaClass.getResource("/wealthsimple/activity-statement.csv")).readText(Charsets.UTF_8)
        val table = CsvTables.parse(text)
        val profile = CsvProfiles.detect(table.headers)
        assertEquals(CsvSource.WEALTHSIMPLE_ACTIVITY, profile.source)
        val mapping = CsvMappingRules.suggest(table.headers)
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT, profile = profile)
        assertEquals(CsvSource.WEALTHSIMPLE_ACTIVITY, plan.source)
        // Buy, sell and dividend import; the deposit is skipped rather than imported as a trade.
        assertEquals(3, plan.importable.size)
        assertEquals(TransactionType.BUY, plan.importable[0].draft!!.type)
        assertEquals(TransactionType.SELL, plan.importable[1].draft!!.type)
        assertEquals(TransactionType.DIVIDEND, plan.importable[2].draft!!.type)
        assertTrue(plan.rows.any { CsvIssue.IGNORED_ACTION in it.issues })
        // A Canadian listing gets the Yahoo .TO suffix, a US one stays bare.
        assertEquals("VFV.TO", plan.importable.first().draft!!.symbol)
    }

    @Test
    fun canadianSymbolSuffixFollowsTheExchange() {
        assertEquals("VFV.TO", CsvSymbols.yahoo("VFV", "TSX"))
        assertEquals("ABC.V", CsvSymbols.yahoo("ABC", "TSX-V"))
        assertEquals("XYZ.NE", CsvSymbols.yahoo("XYZ", "NEO"))
        assertEquals("AAPL", CsvSymbols.yahoo("AAPL", "NYSE"))
        // An already-suffixed Yahoo symbol is left alone.
        assertEquals("VFV.TO", CsvSymbols.yahoo("vfv.to", "TSX"))
    }
}
