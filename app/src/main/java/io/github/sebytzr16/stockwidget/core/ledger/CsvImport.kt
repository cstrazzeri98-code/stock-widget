package io.github.sebytzr16.stockwidget.core.ledger

import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

enum class CsvField { DATE, SYMBOL, TYPE, QUANTITY, PRICE, COST, CURRENCY, FEES, FX, NOTE, STATUS, EXCHANGE }

enum class DecimalStyle { DOT, COMMA }

data class CsvTable(
    val delimiter: Char,
    val headers: List<String>,
    val rows: List<List<String>>,
    /** 1-based line each row starts on, so a problem names the real file line. */
    val lines: List<Int> = rows.indices.map { it + 2 },
)

data class CsvMapping(val columns: Map<CsvField, Int>) {
    fun column(field: CsvField): Int? = columns[field]

    fun with(field: CsvField, index: Int?): CsvMapping =
        copy(columns = if (index == null) columns - field else columns + (field to index))

    /**
     * A table is usable when it has a date and a symbol. A missing type column does not make it
     * unusable, but the preview then confirms the type instead of silently importing buys.
     */
    fun isUsable(): Boolean = CsvField.DATE in columns && CsvField.SYMBOL in columns

    fun stored(headers: List<String>): Map<String, String> =
        columns.entries.mapNotNull { (field, index) ->
            headers.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { field.name to it }
        }.toMap()

    /** Fields mapped differently from [base]; only these are the user's own overrides. */
    fun overrides(base: CsvMapping): CsvMapping =
        CsvMapping(columns.filter { (field, index) -> base.column(field) != index })
}

enum class CsvIssue {
    MISSING_SYMBOL,
    UNKNOWN_TYPE,
    BAD_DATE,
    BAD_QUANTITY,
    BAD_PRICE,
    BAD_FEES,
    BAD_FX,
    MISSING_AMOUNT,
    BAD_COST,
    /** The row carries a non-confirmed status (an estimate, pending or skipped export row). */
    UNSUPPORTED_STATUS,
    /** A cash transfer or similar action the ledger has no record for; it is skipped. */
    IGNORED_ACTION,
}

/** One staged file row. Nothing is written until the caller commits the preview. */
data class CsvImportRow(
    /** 1-based line in the file, header included. */
    val line: Int,
    val draft: TransactionDraft?,
    val issues: List<CsvIssue>,
    val duplicate: Boolean = false,
    val reconcile: Transaction? = null,
) {
    val isImportable: Boolean get() = issues.isEmpty() && !duplicate && draft != null

    fun toTransaction(id: String = UUID.randomUUID().toString(), occurrenceId: String? = null): Transaction? =
        draft?.toTransaction(
            id,
            source = TransactionSource.IMPORTED,
            status = TransactionStatus.CONFIRMED,
            occurrenceId = occurrenceId,
        )
}

/** Where a table likely came from, so the preview can name it and apply its quirks. */
enum class CsvSource {
    GENERIC,
    STOCK_WIDGET,
    WEALTHSIMPLE_HOLDINGS,
    WEALTHSIMPLE_ACTIVITY,
    QUESTRADE,
    INTERACTIVE_BROKERS,
    TD_DIRECT_INVESTING,
    RBC_DIRECT_INVESTING,
    YAHOO_PORTFOLIO,
}

data class CsvImportPlan(
    val rows: List<CsvImportRow>,
    val mapping: CsvMapping,
    val delimiter: Char,
    val decimalStyle: DecimalStyle,
    val source: CsvSource = CsvSource.GENERIC,
    /** The type applied to every row when the file has no type column, once the user picks one. */
    val assumedType: TransactionType? = null,
    /** No type column and the rows cannot be inferred: the preview must ask for a type first. */
    val needsTypeConfirmation: Boolean = false,
) {
    val importable: List<CsvImportRow> get() = rows.filter { it.isImportable }

    /** The confirm button is enabled only when the type is settled and at least one row can be written. */
    val canImport: Boolean get() = importable.isNotEmpty() && !needsTypeConfirmation

    /** Estimate matches proposed for reconciliation; the preview pre-selects these rows. */
    val defaultReconcileLines: Set<Int>
        get() = importable.filter { it.reconcile != null }.map { it.line }.toSet()
}

data class CsvImportSelection(val transactions: List<Transaction>, val reconcileEstimateIds: Set<String>)

/**
 * How a table is read beyond its column mapping: which product it came from, the date to use when
 * a snapshot has no date column, whether a bare symbol needs a Yahoo exchange suffix, and the type
 * assumed for rows of a file that has no type column.
 */
data class CsvProfile(
    val source: CsvSource = CsvSource.GENERIC,
    /** Applied to every row when the file has no usable date column (a holdings snapshot). */
    val fillDate: Long? = null,
    /** Append the Yahoo suffix for a bare Canadian listing (VFV -> VFV.TO). */
    val mapSymbols: Boolean = false,
    /**
     * A bare symbol on a CAD row is a Canadian listing (TD/RBC exports carry no exchange
     * column). A symbol that already has a suffix is left alone, so this is safe to combine
     * with files whose Canadian listings are already Yahoo-shaped.
     */
    val mapCanadianCurrency: Boolean = false,
    /** The single type for a file without a type column; the preview may ask the user to pick. */
    val assumedType: TransactionType = TransactionType.BUY,
    /** The file's rows are known to be this kind (a holdings report is opening balances). */
    val typeIsKnown: Boolean = false,
    /** The broker writes fees and commissions as negative cash outflows; take their size. */
    val feesAreCharges: Boolean = false,
    /**
     * Columns the preset knows better than the generic keyword rules (a broker's "Gross Amount"
     * is not a quantity, "Buy/Sell" is the side). Applied on top of the suggested mapping.
     */
    val columns: Map<CsvField, Int> = emptyMap(),
    /** The COST column is a net cash amount that already includes fees. */
    val costIncludesFees: Boolean = false,
    /** A separate time-of-day column combined with the date (IBKR "Trade Time"). */
    val timeColumn: Int? = null,
    /** A secondary date column read when the primary date is blank (Yahoo snapshot "Date"). */
    val dateFallbackColumn: Int? = null,
    /** A secondary currency column read when the primary currency is blank (RBC "Total Currency"). */
    val currencyFallbackColumn: Int? = null,
    /** A broker-specific action column read when the generic type is blank (Questrade "Activity Type"). */
    val typeFallbackColumn: Int? = null,
    /** A detail-level column; aggregate rows ("ORDER", "SUMMARY") are skipped. */
    val detailColumn: Int? = null,
    /** The broker execution/transaction id, used to keep identical fills apart. */
    val brokerRefColumn: Int? = null,
) {
    /** Overlay the preset's known columns onto a suggested mapping; a user's later edit still wins. */
    fun withColumns(mapping: CsvMapping): CsvMapping =
        if (columns.isEmpty()) mapping else CsvMapping(mapping.columns + columns)

    /**
     * Layer the mapping the preview uses: generic guesses, then the preset's known columns, then
     * the user's saved overrides. A saved manual mapping must beat a preset default.
     */
    fun mapping(suggested: CsvMapping, stored: CsvMapping = CsvMapping(emptyMap())): CsvMapping {
        val mapping = CsvMapping(withColumns(suggested).columns + stored.columns)
        val cost = mapping.column(CsvField.COST)
        if (cost == null || cost != mapping.column(CsvField.FEES)) return mapping
        return if (stored.column(CsvField.FEES) == cost && stored.column(CsvField.COST) != cost) {
            mapping.with(CsvField.COST, null)
        } else {
            mapping.with(CsvField.FEES, null)
        }
    }
}

