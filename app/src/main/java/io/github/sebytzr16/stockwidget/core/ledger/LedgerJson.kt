package io.github.sebytzr16.stockwidget.core.ledger

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** JSONObject validates the values. Keep source slices because serializing a parsed row changes it. */
internal fun rawLedgerArrays(text: String): Map<String, List<String>> =
    jsonMembers(text, '{', '}').mapNotNull { field ->
        val colon = field.indices.firstOrNull { field[it] == ':' && !isInsideString(field, it) }
            ?: throw JSONException("Invalid ledger property")
        val name = JSONArray("[${field.substring(0, colon)}]").getString(0)
        if (name !in setOf("transactions", "plans", "occurrences")) return@mapNotNull null
        name to jsonMembers(field.substring(colon + 1), '[', ']')
    }.toMap()

private fun isInsideString(text: String, end: Int): Boolean {
    var quote: Char? = null
    var escaped = false
    for (i in 0 until end) {
        val c = text[i]
        when {
            escaped -> escaped = false
            quote != null && c == '\\' -> escaped = true
            c == quote -> quote = null
            quote == null && (c == '"' || c == '\'') -> quote = c
        }
    }
    return quote != null
}

private fun jsonMembers(text: String, open: Char, close: Char): List<String> {
    val json = text.trim()
    if (json.firstOrNull() != open || json.lastOrNull() != close) throw JSONException("Invalid ledger collection")
    if (json.substring(1, json.lastIndex).isBlank()) return emptyList()
    val members = mutableListOf<String>()
    var quote: Char? = null
    var escaped = false
    var depth = 0
    var start = 1
    for (i in 1 until json.lastIndex) {
        val c = json[i]
        when {
            escaped -> escaped = false
            quote != null && c == '\\' -> escaped = true
            c == quote -> quote = null
            quote != null -> Unit
            c == '"' || c == '\'' -> quote = c
            c == '[' || c == '{' -> depth++
            c == ']' || c == '}' -> depth--
            c == ',' && depth == 0 -> {
                members += json.substring(start, i)
                start = i + 1
            }
        }
    }
    members += json.substring(start, json.lastIndex)
    return members
}

internal fun <T, K> decodeLedgerRows(
    source: List<String>,
    parsed: JSONArray?,
    key: (T) -> K,
    decode: (JSONObject) -> T,
): Pair<List<T>, List<RawLedgerRow>> {
    if (source.size != (parsed?.length() ?: 0)) throw JSONException("Invalid ledger rows")
    val seen = HashSet<K>()
    val decoded = mutableListOf<T>()
    val raw = mutableListOf<RawLedgerRow>()
    source.forEachIndexed { index, text ->
        val row = parsed?.optJSONObject(index)
        val value = try {
            row?.let(decode)
        } catch (_: Exception) {
            null
        }
        if (value != null && seen.add(key(value))) decoded += value else raw += RawLedgerRow(index, text)
    }
    return decoded to raw
}

internal fun encodeLedgerRows(values: List<JSONObject>, raw: List<RawLedgerRow>): String {
    val rows = values.map { it.toString() }.toMutableList()
    for (row in raw) rows.add(row.index.coerceAtMost(rows.size), row.json)
    return rows.joinToString(",", "[", "]")
}
