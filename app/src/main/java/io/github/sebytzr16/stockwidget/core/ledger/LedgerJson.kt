package io.github.sebytzr16.stockwidget.core.ledger

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDateTime

internal class JsonLimitException : JSONException("JSON resource limit exceeded")

internal data class JsonObjectSource(
    val json: JSONObject,
    val fields: Map<String, IntRange>,
    val rows: Map<String, List<IntRange>>,
)

internal data class JsonDocument(val root: JsonObjectSource, val embeddedLedger: JsonObjectSource?, val tokens: Int)

internal val ledgerCollections = setOf("transactions", "plans", "occurrences")
internal const val MAX_JSON_MEMBERS = 10_000
internal const val MAX_JSON_TOKENS = 250_000

/** Reads strict JSON directly into one tree and records source offsets for lossless ledger rows. */
internal class BoundedJson(
    private val text: String,
    private val maxCiphertextChars: Int = 0,
    private val limited: Boolean = true,
) {
    private var offset = 0
    private var tokens = 0
    private var embeddedLedger: JsonObjectSource? = null

    fun read(): JsonDocument {
        space()
        val root = objectValue(1, capture = true)
        space()
        if (offset != text.length) invalid()
        return JsonDocument(root, embeddedLedger, tokens)
    }

    private fun objectValue(depth: Int, capture: Boolean): JsonObjectSource {
        expect('{')
        space()
        val json = JSONObject()
        val fields = linkedMapOf<String, IntRange>()
        val rows = mutableMapOf<String, List<IntRange>>()
        if (!take('}')) {
            do {
                space()
                if (limited && json.length() >= MAX_JSON_MEMBERS) throw JsonLimitException()
                token(depth)
                val key = string(MAX_FIELD_CHARS)
                if (json.has(key)) invalid()
                space()
                expect(':')
                val start = offset
                space()
                val value = when {
                    depth == 1 && key == "ledger" && peek() == '{' -> {
                        token(depth + 1)
                        objectValue(depth + 1, capture = true).also { embeddedLedger = it }.json
                    }
                    capture && key in ledgerCollections && peek() == '[' -> {
                        token(depth + 1)
                        val spans = mutableListOf<IntRange>()
                        arrayValue(depth + 1, spans).also { rows[key] = spans }
                    }
                    else -> value(depth + 1, if (depth == 1 && key == "ct" && maxCiphertextChars > 0)
                        maxCiphertextChars else MAX_FIELD_CHARS)
                }
                space()
                json.put(key, value)
                if (capture) fields[key] = start until offset
            } while (take(','))
            expect('}')
        }
        return JsonObjectSource(json, fields, rows)
    }

    private fun arrayValue(depth: Int, spans: MutableList<IntRange>? = null): JSONArray {
        expect('[')
        val json = JSONArray()
        val startOfRows = offset
        space()
        if (!take(']')) {
            var start = startOfRows
            do {
                if (limited && json.length() >= MAX_JSON_MEMBERS) throw JsonLimitException()
                space()
                json.put(value(depth + 1))
                space()
                spans?.add(start until offset)
                if (!take(',')) break
                start = offset
            } while (true)
            expect(']')
        }
        return json
    }

    private fun value(depth: Int, maxChars: Int = MAX_FIELD_CHARS): Any {
        token(depth)
        return when (peek()) {
            '{' -> objectValue(depth, capture = false).json
            '[' -> arrayValue(depth)
            '"' -> string(maxChars)
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", JSONObject.NULL)
            '-', in '0'..'9' -> number()
            else -> invalid()
        }
    }

    private fun string(maxChars: Int): String {
        expect('"')
        val start = offset
        var chunk = offset
        var decoded: StringBuilder? = null
        while (offset < text.length) {
            if (limited && offset - start > maxChars) throw JsonLimitException()
            when (text[offset++]) {
                '"' -> return decoded?.append(text, chunk, offset - 1)?.toString()
                    ?: text.substring(start, offset - 1)
                '\\' -> {
                    val result = decoded ?: StringBuilder().also { decoded = it }
                    result.append(text, chunk, offset - 1)
                    result.append(when (val escape = peek()) {
                        '"', '\\', '/' -> escape.also { offset++ }
                        'b' -> '\b'.also { offset++ }
                        'f' -> '\u000c'.also { offset++ }
                        'n' -> '\n'.also { offset++ }
                        'r' -> '\r'.also { offset++ }
                        't' -> '\t'.also { offset++ }
                        'u' -> {
                            offset++
                            var code = 0
                            repeat(4) {
                                val digit = peek().takeIf { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
                                    ?.digitToInt(16) ?: invalid()
                                code = code * 16 + digit
                                offset++
                            }
                            code.toChar()
                        }
                        else -> invalid()
                    })
                    chunk = offset
                }
                in '\u0000'..'\u001f' -> invalid()
            }
        }
        invalid()
    }

    private fun number(): Number {
        val start = offset
        while (peek() in NUMBER_CHARS) {
            if (limited && offset - start >= 128) throw JsonLimitException()
            offset++
        }
        val number = text.substring(start, offset)
        if (!NUMBER.matches(number)) invalid()
        number.toLongOrNull()?.let { return if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
        return number.toDoubleOrNull()?.takeIf { it.isFinite() } ?: invalid()
    }

    private fun literal(name: String, value: Any): Any {
        if (!text.startsWith(name, offset)) invalid()
        offset += name.length
        return value
    }

    private fun token(depth: Int) {
        if (depth > 64) throw JSONException("JSON nesting limit exceeded")
        if (limited && ++tokens > MAX_JSON_TOKENS) throw JsonLimitException()
    }

    private fun space() {
        while (peek() in " \t\r\n") offset++
    }

    private fun peek() = text.getOrElse(offset) { '\u0000' }
    private fun take(c: Char): Boolean = (peek() == c).also { if (it) offset++ }
    private fun expect(c: Char) { if (!take(c)) invalid() }
    private fun invalid(): Nothing = throw JSONException("Invalid JSON")

    private companion object {
        const val MAX_FIELD_CHARS = 64 * 1024
        const val NUMBER_CHARS = "0123456789+-.eE"
        val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
    }
}

internal fun ledgerRowId(row: JSONObject?, collection: String): List<String>? {
    if (row == null) return null
    if (collection != "occurrences") {
        return (row.opt("id") as? String)?.takeIf { it.isNotBlank() }?.let { listOf(it) }
    }
    val plan = row.opt("planId") as? String ?: return null
    val date = row.opt("scheduledLocalDateTime") as? String ?: return null
    val normalized = runCatching { LocalDateTime.parse(date).toString() }.getOrDefault(date)
    return listOf(plan, normalized)
}

internal fun <T, K> decodeLedgerRows(
    text: String,
    source: List<IntRange>,
    parsed: JSONArray?,
    key: (T) -> K,
    decode: (JSONObject) -> T,
    known: ((JSONObject?) -> Boolean)?,
    preserveRaw: Boolean,
): Pair<List<T>, List<RawLedgerRow>> {
    if (source.size != (parsed?.length() ?: 0)) throw JSONException("Invalid ledger rows")
    val seen = HashSet<K>()
    val decoded = mutableListOf<T>()
    val raw = mutableListOf<RawLedgerRow>()
    source.forEachIndexed { index, range ->
        val row = parsed?.optJSONObject(index)
        val value = try {
            row?.let(decode)
        } catch (_: Exception) {
            null
        }
        if (value != null && seen.add(key(value))) {
            decoded += value
        } else {
            if (known != null && (value != null || known(row))) throw JSONException("Invalid or duplicate ledger row")
            if (preserveRaw) raw += RawLedgerRow(index, text.substring(range))
        }
    }
    return decoded to raw
}

internal fun encodeLedgerRows(values: List<JSONObject>, raw: List<RawLedgerRow>): String {
    val rows = values.map { it.toString() }.toMutableList()
    for (row in raw) rows.add(row.index.coerceAtMost(rows.size), row.json)
    return rows.joinToString(",", "[", "]")
}