/** Builds the staged preview from a parsed table and the current ledger. */
fun planImport(
    ledger: Ledger,
    table: CsvTable,
    mapping: CsvMapping,
    decimalStyle: DecimalStyle,
    zone: ZoneId = ZoneId.systemDefault(),
    profile: CsvProfile = CsvProfile(),
): CsvImportPlan {
    // Every trade row counts for duplicate detection, not only confirmed ones: importing an
    // exported estimate or skipped row back must not create a second, confirmed copy of it.
    val existing = ledger.transactions.filter { it.type != TransactionType.CORRECTION }
    // A confirmed purchase that came from a recurring plan is still the app's record of that
    // occurrence, so a broker row may replace it and keep its plan link instead of being
    // rejected as a duplicate. An already imported row is not proposed again.
    val recurring = ledger.transactions.filter { it.isReconcilable }
    val reversed = ledger.transactions.filter { it.type == TransactionType.CORRECTION }
        .mapNotNull { it.reversedId }.toSet()
    val typeColumn = mapping.column(CsvField.TYPE)
    val rows = mutableListOf<CsvImportRow>()
    val seenInFile = mutableListOf<Transaction>()
    var inferredType = false
    table.rows.forEachIndexed { index, cells ->
        if (cells.all { it.isBlank() }) return@forEachIndexed
        val line = table.lines.getOrElse(index) { index + 2 }
        fun cell(field: CsvField): String? =
            mapping.column(field)?.let { cells.getOrNull(it)?.trim() }?.takeIf { it.isNotEmpty() }

        // A preset-internal column the mapping dialog does not expose (time, fallbacks, ids).
        fun raw(index: Int?): String? =
            index?.let { cells.getOrNull(it)?.trim() }?.takeIf { it.isNotEmpty() }

        val rawSymbol = cell(CsvField.SYMBOL).orEmpty()
        val currency = (cell(CsvField.CURRENCY) ?: raw(profile.currencyFallbackColumn))
            ?.let(::normalizeCurrency).orEmpty()
        val symbol = when {
            rawSymbol.isBlank() -> ""
            // A CAD row's explicit exchange wins; with none it is a Canadian listing (TD/RBC).
            profile.mapCanadianCurrency && currency.equals("CAD", ignoreCase = true) ->
                CsvSymbols.yahoo(rawSymbol, cell(CsvField.EXCHANGE) ?: "TSX")
            profile.mapSymbols -> CsvSymbols.yahoo(rawSymbol, cell(CsvField.EXCHANGE))
            else -> rawSymbol.uppercase(Locale.ROOT)
        }
        // A snapshot's rows may omit the date; use its own snapshot date first, then the import
        // day, so a reimport does not move the row outside the duplicate window.
        val primaryDate = cell(CsvField.DATE)
        val timeText = raw(profile.timeColumn)
        val tradeTime = when {
            primaryDate != null -> CsvTimes.parse(primaryDate, zone, timeText)
            else -> raw(profile.dateFallbackColumn)?.let { CsvTimes.parse(it, zone, timeText) }
                ?: profile.fillDate
        }
        val quantityText = cell(CsvField.QUANTITY)
        val priceText = cell(CsvField.PRICE)
        val costText = cell(CsvField.COST)
        val feesText = cell(CsvField.FEES)
        val fxText = cell(CsvField.FX)
        val rawQuantity = quantityText?.let { CsvNumbers.parse(it, decimalStyle) }
        val price = priceText?.let { CsvNumbers.parse(it, decimalStyle) }
        val cost = costText?.let { CsvNumbers.parse(it, decimalStyle) }
        val parsedFees = feesText?.let { CsvNumbers.parse(it, decimalStyle) }
        // Some brokers write a commission as a negative cash flow; the ledger stores its size.
        val fees = if (profile.feesAreCharges) parsedFees?.abs() else parsedFees
        val fx = fxText?.let { CsvNumbers.parse(it, decimalStyle) }
        val status = CsvStatuses.parse(cell(CsvField.STATUS))
        // A broker action column is read first, then the broker-specific fallback column.
        val action = cell(CsvField.TYPE) ?: raw(profile.typeFallbackColumn)
        // A signed quantity or amount lets a file without a type column say buy or sell by itself.
        val inferred = if (typeColumn == null) {
            when {
                rawQuantity != null && rawQuantity.signum() < 0 -> TransactionType.SELL
                cost != null && cost.signum() < 0 -> TransactionType.SELL
                else -> null
            }
        } else null
        // Without a TYPE column, the broker's action fallback is the only explicit type word.
        val fallbackType = if (typeColumn == null) CsvTypes.parse(raw(profile.typeFallbackColumn)) else null
        if (inferred != null || fallbackType != null) inferredType = true
        // Aggregate detail rows (order/summary) would double count the executions they summarize.
        val detail = raw(profile.detailColumn)?.uppercase(Locale.ROOT)?.replace(' ', '_')
        val ignored = CsvTypes.isCashMove(action) || (detail != null && detail in SKIPPED_DETAILS)
        // A type column wins; without one, the fallback word or a signed quantity decides, then
        // the assumed type.
        val type = when {
            typeColumn != null -> CsvTypes.parse(action)
            fallbackType != null -> fallbackType
            inferred != null -> inferred
            else -> profile.assumedType
        }
        // A broker may sign-encode a sell (Questrade, IBKR); the ledger stores a positive size.
        val quantity = if (type == TransactionType.SELL) rawQuantity?.abs() else rawQuantity
        // "Cost"/"Book cost" is the whole position cost; derive the per-unit price from it. Net
        // cash already includes the commission, so take it back out before dividing.
        val unitPrice = when {
            price != null -> price
            cost != null && quantity != null && quantity.signum() > 0 -> {
                val basis = if (profile.costIncludesFees) {
                    // A buy's net cash is gross plus fees; a sell's is gross less fees.
                    val net = if (type == TransactionType.SELL) {
                        cost.abs() + (fees ?: BigDecimal.ZERO)
                    } else {
                        cost.abs() - (fees ?: BigDecimal.ZERO)
                    }
                    net.max(BigDecimal.ZERO)
                } else {
                    cost.abs()
                }
                basis.divide(quantity, MathContext.DECIMAL128)
            }
            // A cash dividend or a standalone fee row carries its amount in the COST column.
            cost != null && (type == TransactionType.DIVIDEND || type == TransactionType.FEE) ->
                cost.abs()
            else -> null
        }
        val issues = mutableListOf<CsvIssue>()
        if (symbol.isBlank()) issues += CsvIssue.MISSING_SYMBOL
        if (ignored) issues += CsvIssue.IGNORED_ACTION
        if (!ignored && type == null) issues += CsvIssue.UNKNOWN_TYPE
        // Corrections are generated by the ledger itself and never imported from a file.
        if (type == TransactionType.CORRECTION) issues += CsvIssue.UNKNOWN_TYPE
        // An import always writes confirmed executions; never silently confirm someone's plan.
        if (status != null && status != TransactionStatus.CONFIRMED) issues += CsvIssue.UNSUPPORTED_STATUS
        if (tradeTime == null) issues += CsvIssue.BAD_DATE
        if (quantityText != null && rawQuantity == null) issues += CsvIssue.BAD_QUANTITY
        if (priceText != null && price == null) issues += CsvIssue.BAD_PRICE
        if (costText != null && cost == null) issues += CsvIssue.BAD_COST
        if (feesText != null && (fees == null || fees.signum() < 0)) issues += CsvIssue.BAD_FEES
        if (fxText != null && (fx == null || fx.signum() <= 0)) issues += CsvIssue.BAD_FX

        val draft = if (symbol.isNotBlank() && type != null && tradeTime != null && !ignored) {
            TransactionDraft(
                symbol = symbol,
                type = type,
                tradeTime = tradeTime,
                quantity = quantity,
                unitPrice = unitPrice,
                currency = currency,
                fees = fees ?: BigDecimal.ZERO,
                fxRate = fx,
                note = cell(CsvField.NOTE),
                brokerRef = raw(profile.brokerRefColumn),
            )
        } else null
        if (draft != null) {
            draft.errors().forEach { error ->
                val issue = when (error) {
                    TransactionDraftError.SYMBOL_REQUIRED -> CsvIssue.MISSING_SYMBOL
                    TransactionDraftError.QUANTITY_REQUIRED,
                    TransactionDraftError.QUANTITY_POSITIVE -> CsvIssue.BAD_QUANTITY
                    TransactionDraftError.PRICE_REQUIRED -> CsvIssue.MISSING_AMOUNT
                    TransactionDraftError.PRICE_NEGATIVE -> CsvIssue.BAD_PRICE
                    TransactionDraftError.FEES_NEGATIVE -> CsvIssue.BAD_FEES
                    TransactionDraftError.FX_INVALID -> CsvIssue.BAD_FX
                    TransactionDraftError.AMOUNT_REQUIRED -> CsvIssue.MISSING_AMOUNT
                    // A broker file may omit the currency; the ledger accepts a blank one.
                    TransactionDraftError.CURRENCY_REQUIRED -> null
                }
                if (issue != null && issue !in issues) issues += issue
            }
        }
        val candidate = draft?.takeIf { issues.isEmpty() }
        val reconcile = candidate?.let { findEstimate(recurring, it, reversed) }
        // A row matched to an estimate is a reconciliation, not a duplicate: the estimate is
        // reversed in the same commit. Any other repeat of an existing live row is a duplicate.
        val duplicate = candidate != null && reconcile == null &&
            (existing.any { isDuplicate(it, candidate) || (it.isOpenEstimate && matchesEstimate(it, candidate)) } ||
                seenInFile.any { isDuplicate(it, candidate) })
        if (candidate != null) candidate.toTransaction("file-$index")?.let { seenInFile += it }
        rows += CsvImportRow(line, draft, issues, duplicate, reconcile)
    }
    // Without a type column that the rows themselves can decide, do not silently import as buys:
    // the preview must show why and let the user pick the type before confirming.
    val needsTypeConfirmation = typeColumn == null && !inferredType && !profile.typeIsKnown &&
        rows.any { it.draft != null || it.issues.isNotEmpty() }
    return CsvImportPlan(
        rows = rows,
        mapping = mapping,
        delimiter = table.delimiter,
        decimalStyle = decimalStyle,
        source = profile.source,
        assumedType = if (typeColumn == null) profile.assumedType else null,
        needsTypeConfirmation = needsTypeConfirmation,
    )
}

