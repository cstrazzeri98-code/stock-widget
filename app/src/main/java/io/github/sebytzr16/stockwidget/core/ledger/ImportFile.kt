package io.github.sebytzr16.stockwidget.core.ledger

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Reads a picked document as text whatever its encoding, and recognises what it is by content:
 * a Stock Widget JSON backup, a delimited table (CSV, TSV or a plain-text export) or neither.
 * The file name and MIME type Android reports are unreliable, so nothing here trusts them.
 */
object ImportFile {

    private val BACKUP_MARKER = Regex("\"format\"\\s*:\\s*\"stockwidget-backup")
    private val DELIMITERS = listOf(',', ';', '\t')
    private const val SAMPLE = 4_096

    enum class Kind { BACKUP, TABLE, UNKNOWN }

    /** UTF-8, UTF-16 with a BOM, or Latin-1 when the bytes are not valid UTF-8. */
    fun decode(bytes: ByteArray): String {
        val text = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> strictUtf8(bytes) ?: String(bytes, Charsets.ISO_8859_1)
        }
        return text.removePrefix("\uFEFF")
    }

    fun kind(text: String): Kind {
        val body = text.removePrefix("\uFEFF").trimStart()
        if (body.startsWith("{")) {
            return if (BACKUP_MARKER.containsMatchIn(body.take(SAMPLE))) Kind.BACKUP else Kind.UNKNOWN
        }
        return if (looksDelimited(body)) Kind.TABLE else Kind.UNKNOWN
    }

    /** A header (or any first line) carrying a field separator is a table worth parsing. */
    fun looksDelimited(text: String): Boolean {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return DELIMITERS.any { it in first }
    }

    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
