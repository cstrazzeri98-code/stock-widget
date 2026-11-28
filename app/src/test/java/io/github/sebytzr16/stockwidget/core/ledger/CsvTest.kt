package io.github.sebytzr16.stockwidget.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import io.github.sebytzr16.stockwidget.core.recurring.id

class CsvTest {

    @Test
    fun exportAndImportRoundTripKeepsQuotedFieldsAndAmounts() {
        val note = "Bought, then \"topped up\"\nsecond line"
        val original = Transaction(
            id = "t1",
            symbol = "ABC",
            type = TransactionType.BUY,
            tradeTime = at("2026-01-10", 9, 30),
            quantity = BigDecimal("1.25"),
            unitPrice = BigDecimal("10.50"),
            currency = "USD",
            fees = BigDecimal("0.25"),
            fxRate = BigDecimal("1.08"),
            note = note,
        )
        val exported = CsvExport.encode(listOf(original))
        assertTrue(exported.contains("\"Bought, then \"\"topped up\"\"\nsecond line\""))

        val table = CsvTables.parse(exported)
        assertEquals(',', table.delimiter)
        val mapping = CsvMappingRules.suggest(table.headers)
        assertTrue(mapping.isUsable())
        val plan = planImport(Ledger(), table, mapping, CsvTables.detectDecimalStyle(
            table.rows.flatMap { row -> listOf(row[6], row[7]) },
        ))
        val row = plan.rows.single()
        assertTrue(row.issues.isEmpty())
        assertFalse(row.duplicate)
        val copy = row.toTransaction("copy")!!
        assertEquals(original.symbol, copy.symbol)
        assertEquals(original.type, copy.type)
        assertEquals(original.tradeTime, copy.tradeTime)
        assertEquals(original.currency, copy.currency)
        assertEquals(0, original.quantity!!.compareTo(copy.quantity!!))
        assertEquals(0, original.unitPrice!!.compareTo(copy.unitPrice!!))
        assertEquals(0, original.fees.compareTo(copy.fees))
        assertEquals(0, original.fxRate!!.compareTo(copy.fxRate!!))
        assertEquals(original.note, copy.note)
        assertEquals(TransactionSource.IMPORTED, copy.source)
        assertEquals(TransactionStatus.CONFIRMED, copy.status)
    }

    @Test
    fun reimportingAConfirmedExportIsMarkedDuplicate() {
        val original = buy("1", "ABC", "2026-01-10", "10", "10")
        val table = CsvTables.parse(CsvExport.encode(listOf(original)))
        val plan = plan(table, Ledger(listOf(original)))
        assertTrue(plan.rows.single().duplicate)
        assertTrue(plan.importable.isEmpty())
    }

    @Test
    fun importingAnExportedEstimateIsRefusedInsteadOfConfirmed() {
        val estimate = buy("e1", "ABC", "2026-01-10", "5", "10").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val table = CsvTables.parse(CsvExport.encode(listOf(estimate)))
        val mapping = CsvMappingRules.suggest(table.headers)
        assertEquals(4, mapping.column(CsvField.STATUS))
        val plan = planImport(Ledger(), table, mapping, DecimalStyle.DOT)
        val row = plan.rows.single()
        assertTrue(CsvIssue.UNSUPPORTED_STATUS in row.issues)
        assertTrue(plan.importable.isEmpty())
    }

    @Test
    fun duplicateImportCheckCoversEstimatesSkippedRowsAndTheBatch() {
        val estimate = buy("e1", "ABC", "2026-01-10", "5", "10")
            .copy(source = TransactionSource.ESTIMATED, status = TransactionStatus.ESTIMATED)
        val skipped = buy("s1", "ABC", "2026-01-10", "3", "3")
            .copy(status = TransactionStatus.SKIPPED)
        val ledger = Ledger(listOf(estimate, skipped))
        val repeatedEstimate = buy("i1", "ABC", "2026-01-11", "5", "10")
        val repeatedSkipped = buy("i2", "ABC", "2026-01-10", "3", "3")
        val twice = buy("i3", "ABC", "2026-02-10", "7", "7")

        assertEquals(2, ledger.duplicateImportRows(listOf(repeatedEstimate, repeatedSkipped)).size)
        // A row being reconciled is expected to match its estimate.
        assertTrue(ledger.duplicateImportRows(listOf(repeatedEstimate), setOf("e1")).isEmpty())
        // An unchecked reconcile match is refused even outside the one-day duplicate window.
        val twoDaysLater = buy("i5", "ABC", "2026-01-12", "5", "10")
        assertEquals(listOf("i5"), ledger.duplicateImportRows(listOf(twoDaysLater)).map { it.id })
        // A row repeated inside one batch is written once.
        assertEquals(listOf("i4"), ledger.duplicateImportRows(listOf(twice, twice.copy(id = "i4"))).map { it.id })
    }