/** The rows the user chose to import, plus the estimates to reverse in the same commit. */
fun CsvImportPlan.selection(
    reconcileLines: Set<Int>,
    idFactory: () -> String = { UUID.randomUUID().toString() },
): CsvImportSelection {
    val chosen = importable
    return CsvImportSelection(
        transactions = chosen.mapNotNull { row ->
            val occurrenceId = row.reconcile?.occurrenceId?.takeIf { row.line in reconcileLines }
            row.toTransaction(idFactory(), occurrenceId)
        },
        reconcileEstimateIds = chosen.filter { it.line in reconcileLines }
            .mapNotNull { it.reconcile?.id }.toSet(),
    )
}

/**
 * Rows that already exist in this ledger (confirmed, estimated, pending or skipped) or that
 * repeat an earlier row of the same batch. The repository re-runs this at commit time so a
 * stale preview cannot write a second copy. Rows being reconciled are passed in [ignoreIds].
 */
fun Ledger.duplicateImportRows(rows: List<Transaction>, ignoreIds: Set<String> = emptySet()): List<Transaction> {
    val existing = transactions.filter { it.type != TransactionType.CORRECTION && it.id !in ignoreIds }
    val accepted = mutableListOf<Transaction>()
    val duplicates = mutableListOf<Transaction>()
    for (row in rows) {
        // Rows matched to an open estimate are refused too unless the commit reconciles them
        // (they are excluded through [ignoreIds]); an unchecked proposal must not double count.
        val repeat = (existing + accepted).any {
            isDuplicate(it, row) || (it.isOpenEstimate && matchesEstimate(it, row))
        }
        if (repeat) duplicates += row else accepted += row
    }
    return duplicates
}

