package io.github.sebytzr16.stockwidget.core.ledger

import java.time.Instant
import java.time.LocalDate

/** RFC 4180 CSV for the ledger. Amounts are always plain dot decimals, independent of locale. */
object CsvExport {

    val HEADER = listOf("id", "symbol", "type", "date", "status", "source", "quantity", "price", "currency", "fees", "fx", "note")

    fun encode(transactions: List<Transaction>, delimiter: Char = ','): String {
        val lines = mutableListOf(encodeRow(HEADER, delimiter))
        transactions.forEach { t -> lines += encodeRow(row(t), delimiter) }
        return lines.joinToString("\r\n", postfix = "\r\n")
    }

    fun row(t: Transaction): List<String> = listOf(
        t.id,
        t.symbol,
        t.type.name,
        Instant.ofEpochMilli(t.tradeTime).toString(),
        t.status.name,
        t.source.name,
        t.quantity?.toPlainString() ?: "",
        t.unitPrice?.toPlainString() ?: "",
        t.currency,
        t.fees.toPlainString(),
        t.fxRate?.toPlainString() ?: "",
        t.note.orEmpty(),
    )

    /** Quotes a field only when it contains the delimiter, a quote or a line break. */
    fun encodeRow(values: List<String>, delimiter: Char): String =
        values.joinToString(delimiter.toString()) { field ->
            if (field.any { it == delimiter || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + field.replace("\"", "\"\"") + "\""
            } else {
                field
            }
        }

    fun fileName(date: LocalDate = LocalDate.now()): String = "stock-widget-transactions-$date.csv"
}