    @Test
    fun rejectsSeparatorsThatAreNotValidGrouping() {
        assertNull(CsvNumbers.parse("1,23", DecimalStyle.DOT))
        assertNull(CsvNumbers.parse("1.23", DecimalStyle.COMMA))
        assertNull(CsvNumbers.parse("1,2345", DecimalStyle.DOT))
        assertEquals(BigDecimal("1234.5"), CsvNumbers.parse("1,234.5", DecimalStyle.DOT))
        assertEquals(BigDecimal("1234.5"), CsvNumbers.parse("1.234,5", DecimalStyle.COMMA))

        val rows = plan(
            table("date,symbol,type,quantity,price,currency\n2026-01-10,ABC,BUY,\"1,23\",10,USD\n"),
            Ledger(),
        ).rows
        assertTrue(CsvIssue.BAD_QUANTITY in rows.single().issues)
    }

    @Test
    fun exportUsesDotDecimalsRegardlessOfLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val transaction = Transaction(
                "t1", "ABC", TransactionType.BUY, 0L,
                BigDecimal("12.5"), BigDecimal("3.25"), "EUR", BigDecimal("1.5"),
            )
            val row = CsvExport.row(transaction)
            assertEquals("12.5", row[6])
            assertEquals("3.25", row[7])
            assertEquals(BigDecimal("3.25"), CsvNumbers.parse(row[7], DecimalStyle.DOT))
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun detectsSemicolonAndTabDelimiters() {
        assertEquals(';', CsvTables.detectDelimiter("date;symbol;type\n2026-01-10;ABC;BUY"))
        assertEquals('\t', CsvTables.detectDelimiter("date\tsymbol\ttype\n2026-01-10\tABC\tBUY"))
        assertEquals(',', CsvTables.detectDelimiter("date,symbol,type\n2026-01-10,ABC,BUY"))
        assertEquals(';', CsvTables.detectDelimiter("\"a;b\";c\nd;e"))
    }

    @Test
    fun parsesQuotedCommasAndNewlines() {
        val table = CsvTables.parse("a,b\n\"x,y\",\"line1\nline2\"\n")
        assertEquals(listOf("a", "b"), table.headers)
        assertEquals(listOf("x,y", "line1\nline2"), table.rows.single())
    }

    @Test
    fun detectsCommaAndDotDecimalStyles() {
        assertEquals(DecimalStyle.COMMA, CsvTables.detectDecimalStyle(listOf("1,25", "10,50")))
        assertEquals(DecimalStyle.DOT, CsvTables.detectDecimalStyle(listOf("1.25", "10.50")))
        assertEquals(BigDecimal("1250.50"), CsvNumbers.parse("1.250,50", DecimalStyle.COMMA))
        assertEquals(BigDecimal("1250.50"), CsvNumbers.parse("1,250.50", DecimalStyle.DOT))
        assertNull(CsvNumbers.parse("abc", DecimalStyle.DOT))
    }

    @Test
    fun duplicateRowsAreMarkedAndNotImported() {
        val existing = buy("1", "ABC", "2026-01-10", "10", "10")
        val csv = "date,symbol,type,quantity,price,currency\n2026-01-11,ABC,BUY,10,10,USD\n"
        val plan = plan(table(csv), Ledger(listOf(existing)))
        assertTrue(plan.rows.single().duplicate)
        assertTrue(plan.importable.isEmpty())
    }

    @Test
    fun badRowsCarryPerRowIssues() {
        val csv = "date,symbol,type,quantity,price,currency\n" +
            "nope,ABC,BUY,10,10,USD\n" +
            "2026-01-10,,BUY,10,10,USD\n" +
            "2026-01-10,ABC,WHAT,10,10,USD\n" +
            "2026-01-10,ABC,BUY,twelve,10,USD\n"
        val rows = plan(table(csv), Ledger()).rows
        assertTrue(CsvIssue.BAD_DATE in rows[0].issues)
        assertTrue(CsvIssue.MISSING_SYMBOL in rows[1].issues)
        assertTrue(CsvIssue.UNKNOWN_TYPE in rows[2].issues)
        assertTrue(CsvIssue.BAD_QUANTITY in rows[3].issues)
        assertTrue(rows.all { !it.isImportable })
    }

    @Test
    fun reconcilesAnEstimateWithoutDoubleCounting() {
        val estimate = buy("e1", "ABC", "2026-01-10", "5", "10").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val ledger = Ledger(listOf(estimate))
        val csv = "date,symbol,type,quantity,price,currency\n2026-01-11,ABC,BUY,5,10,USD\n"
        val plan = plan(table(csv), ledger)
        val row = plan.rows.single()
        assertNotNull(row.reconcile)
        assertEquals("e1", row.reconcile!!.id)
        assertFalse(row.duplicate)
        assertEquals(setOf(row.line), plan.defaultReconcileLines)

        val selection = plan.selection(setOf(row.line))
        assertEquals(setOf("e1"), selection.reconcileEstimateIds)
        val updated = ledger.withImport(selection.transactions, selection.reconcileEstimateIds, now = 99)
        val position = ledgerPositions(updated.transactions).getValue("ABC")
        assertEquals(0, BigDecimal("5").compareTo(position.quantity))
        assertEquals(1, updated.transactions.count { it.type == TransactionType.CORRECTION })
    }