private fun isDuplicate(existing: Transaction, draft: TransactionDraft): Boolean =
    isDuplicate(existing, draft.symbol, draft.type, draft.quantity, draft.unitPrice, draft.tradeTime, draft.brokerRef)

private fun isDuplicate(existing: Transaction, candidate: Transaction): Boolean =
    isDuplicate(
        existing,
        candidate.symbol,
        candidate.type,
        candidate.quantity,
        candidate.unitPrice,
        candidate.tradeTime,
        candidate.brokerRef,
    )

private fun isDuplicate(
    existing: Transaction,
    symbol: String,
    type: TransactionType,
    quantity: BigDecimal?,
    unitPrice: BigDecimal?,
    tradeTime: Long,
    brokerRef: String?,
): Boolean {
    // A broker execution id is decisive when both rows have one: two identical fills with
    // different ids are distinct trades, while the same id is a reimport of the same execution.
    if (!brokerRef.isNullOrBlank() && !existing.brokerRef.isNullOrBlank()) {
        return existing.brokerRef == brokerRef
    }
    if (existing.symbol != symbol || existing.type != type) return false
    if (abs(ChronoUnit.DAYS.between(existing.localDate(), localDate(tradeTime))) > 1) return false
    return sameNumber(existing.quantity, quantity) && sameNumber(existing.unitPrice, unitPrice)
}

private val Transaction.isOpenEstimate: Boolean
    get() = status == TransactionStatus.ESTIMATED || status == TransactionStatus.PENDING

/**
 * A row a CSV import may replace: an open estimate, or the app's confirmed record of a recurring
 * occurrence (which keeps its plan link). An already imported row is never replaced again.
 */
private val Transaction.isReconcilable: Boolean
    get() = isOpenEstimate ||
        (occurrenceId != null && status == TransactionStatus.CONFIRMED && source != TransactionSource.IMPORTED)

private fun findEstimate(existing: List<Transaction>, draft: TransactionDraft, reversed: Set<String>): Transaction? =
    existing.filter { t -> t.isReconcilable && t.id !in reversed && matchesEstimate(t, draft) }
        .minByOrNull { abs(ChronoUnit.DAYS.between(it.localDate(), draft.localDate())) }

/** A row can replace an estimate only when the trade itself (not just the cash) lines up. */
private fun matchesEstimate(t: Transaction, draft: TransactionDraft): Boolean =
    t.symbol == draft.symbol &&
        // A buy estimate must never be replaced by a dividend or a trade in another currency.
        t.type == draft.type &&
        compatibleCurrency(t.currency, draft.currency) &&
        abs(ChronoUnit.DAYS.between(t.localDate(), draft.localDate())) <= 3 &&
        similarAmount(t.quantity, t.unitPrice, draft.quantity, draft.unitPrice)

private fun matchesEstimate(t: Transaction, row: Transaction): Boolean =
    t.symbol == row.symbol &&
        t.type == row.type &&
        compatibleCurrency(t.currency, row.currency) &&
        abs(ChronoUnit.DAYS.between(t.localDate(), row.localDate())) <= 3 &&
        similarAmount(t.quantity, t.unitPrice, row.quantity, row.unitPrice)

private fun compatibleCurrency(existing: String, draft: String): Boolean =
    existing.isBlank() || draft.isBlank() || existing.equals(draft, ignoreCase = true)

private fun similarAmount(
    estimateQuantity: BigDecimal?,
    estimatePrice: BigDecimal?,
    actualQuantity: BigDecimal?,
    actualPrice: BigDecimal?,
): Boolean {
    val estimate = amountOf(estimateQuantity, estimatePrice)
    val actual = amountOf(actualQuantity, actualPrice)
    return when {
        estimate != null && actual != null -> {
            val scale = maxOf(estimate.abs(), actual.abs())
            (estimate - actual).abs() <= scale * BigDecimal("0.05")
        }
        estimateQuantity != null && actualQuantity != null -> {
            val scale = maxOf(estimateQuantity.abs(), actualQuantity.abs())
            (estimateQuantity - actualQuantity).abs() <= scale * BigDecimal("0.05")
        }
        else -> false
    }
}

private fun amountOf(quantity: BigDecimal?, price: BigDecimal?): BigDecimal? = when {
    quantity != null && price != null -> quantity * price
    price != null -> price
    else -> null
}

private fun sameNumber(a: BigDecimal?, b: BigDecimal?): Boolean =
    if (a == null || b == null) a == b else a.compareTo(b) == 0

private fun Transaction.localDate(): LocalDate = localDate(tradeTime)

private fun TransactionDraft.localDate(): LocalDate = localDate(tradeTime)

private fun localDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private fun normalizeCurrency(raw: String): String = when {
    raw.equals("GBp", ignoreCase = true) || raw.equals("GBX", ignoreCase = true) -> "GBp"
    else -> raw.uppercase(Locale.ROOT)
}

/** CSV parsing, delimiter and decimal-style detection. */
object CsvTables {

    fun parse(text: String, delimiter: Char? = null): CsvTable {
        val body = text.removePrefix("\uFEFF")
        val sep = delimiter ?: detectDelimiter(body)
        val records = readRecords(body, sep)
        val headerIndex = headerIndex(records)
        val header = records.getOrNull(headerIndex)
        // Blank rows are kept so a reported line number matches the file; planImport skips them.
        val rows = records.drop(headerIndex + 1)
        return CsvTable(
            delimiter = sep,
            headers = header?.cells.orEmpty(),
            rows = rows.map { it.cells },
            lines = rows.map { it.line },
        )
    }

