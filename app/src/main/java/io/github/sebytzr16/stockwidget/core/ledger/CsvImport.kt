package io.github.sebytzr16.stockwidget.core.ledger

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

enum class CsvField { DATE, SYMBOL, TYPE, QUANTITY, PRICE, CURRENCY, FEES, FX, NOTE, STATUS }

enum class DecimalStyle { DOT, COMMA }

data class CsvTable(val delimiter: Char, val headers: List<String>, val rows: List<List<String>>)

data class CsvMapping(val columns: Map<CsvField, Int>) {
    fun column(field: CsvField): Int? = columns[field]

    fun with(field: CsvField, index: Int?): CsvMapping =
        copy(columns = if (index == null) columns - field else columns + (field to index))

    fun isUsable(): Boolean = CsvField.DATE in columns && CsvField.SYMBOL in columns && CsvField.TYPE in columns

    fun stored(headers: List<String>): Map<String, String> =
        columns.entries.mapNotNull { (field, index) ->
            headers.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { field.name to it }
        }.toMap()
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
    /** The row carries a non-confirmed status (an estimate, pending or skipped export row). */
    UNSUPPORTED_STATUS,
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

data class CsvImportPlan(
    val rows: List<CsvImportRow>,
    val mapping: CsvMapping,
    val delimiter: Char,
    val decimalStyle: DecimalStyle,
) {
    val importable: List<CsvImportRow> get() = rows.filter { it.isImportable }

    /** Estimate matches proposed for reconciliation; the preview pre-selects these rows. */
    val defaultReconcileLines: Set<Int>
        get() = importable.filter { it.reconcile != null }.map { it.line }.toSet()
}

data class CsvImportSelection(val transactions: List<Transaction>, val reconcileEstimateIds: Set<String>)

/** Builds the staged preview from a parsed table and the current ledger. */
fun planImport(
    ledger: Ledger,
    table: CsvTable,
    mapping: CsvMapping,
    decimalStyle: DecimalStyle,
    zone: ZoneId = ZoneId.systemDefault(),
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
    val rows = mutableListOf<CsvImportRow>()
    val seenInFile = mutableListOf<Transaction>()
    table.rows.forEachIndexed { index, cells ->
        if (cells.all { it.isBlank() }) return@forEachIndexed
        val line = index + 2
        fun cell(field: CsvField): String? =
            mapping.column(field)?.let { cells.getOrNull(it)?.trim() }?.takeIf { it.isNotEmpty() }

        val symbol = cell(CsvField.SYMBOL)?.uppercase(Locale.ROOT).orEmpty()
        val type = CsvTypes.parse(cell(CsvField.TYPE))
        val tradeTime = cell(CsvField.DATE)?.let { CsvTimes.parse(it, zone) }
        val quantityText = cell(CsvField.QUANTITY)
        val priceText = cell(CsvField.PRICE)
        val quantity = quantityText?.let { CsvNumbers.parse(it, decimalStyle) }
        val price = priceText?.let { CsvNumbers.parse(it, decimalStyle) }
        val feesText = cell(CsvField.FEES)
        val fxText = cell(CsvField.FX)
        val fees = feesText?.let { CsvNumbers.parse(it, decimalStyle) }
        val fx = fxText?.let { CsvNumbers.parse(it, decimalStyle) }
        val currency = cell(CsvField.CURRENCY)?.let(::normalizeCurrency).orEmpty()
        val status = CsvStatuses.parse(cell(CsvField.STATUS))
        val issues = mutableListOf<CsvIssue>()
        if (symbol.isBlank()) issues += CsvIssue.MISSING_SYMBOL
        if (type == null) issues += CsvIssue.UNKNOWN_TYPE
        // Corrections are generated by the ledger itself and never imported from a file.
        if (type == TransactionType.CORRECTION) issues += CsvIssue.UNKNOWN_TYPE
        // An import always writes confirmed executions; never silently confirm someone's plan.
        if (status != null && status != TransactionStatus.CONFIRMED) issues += CsvIssue.UNSUPPORTED_STATUS
        if (tradeTime == null) issues += CsvIssue.BAD_DATE
        if (quantityText != null && quantity == null) issues += CsvIssue.BAD_QUANTITY
        if (priceText != null && price == null) issues += CsvIssue.BAD_PRICE
        if (feesText != null && (fees == null || fees.signum() < 0)) issues += CsvIssue.BAD_FEES
        if (fxText != null && (fx == null || fx.signum() <= 0)) issues += CsvIssue.BAD_FX

        val draft = if (symbol.isNotBlank() && type != null && tradeTime != null) {
            TransactionDraft(
                symbol = symbol,
                type = type,
                tradeTime = tradeTime,
                quantity = quantity,
                unitPrice = price,
                currency = currency,
                fees = fees ?: BigDecimal.ZERO,
                fxRate = fx,
                note = cell(CsvField.NOTE),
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
    return CsvImportPlan(rows, mapping, table.delimiter, decimalStyle)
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
    isDuplicate(existing, draft.symbol, draft.type, draft.quantity, draft.unitPrice, draft.tradeTime)

private fun isDuplicate(existing: Transaction, candidate: Transaction): Boolean =
    isDuplicate(existing, candidate.symbol, candidate.type, candidate.quantity, candidate.unitPrice, candidate.tradeTime)

private fun isDuplicate(
    existing: Transaction,
    symbol: String,
    type: TransactionType,
    quantity: BigDecimal?,
    unitPrice: BigDecimal?,
    tradeTime: Long,
): Boolean {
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
        val headers = records.firstOrNull().orEmpty()
        return CsvTable(
            delimiter = sep,
            headers = headers,
            rows = records.drop(1).filter { it.any { cell -> cell.isNotBlank() } },
        )
    }

    /** The separator that occurs most often outside quotes in the header line. */
    fun detectDelimiter(text: String): Char {
        val header = firstRecord(text)
        val candidates = listOf(',', ';', '\t')
        val counts = candidates.associateWith { countOutsideQuotes(header, it) }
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
                hasComma -> if (GROUPED_COMMA.matches(value)) dot++ else comma++
                hasDot -> if (GROUPED_DOT.matches(value)) comma++ else dot++
            }
        }
        return if (comma > dot) DecimalStyle.COMMA else DecimalStyle.DOT
    }

    private val GROUPED_COMMA = Regex("""^-?\d{1,3}(,\d{3})+$""")
    private val GROUPED_DOT = Regex("""^-?\d{1,3}(\.\d{3})+$""")

    private fun firstRecord(text: String): String {
        val record = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' -> {
                    if (quoted && i + 1 < text.length && text[i + 1] == '"') {
                        record.append(c); i++
                    } else quoted = !quoted
                }
                !quoted && (c == '\n' || c == '\r') -> return record.toString()
                else -> record.append(c)
            }
            i++
        }
        return record.toString()
    }

    private fun countOutsideQuotes(record: String, delimiter: Char): Int {
        var quoted = false
        var count = 0
        var i = 0
        while (i < record.length) {
            when {
                record[i] == '"' -> quoted = !quoted
                !quoted && record[i] == delimiter -> count++
            }
            i++
        }
        return count
    }

    private fun readRecords(text: String, delimiter: Char): List<List<String>> {
        val records = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var started = false
        var i = 0
        fun endField() {
            row += field.toString()
            field.clear()
            started = false
        }
        fun endRow() {
            endField()
            records += row
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                    field.append('"'); i++
                }
                quoted && c == '"' -> quoted = false
                quoted -> field.append(c)
                c == '"' && field.isEmpty() && !started -> {
                    quoted = true
                    started = true
                }
                c == delimiter -> endField()
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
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
    private val dateTimePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
    )
    private val datePatterns = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("yyyy/MM/dd"),
    )

    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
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