    @Test
    fun confirmedRecurringPurchaseIsReconciledInsteadOfDuplicated() {
        val key = OccurrenceKey("plan", LocalDateTime.parse("2026-01-10T09:30"))
        val recurring = buy("recurring:${key.id}", "ABC", "2026-01-10", "5", "10").copy(
            source = TransactionSource.MANUAL,
            status = TransactionStatus.CONFIRMED,
            occurrenceId = key.id,
        )
        val ledger = Ledger(
            transactions = listOf(recurring),
            occurrences = listOf(OccurrenceState(key, TransactionStatus.CONFIRMED, recurring.id)),
        )
        val csv = "date,symbol,type,quantity,price,currency\n2026-01-11,ABC,BUY,5,10,USD\n"
        val plan = plan(table(csv), ledger)
        val row = plan.rows.single()
        assertNotNull(row.reconcile)
        assertEquals(recurring.id, row.reconcile!!.id)
        assertFalse(row.duplicate)
        assertEquals(setOf(row.line), plan.defaultReconcileLines)

        val selection = plan.selection(setOf(row.line))
        assertEquals(key.id, selection.transactions.single().occurrenceId)
        assertTrue(ledger.duplicateImportRows(selection.transactions, selection.reconcileEstimateIds).isEmpty())
        val updated = ledger.withImport(selection.transactions, selection.reconcileEstimateIds, now = 99)
        assertEquals(1, updated.transactions.count { it.type == TransactionType.CORRECTION })
        val replacement = selection.transactions.single()
        assertEquals(replacement.id, updated.occurrences.single().transactionId)
        assertEquals(TransactionStatus.CONFIRMED, updated.occurrences.single().status)
        assertEquals(0, BigDecimal("5").compareTo(ledgerPositions(updated.transactions).getValue("ABC").quantity))

        // The imported replacement is not offered for reconciliation a second time.
        val again = plan(table(csv), updated).rows.single()
        assertNull(again.reconcile)
        assertTrue(again.duplicate)
    }

    @Test
    fun reconcileNeedsSimilarAmountAndSymbol() {
        val estimate = buy("e1", "ABC", "2026-01-10", "5", "10").copy(
            source = TransactionSource.ESTIMATED,
            status = TransactionStatus.ESTIMATED,
        )
        val differentSymbol = plan(table("date,symbol,type,quantity,price,currency\n2026-01-11,XYZ,BUY,5,10,USD\n"), Ledger(listOf(estimate)))
        assertNull(differentSymbol.rows.single().reconcile)

        val differentAmount = plan(table("date,symbol,type,quantity,price,currency\n2026-01-11,ABC,BUY,5,20,USD\n"), Ledger(listOf(estimate)))
        assertNull(differentAmount.rows.single().reconcile)

        val dividend = plan(table("date,symbol,type,quantity,price,currency\n2026-01-11,ABC,DIVIDEND,5,10,USD\n"), Ledger(listOf(estimate)))
        assertNull(dividend.rows.single().reconcile)

        val otherCurrency = plan(table("date,symbol,type,quantity,price,currency\n2026-01-11,ABC,BUY,5,10,EUR\n"), Ledger(listOf(estimate)))
        assertNull(otherCurrency.rows.single().reconcile)
    }

    @Test
    fun csvMappingSurvivesTheSettingsCodec() {
        val settings = Settings(csvMapping = mapOf("DATE" to "Trade date", "SYMBOL" to "Ticker"))
        val decoded = Codec.decodeUser(Codec.encodeUser(UserData(settings = settings)))
        assertEquals(settings.csvMapping, decoded.settings.csvMapping)
        assertEquals(emptyMap<String, String>(), Codec.decodeUser("""{"settings":{}}""").settings.csvMapping)
    }

    private fun plan(table: CsvTable, ledger: Ledger): CsvImportPlan =
        planImport(ledger, table, CsvMappingRules.suggest(table.headers), DecimalStyle.DOT)

    private fun table(csv: String): CsvTable = CsvTables.parse(csv)

    private fun buy(id: String, symbol: String, day: String, quantity: String, price: String) =
        Transaction(
            id, symbol, TransactionType.BUY, at(day, 9, 30),
            quantity.toBigDecimal(), price.toBigDecimal(), "USD", BigDecimal.ZERO,
        )

    private fun at(day: String, hour: Int, minute: Int): Long =
        LocalDate.parse(day).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