    /**
     * Text exports often start with an account name or a title line. The header is the first
     * record whose cells match at least two known fields; without one, the first non-blank
     * record is treated as the header so the preview can show what was read.
     */
    private fun headerIndex(records: List<ParsedRecord>): Int {
        var firstNonBlank = -1
        // Take the first plausible header, not the highest-scoring one: a later section header
        // (an IBKR Activity Statement has several) would otherwise discard every row before it.
        for ((index, record) in records.withIndex().take(HEADER_SCAN)) {
            if (record.cells.all { it.isBlank() }) continue
            if (firstNonBlank < 0) firstNonBlank = index
            if (CsvMappingRules.suggest(record.cells).columns.size >= 2) return index
        }
        return firstNonBlank.coerceAtLeast(0)
    }

    private const val HEADER_SCAN = 20

    /**
     * The separator that splits the header record into the most fields. Only the header record is
     * scored, so a data line full of semicolons inside a note cannot outvote the real commas, and a
     * title line before the header (which has no separators) does not force a fallback.
     */
    fun detectDelimiter(text: String): Char {
        val candidates = listOf(',', ';', '\t')
        val counts = candidates.associateWith { delimiter ->
            val records = readRecords(text, delimiter)
            val header = records.getOrNull(headerIndex(records)) ?: return@associateWith 0
            (header.cells.size - 1).coerceAtLeast(0)
        }
        val best = counts.maxOf { it.value }
        if (best <= 0) return ','
        return candidates.first { counts.getValue(it) == best }
    }

    fun detectDecimalStyle(values: List<String>): DecimalStyle {
        var dot = 0
        var comma = 0
        for (raw in values) {
            val value = raw.trim()
            if (value.isEmpty()) continue
            val hasDot = '.' in value
            val hasComma = ',' in value
            when {
                hasDot && hasComma -> if (value.lastIndexOf('.') > value.lastIndexOf(',')) dot++ else comma++
                // A leading zero ("0.125") is a decimal fraction, never a thousands grouping.
                hasComma -> if (!value.startsWith("0,") && !value.startsWith("-0,") &&
                    GROUPED_COMMA.matches(value)
                ) dot++ else comma++
                hasDot -> if (!value.startsWith("0.") && !value.startsWith("-0.") &&
                    GROUPED_DOT.matches(value)
                ) comma++ else dot++
            }
        }
        return if (comma > dot) DecimalStyle.COMMA else DecimalStyle.DOT
    }

    private val GROUPED_COMMA = Regex("""^-?\d{1,3}(,\d{3})+$""")
    private val GROUPED_DOT = Regex("""^-?\d{1,3}(\.\d{3})+$""")

    private class ParsedRecord(val cells: List<String>, val line: Int)

    private fun readRecords(text: String, delimiter: Char): List<ParsedRecord> {
        val records = mutableListOf<ParsedRecord>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var started = false
        // The line the current record begins on; a quoted field may span several lines.
        var recordLine = 1
        var line = 1
        var i = 0
        fun endField() {
            row += field.toString()
            field.clear()
            started = false
        }
        fun endRow() {
            endField()
            records += ParsedRecord(row, recordLine)
            row = mutableListOf()
            recordLine = line
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                    field.append('"'); i++
                }
                quoted && c == '"' -> quoted = false
                quoted -> {
                    if (c == '\n') line++
                    field.append(c)
                }
                c == '"' && field.isEmpty() && !started -> {
                    quoted = true
                    started = true
                }
                c == delimiter -> endField()
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    line++
                    endRow()
                }
                else -> {
                    field.append(c)
                    started = true
                }
            }
            i++
        }
        if (field.isNotEmpty() || started || row.isNotEmpty()) endRow()
        return records
    }
}

object CsvNumbers {
    private val CURRENCY_NOISE = setOf('\'', '\u20AC', '$', '\u00A3', '\u00A5', '\u20B9', '\u20A6')

    // The decimal separator is the style's separator; the other one may only appear as a
    // 3-digit grouping. Anything else ("1,23" in a dot-style column) is rejected, not guessed.
    private val DOT_STYLE = Regex("""^(?:\d+(?:\.\d+)?|\d{1,3}(?:,\d{3})+(?:\.\d+)?)$""")
    private val COMMA_STYLE = Regex("""^(?:\d+(?:,\d+)?|\d{1,3}(?:\.\d{3})+(?:,\d+)?)$""")
    // A plain scientific literal as a spreadsheet writes it (1E+2); never a grouped value.
    private val EXPONENT = Regex("""^(\d+(?:\.\d+)?)[Ee]([+-]?\d+)$""")

    fun parse(text: String, style: DecimalStyle): BigDecimal? {
        var value = text.trim()
        if (value.isEmpty()) return null
        var negative = false
        if (value.startsWith("(") && value.endsWith(")")) {
            negative = true
            value = value.substring(1, value.length - 1)
        }
        value = value.filterNot { it.isWhitespace() || it in CURRENCY_NOISE }
        if (value.startsWith("+")) value = value.substring(1)
        if (value.startsWith("-")) {
            negative = !negative
            value = value.substring(1)
        }
        // TD writes whole shares in scientific notation (1E+2 for 100). Such a value uses the
        // dot for its mantissa regardless of the file's style, so parse it directly.
        EXPONENT.matchEntire(value)?.let { match ->
            val mantissa = match.groupValues[1].toBigDecimalOrNull() ?: return null
            val exponent = match.groupValues[2].toIntOrNull() ?: return null
            if (exponent < 0 || exponent > 20) return null
            val plain = mantissa.movePointRight(exponent).stripTrailingZeros().toPlainString()
            if (!NumericText.isFiniteNumber(plain)) return null
            val value = plain.toBigDecimalOrNull() ?: return null
            return if (negative) value.negate() else value
        }
        val normalized = when (style) {
            DecimalStyle.DOT -> {
                if (!DOT_STYLE.matches(value)) return null
                value.replace(",", "")
            }
            DecimalStyle.COMMA -> {
                if (!COMMA_STYLE.matches(value)) return null
                value.replace(".", "").replace(',', '.')
            }
        }
        if (!NumericText.isFiniteNumber(normalized)) return null
        val result = normalized.toBigDecimalOrNull() ?: return null
        return if (negative) result.negate() else result
    }
}