object CsvTypes {
    fun parse(text: String?): TransactionType? {
        val value = text?.trim()?.uppercase(Locale.ROOT)?.replace(' ', '_') ?: return null
        return when (value) {
            "" -> null
            "BUY", "BOUGHT", "PURCHASE", "PURCHASED" -> TransactionType.BUY
            "SELL", "SOLD", "SALE" -> TransactionType.SELL
            "DIV", "DIVIDEND", "DIVIDENDS" -> TransactionType.DIVIDEND
            "FEE", "FEES", "COMMISSION", "CHARGE" -> TransactionType.FEE
            "SPLIT", "STOCK_SPLIT" -> TransactionType.SPLIT
            "OPENING_BALANCE", "OPENING", "START" -> TransactionType.OPENING_BALANCE
            "CORRECTION", "REVERSAL" -> TransactionType.CORRECTION
            "POSITION_ADJUSTMENT", "ADJUSTMENT" -> TransactionType.POSITION_ADJUSTMENT
            else -> null
        }
    }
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
    val REQUIRED = listOf(CsvField.DATE, CsvField.SYMBOL, CsvField.TYPE)

    private val keywords = mapOf(
        CsvField.DATE to listOf("date", "time", "tradedate", "executiondate", "datum", "timestamp"),
        CsvField.SYMBOL to listOf("symbol", "ticker", "instrument", "security", "isin"),
        CsvField.TYPE to listOf("type", "action", "side", "transactiontype", "kind"),
        CsvField.QUANTITY to listOf("quantity", "qty", "shares", "units", "amount", "volume"),
        CsvField.PRICE to listOf("price", "unitprice", "tradeprice", "kurs", "rateperunit"),
        CsvField.CURRENCY to listOf("currency", "ccy", "cur"),
        CsvField.FEES to listOf("fee", "fees", "commission", "charge", "cost"),
        CsvField.FX to listOf("fx", "fxrate", "exchangerate", "conversionrate"),
        CsvField.NOTE to listOf("note", "notes", "comment", "description", "memo"),
        CsvField.STATUS to listOf("status", "state", "transactionstatus"),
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