object CsvTimes {
    // uuuu + STRICT so an impossible date ("31-Feb-2026") fails instead of silently rolling over.
    private fun pattern(value: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(value, Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

    private val dateTimePatterns = listOf(
        pattern("uuuu-MM-dd HH:mm:ss"),
        pattern("uuuu-MM-dd HH:mm"),
        pattern("uuuu/MM/dd HH:mm:ss"),
        pattern("uuuu/MM/dd HH:mm"),
    )
    private val datePatterns = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        pattern("uuuu/MM/dd"),
        // Compact and Canadian broker forms: 20240115, 29-Sep-2026, 29 Sep 2026, Sep 29, 2026.
        DateTimeFormatter.BASIC_ISO_DATE,
        pattern("d-MMM-uuuu"),
        pattern("d MMM uuuu"),
        pattern("MMM d, uuuu"),
        pattern("M/d/uuuu"),
    )
    private val timePatterns = listOf(
        pattern("HH:mm:ss"),
        pattern("HH:mm"),
        pattern("H:mm:ss"),
        pattern("H:mm"),
        pattern("HHmmss"),
        pattern("HHmm"),
    )

    /** Parses a date, folding in a separate time-of-day column when one is supplied. */
    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault(), time: String? = null): Long? {
        val base = parseDate(text, zone) ?: return null
        if (time.isNullOrBlank()) return base
        val clock = parseTime(time) ?: return base
        val day = Instant.ofEpochMilli(base).atZone(zone).toLocalDate()
        return LocalDateTime.of(day, clock).atZone(zone).toInstant().toEpochMilli()
    }

    fun parseTime(text: String): LocalTime? {
        val value = text.trim()
        if (value.isEmpty()) return null
        for (pattern in timePatterns) {
            runCatching { return LocalTime.parse(value, pattern) }
        }
        return null
    }

    private fun parseDate(text: String, zone: ZoneId): Long? {
        val value = text.trim()
        if (value.isEmpty()) return null
        runCatching { return Instant.parse(value).toEpochMilli() }
        runCatching { return LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli() }
        for (pattern in dateTimePatterns) {
            runCatching {
                return LocalDateTime.parse(value, pattern).atZone(zone).toInstant().toEpochMilli()
            }
        }
        for (pattern in datePatterns) {
            runCatching {
                return LocalDate.parse(value, pattern).atStartOfDay(zone).toInstant().toEpochMilli()
            }
        }
        return null
    }
}

/** IBKR "Level of Detail" values that aggregate executions; importing them would double count. */
private val SKIPPED_DETAILS = setOf(
    "ORDER", "ORDERS", "SUMMARY", "ASSET_SUMMARY", "SYMBOL_SUMMARY", "TOTAL", "TOTALS",
)

object CsvTypes {
    fun parse(text: String?): TransactionType? {
        val value = text?.trim()?.uppercase(Locale.ROOT)?.replace(' ', '_') ?: return null
        return when (value) {
            "" -> null
            "BUY", "BOUGHT", "PURCHASE", "PURCHASED" -> TransactionType.BUY
            // Opening or closing a short or an option is not an ordinary share trade the ledger
            // can replay, so those words stay unrecognised and the row is reported instead.
            "SELL", "SOLD", "SALE", "SELL_TO_CLOSE" -> TransactionType.SELL
            "DIV", "DIVIDEND", "DIVIDENDS",
            "REINVEST", "REINVESTED", "DRIP", "REINVESTED_DIVIDEND", "DIVIDEND_REINVESTED" ->
                TransactionType.DIVIDEND
            "FEE", "FEES", "COMMISSION", "CHARGE" -> TransactionType.FEE
            "SPLIT", "STOCK_SPLIT" -> TransactionType.SPLIT
            "OPENING_BALANCE", "OPENING", "START" -> TransactionType.OPENING_BALANCE
            "CORRECTION", "REVERSAL" -> TransactionType.CORRECTION
            "POSITION_ADJUSTMENT", "ADJUSTMENT" -> TransactionType.POSITION_ADJUSTMENT
            else -> null
        }
    }

    /** Cash moves a broker lists next to trades; the ledger has no cash account, so they are skipped. */
    fun isCashMove(text: String?): Boolean {
        val value = text?.trim()?.uppercase(Locale.ROOT)?.replace(' ', '_') ?: return false
        if (value.isEmpty()) return false
        // "Transfer In", "FX Conversion" and similar compound words reduce to their head token.
        return value in CASH_MOVES || value.substringBefore('_') in CASH_MOVES
    }

    private val CASH_MOVES = setOf(
        "DEPOSIT", "DEPOSITS", "WITHDRAWAL", "WITHDRAWALS", "WITHDRAW",
        "TRANSFER", "TRANSFERS", "CONTRIBUTION", "CONTRIBUTIONS",
        "EFT", "WIRE", "JOURNAL", "INTEREST", "FUNDING", "FX", "CONVERSION",
    )
}

/** Yahoo symbols for a broker export: a Canadian listing gets the exchange suffix. */
object CsvSymbols {
    // Exchange suffixes a Yahoo symbol already carries; anything else after a dot is the broker's
    // share-class separator (RCI.B), which Yahoo writes with a dash (RCI-B.TO).
    private val YAHOO_SUFFIXES = setOf("TO", "V", "NE", "CN", "L", "O", "N", "PK", "DE", "F", "PA", "AS", "HK", "SI", "AX")

    fun yahoo(symbol: String, exchange: String?): String {
        val value = symbol.trim().uppercase(Locale.ROOT)
        if (value.isEmpty()) return value
        val dot = value.lastIndexOf('.')
        val alreadySuffixed = dot > 0 && value.substring(dot + 1) in YAHOO_SUFFIXES
        val normalized = if (dot < 0 || alreadySuffixed) value else value.replace('.', '-')
        val listing = exchange?.uppercase(Locale.ROOT)?.filter { it.isLetterOrDigit() }.orEmpty()
        val suffix = when (listing) {
            "TSX", "TSE", "TORONTO", "TORONTOSTOCKEXCHANGE", "CDN", "CA", "CAN", "CANADA" -> ".TO"
            "TSXV", "VENTURE", "TSXVENTURE", "TSXVENTUREEXCHANGE", "CVE", "CDNX" -> ".V"
            "NEO", "NEOEXCHANGE", "CBOE", "CBOECA", "CBOECANADA" -> ".NE"
            else -> return normalized
        }
        return if (alreadySuffixed) normalized else normalized + suffix
    }
}

/**
 * Recognises the supported broker exports by their header names. Every layout is partly
 * unverified across broker revisions, so matching is case-insensitive, tolerant of a missing
 * column, and accepts the common header variants noted in docs/research/broker-csv-presets.md.
 * An unrecognised file falls back to the generic profile.
 */
object CsvProfiles {
    fun detect(headers: List<String>, today: Long = System.currentTimeMillis()): CsvProfile {
        val normalized = headers.map(::normalizeHeader)
        val h = normalized.toSet()
        fun column(vararg names: String): Int? {
            // Prefer the first named variant that exists, not the earliest column: a "Trade Date"
            // beats a snapshot "Date" even when the snapshot column comes first in the file.
            for (name in names) {
                val index = normalized.indexOf(normalizeHeader(name))
                if (index >= 0) return index
            }
            return null
        }
        // A Stock Widget transactions export: the only layout carrying status, source and fees.
        val stockWidget = "symbol" in h && "type" in h && "date" in h && "status" in h &&
            "source" in h && "fees" in h
        // Holdings report: Account, Symbol, Name, Quantity, Market Value, Book Value, ... Exchange.
        val holdings = "bookvalue" in h || ("marketvalue" in h && "quantity" in h && "account" in h)
        // Interactive Brokers Flex/Activity trade rows: "Buy/Sell", "IB Commission"/"Trade Price",
        // "ListingExchange". A default Activity Statement Trades section has no Buy/Sell but uses
        // "T. Price" and "Comm/Fee" with a signed quantity, so recognise that layout too.
        val ibkr = ("buysell" in h &&
            ("ibcommission" in h || "tradeprice" in h || "assetclass" in h || "levelofdetail" in h)) ||
            ("symbol" in h && "quantity" in h &&
                ("commfee" in h || "ibcommission" in h) && ("tprice" in h || "tradeprice" in h))
        // Questrade Account Activity: Transaction Date, Action, ..., Gross/Net Amount, Activity Type.
        val questrade = "activitytype" in h && "symbol" in h &&
            ("grossamount" in h || "netamount" in h)
        // RBC Direct Investing Activity: Transaction Date, Activity Description, Symbol, Quantity,
        // Price, Price Currency, Total Amount, Total Currency. Matched before TD so an RBC
        // revision that also exports Net Amount or Security Type is not mistaken for TD.
        val rbc = "activitydescription" in h && ("totalamount" in h || "pricecurrency" in h)
        // TD WebBroker Activity: Trade Date, Description, Symbol, Action, Quantity, Price,
        // Commission, Net Amount, Security Type, Currency. Security Type is not required (some
        // revisions omit it); "Settle Date" still separates TD from a Wealthsimple activity file.
        val td = "action" in h && "netamount" in h && "symbol" in h && "quantity" in h &&
            ("securitytype" in h || "settledate" in h)
        // Yahoo Finance portfolio export: Symbol, Current Price, ..., Trade Date, Purchase Price,
        // Quantity, Commission, ... .
        val yahoo = "purchaseprice" in h && "quantity" in h && "symbol" in h &&
            ("tradedate" in h || "currentprice" in h)
        // Wealthsimple activity statement: Date, Action, Symbol, Description, Quantity, Price,
        // Amount, Currency, Exchange Rate, Account. Checked after the brokers that also use Action.
        val wealthsimpleActivity = "action" in h && "symbol" in h &&
            ("amount" in h || "description" in h) && ("exchangerate" in h || "currency" in h)
        return when {
            stockWidget -> CsvProfile(source = CsvSource.STOCK_WIDGET)
            holdings -> CsvProfile(
                source = CsvSource.WEALTHSIMPLE_HOLDINGS,
                fillDate = today,
                mapSymbols = true,
                assumedType = TransactionType.OPENING_BALANCE,
                typeIsKnown = true,
            )
            ibkr -> CsvProfile(
                source = CsvSource.INTERACTIVE_BROKERS,
                mapSymbols = true,
                // An Activity Statement Trades section has no ListingExchange, so a CAD row's
                // bare symbol is still a Canadian listing; Flex files keep their exchange.
                mapCanadianCurrency = true,
                // IBKR writes commissions as negative cash outflows.
                feesAreCharges = true,
                // "Net Cash" already includes the commission.
                costIncludesFees = true,
                timeColumn = column("Trade Time"),
                detailColumn = column("Level of Detail"),
                brokerRefColumn = column("Transaction ID", "Trade ID", "Execution ID", "Exec ID"),
                columns = buildMap {
                    column("Buy/Sell")?.let { put(CsvField.TYPE, it) }
                    column("IB Commission", "Comm/Fee", "Commission")?.let { put(CsvField.FEES, it) }
                    column("Net Cash", "Trade Money")?.let { put(CsvField.COST, it) }
                    // Use the listing exchange (TSE, NYSE), not the execution venue.
                    column("ListingExchange", "Listing Exchange")?.let { put(CsvField.EXCHANGE, it) }
                    column("Trade Price", "T. Price")?.let { put(CsvField.PRICE, it) }
                },
            )
            questrade -> CsvProfile(
                source = CsvSource.QUESTRADE,
                mapCanadianCurrency = true,
                // The commission column is stored as a negative charge; take its size.
                feesAreCharges = true,
                costIncludesFees = true,
                // Some rows leave Action blank; fall back to the Activity Type word.
                typeFallbackColumn = column("Activity Type"),
                columns = buildMap {
                    column("Transaction Date")?.let { put(CsvField.DATE, it) }
                    column("Action")?.let { put(CsvField.TYPE, it) }
                    column("Net Amount", "Gross Amount")?.let { put(CsvField.COST, it) }
                },
            )
            rbc -> CsvProfile(
                source = CsvSource.RBC_DIRECT_INVESTING,
                mapCanadianCurrency = true,
                feesAreCharges = true,
                costIncludesFees = true,
                // A dividend may leave Price Currency blank but still populate Total Currency.
                currencyFallbackColumn = column("Total Currency"),
                columns = buildMap {
                    column("Transaction Date")?.let { put(CsvField.DATE, it) }
                    column("Activity Description", "Action")?.let { put(CsvField.TYPE, it) }
                    column("Price Currency", "Total Currency", "Currency")?.let {
                        put(CsvField.CURRENCY, it)
                    }
                    column("Total Amount")?.let { put(CsvField.COST, it) }
                    column("Commission")?.let { put(CsvField.FEES, it) }
                },
            )
            td -> CsvProfile(
                source = CsvSource.TD_DIRECT_INVESTING,
                mapCanadianCurrency = true,
                feesAreCharges = true,
                costIncludesFees = true,
                columns = buildMap {
                    column("Trade Date", "Transaction Date")?.let { put(CsvField.DATE, it) }
                    column("Action")?.let { put(CsvField.TYPE, it) }
                    column("Net Amount")?.let { put(CsvField.COST, it) }
                },
            )
            yahoo -> CsvProfile(
                source = CsvSource.YAHOO_PORTFOLIO,
                // A portfolio export is a position snapshot: opening balances dated today.
                fillDate = today,
                assumedType = TransactionType.OPENING_BALANCE,
                typeIsKnown = true,
                // A row with a blank Trade Date still carries the export snapshot date.
                dateFallbackColumn = column("Date"),
                columns = buildMap {
                    column("Trade Date", "Date")?.let { put(CsvField.DATE, it) }
                    // The generic rule would take the "Volume" column as the quantity.
                    column("Quantity")?.let { put(CsvField.QUANTITY, it) }
                    column("Purchase Price")?.let { put(CsvField.PRICE, it) }
                    column("Commission")?.let { put(CsvField.FEES, it) }
                },
            )
            wealthsimpleActivity -> CsvProfile(
                source = CsvSource.WEALTHSIMPLE_ACTIVITY,
                mapSymbols = true,
            )
            else -> CsvProfile()
        }
    }

    private fun normalizeHeader(header: String): String =
        header.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}

/** Status column of an exported CSV. Unknown broker words are ignored, known ones are honoured. */
object CsvStatuses {
    fun parse(text: String?): TransactionStatus? {
        val value = text?.trim()?.uppercase(Locale.ROOT)?.replace(' ', '_') ?: return null
        return when (value) {
            "" -> null
            "CONFIRMED", "FILLED", "EXECUTED", "SETTLED", "COMPLETED", "DONE" -> TransactionStatus.CONFIRMED
            "ESTIMATED", "ESTIMATE", "PLANNED", "SCHEDULED" -> TransactionStatus.ESTIMATED
            "PENDING", "OPEN", "NEW" -> TransactionStatus.PENDING
            "SKIPPED", "CANCELLED", "CANCELED", "REJECTED", "VOID", "EXPIRED" -> TransactionStatus.SKIPPED
            else -> null
        }
    }
}

object CsvMappingRules {
    val REQUIRED = listOf(CsvField.DATE, CsvField.SYMBOL)

    private val keywords = mapOf(
        CsvField.DATE to listOf("date", "time", "tradedate", "executiondate", "datum", "timestamp"),
        CsvField.SYMBOL to listOf("symbol", "ticker", "instrument", "security", "isin"),
        CsvField.TYPE to listOf("type", "action", "side", "transactiontype", "kind"),
        CsvField.QUANTITY to listOf("quantity", "qty", "shares", "units", "amount", "volume"),
        // An explicit unit price; "cost"/"book cost" is the whole position cost and is handled below.
        CsvField.PRICE to listOf("price", "unitprice", "tradeprice", "kurs", "rateperunit", "avgcost", "averagecost"),
        // A total cost/amount column; the per-unit price is derived from it and the quantity.
        CsvField.COST to listOf("bookvalue", "bookcost", "totalcost", "costbasis", "cost", "amount"),
        CsvField.CURRENCY to listOf("currency", "ccy", "cur"),
        CsvField.FEES to listOf("fee", "fees", "commission", "charge"),
        CsvField.FX to listOf("fx", "fxrate", "exchangerate", "conversionrate"),
        CsvField.NOTE to listOf("note", "notes", "comment", "description", "memo"),
        CsvField.STATUS to listOf("status", "state", "transactionstatus"),
        CsvField.EXCHANGE to listOf("exchange", "listing", "listingexchange"),
    )

    fun suggest(headers: List<String>): CsvMapping {
        val normalized = headers.map(::normalize)
        val columns = mutableMapOf<CsvField, Int>()
        for ((field, words) in keywords) {
            val index = normalized.indexOfFirst { header ->
                header.isNotEmpty() && words.any { word -> header == word || header.startsWith(word) }
            }
            if (index >= 0 && index !in columns.values) columns[field] = index
        }
        return CsvMapping(columns)
    }

    /** A bare Cost beside a unit price can be the total basis or a legacy fee column. */
    fun ambiguousCostColumn(headers: List<String>, suggested: CsvMapping, profile: CsvProfile): Int? {
        if (profile.source != CsvSource.GENERIC || suggested.column(CsvField.PRICE) == null ||
            suggested.column(CsvField.FEES) != null
        ) return null
        return suggested.column(CsvField.COST)?.takeIf { normalize(headers[it]) == "cost" }
    }

    fun assignColumn(mapping: CsvMapping, field: CsvField, index: Int?): CsvMapping {
        val other = when (field) {
            CsvField.COST -> CsvField.FEES
            CsvField.FEES -> CsvField.COST
            else -> null
        }
        val resolved = if (index != null && other != null && mapping.column(other) == index) {
            mapping.with(other, null)
        } else mapping
        return resolved.with(field, index)
    }

    fun fromStored(stored: Map<String, String>, headers: List<String>): CsvMapping {
        val normalized = headers.map(::normalize)
        val columns = mutableMapOf<CsvField, Int>()
        for (field in CsvField.entries) {
            val name = stored[field.name]?.takeIf { it.isNotBlank() } ?: continue
            val index = normalized.indexOf(normalize(name)).takeIf { it >= 0 } ?: continue
            columns[field] = index
        }
        return CsvMapping(columns)
    }

    private fun normalize(header: String): String = header.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}

private object NumericText {
    fun isFiniteNumber(value: String): Boolean {
        if (value.isEmpty()) return false
        var dot = false
        for ((index, c) in value.withIndex()) {
            when {
                c.isDigit() -> Unit
                c == '.' && !dot && index > 0 && index < value.lastIndex -> dot = true
                else -> return false
            }
        }
        return value.last() != '.'
    }
}
