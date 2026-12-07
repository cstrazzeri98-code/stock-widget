package io.github.sebytzr16.stockwidget.core.backup

import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.RawLedgerRows
import io.github.sebytzr16.stockwidget.core.ledger.displayHoldings
import io.github.sebytzr16.stockwidget.core.ledger.BoundedJson
import io.github.sebytzr16.stockwidget.core.ledger.JsonDocument
import io.github.sebytzr16.stockwidget.core.ledger.JsonObjectSource
import io.github.sebytzr16.stockwidget.core.ledger.JsonLimitException
import io.github.sebytzr16.stockwidget.core.ledger.ledgerCollections
import io.github.sebytzr16.stockwidget.core.ledger.ledgerRowId
import io.github.sebytzr16.stockwidget.core.ledger.MAX_JSON_MEMBERS
import io.github.sebytzr16.stockwidget.core.ledger.MAX_JSON_TOKENS
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.Instant

internal enum class RestoreMode { REPLACE, MERGE }

internal enum class BackupProblem { INVALID, VERSION, TOO_LARGE, AUTHENTICATION, STORAGE, CHANGED, WEAK_PASSPHRASE, PARTIAL_EXPORT }

internal class BackupException(val problem: BackupProblem) : IOException()

internal data class BackupSnapshot(val userJson: String, val ledgerJson: String)

internal data class BackupBundle(val createdAt: Instant, val appVersion: String, val snapshot: BackupSnapshot)

internal data class BackupCounts(
    val watchlists: Int, val symbols: Int, val transactions: Int, val plans: Int,
    val alerts: Int, val widgets: Int, val unknownLedgerRows: Int,
)

internal data class BackupConflicts(
    val watchlists: Int, val transactions: Int, val plans: Int, val alerts: Int, val widgets: Int,
)

internal data class RestorePreview(
    val createdAt: Instant, val counts: BackupCounts, val conflicts: BackupConflicts,
    val detachedWidgets: Int, val keptLocalWidgets: Int = 0,
)

internal data class RestorePreparation(
    val preview: RestorePreview, val snapshot: BackupSnapshot, val user: UserData, val ledger: Ledger,
)

internal data class BackupRestoreTicket(
    val prepared: RestorePreparation,
    val currentLedgerJson: String,
    val currentUser: UserData,
    val localPrivacyAvailable: Boolean,
)

internal object Backup {
    private const val FORMAT = "stockwidget-backup"
    internal const val ENCRYPTED_FORMAT = "stockwidget-backup-enc"
    private const val VERSION = 1
    // Outer object, five property names and three metadata values.
    private const val ENVELOPE_TOKENS = 9
    // Each restore holds several parsed trees of this size, so keep it small enough for a phone heap.
    const val MAX_BYTES = 8 * 1024 * 1024

    /** Settings keys that name a folder on this device; they must never travel in a backup. */
    private val DEVICE_LOCAL_SETTINGS = listOf(
        "autoBackup", "autoBackupFolder", "autoBackupLastAt", "autoBackupLastOk", "autoBackupLastName",
    )

    /**
     * Removes the device-local auto-backup settings from a user JSON object, leaving every other
     * key untouched. A file that still has them (an older export) is handled by [prepare], which
     * keeps the current device's values instead of importing them.
     */
    internal fun stripDeviceLocal(userJson: String): String {
        val root = try {
            JSONObject(userJson)
        } catch (_: JSONException) {
            return userJson
        }
        val settings = root.optJSONObject("settings") ?: return userJson
        for (key in DEVICE_LOCAL_SETTINGS) settings.remove(key)
        return root.toString()
    }

    fun encode(bundle: BackupBundle, passphrase: CharArray? = null): ByteArray {
        try {
            val (date, appVersion, original) = bundle
            // The picked folder and the last-run history are this device's, not the file's.
            val snapshot = BackupSnapshot(stripDeviceLocal(original.userJson), original.ledgerJson)
            validateSize(snapshot)
            val user = parse(snapshot.userJson)
            parseUser(user.root.json)
            checkTokens(user, parse(snapshot.ledgerJson))
            val contents = buildString {
                append("{\"format\":").append(JSONObject.quote(FORMAT))
                append(",\"version\":").append(VERSION)
                append(",\"createdAt\":").append(JSONObject.quote(date.toString()))
                append(",\"appVersion\":").append(JSONObject.quote(appVersion))
                append(",\"user\":").append(snapshot.userJson)
                // Embed the original ledger text so unknown rows retain their original JSON.
                append(",\"ledger\":").append(snapshot.ledgerJson)
                append('}')
            }.toByteArray(Charsets.UTF_8)
            checkSize(contents.size)
            return if (passphrase == null) contents else {
                try {
                    BackupEncryption.encrypt(contents, passphrase).also { checkSize(it.size) }
                } finally {
                    contents.fill(0)
                }
            }
        } finally {
            passphrase?.fill('\u0000')
        }
    }

    fun isEncrypted(bytes: ByteArray): Boolean =
        readEnvelope(bytes).second.root.json.opt("format") == ENCRYPTED_FORMAT

    fun decodeIfPlain(bytes: ByteArray): BackupBundle? {
        val (text, document) = readEnvelope(bytes)
        if (document.root.json.opt("format") == ENCRYPTED_FORMAT) {
            BackupEncryption.checkVersion(document.root.json)
            return null
        }
        return decodePlain(text, document)
    }

    fun decode(bytes: ByteArray, passphrase: CharArray? = null): BackupBundle {
        try {
            val (text, document) = readEnvelope(bytes)
            val envelope = document.root.json
            if (envelope.opt("format") == ENCRYPTED_FORMAT) {
                val plaintext = BackupEncryption.decrypt(envelope, passphrase)
                try {
                    val decoded = text(plaintext)
                    return decodePlain(decoded, parse(decoded))
                } finally {
                    plaintext.fill(0)
                }
            }
            return decodePlain(text, document)
        } finally {
            passphrase?.fill('\u0000')
        }
    }

    private fun readEnvelope(bytes: ByteArray): Pair<String, JsonDocument> {
        checkSize(bytes.size)
        val text = text(bytes)
        return text to parse(text, envelope = true)
    }

    /** Builds the exact candidate state before the user confirms. */
    fun prepare(
        bundle: BackupBundle, current: BackupSnapshot, mode: RestoreMode, liveWidgetIds: Set<Int> = emptySet(),
        localPrivacyAvailable: Boolean = true,
    ): RestorePreparation {
        val imported = bundle.snapshot
        validateSize(imported)
        validateSize(current)
        val incomingJson = parse(imported.userJson).root.json
        val localJson = parse(current.userJson).root.json
        val incomingUser = parseUser(incomingJson)
        val localUser = parseUser(localJson)
        val incomingDocument = parse(imported.ledgerJson)
        val incomingRows = incomingDocument.root
        val localRows = parse(current.ledgerJson).root
        val incomingLedger = parseLedger(imported.ledgerJson, incomingRows, strictRows = true)
        val incomingWidgets = incomingUser.widgetConfigs.keys + incomingUser.widgetConfigsRaw.keys
        val localWidgets = localUser.widgetConfigs.keys + localUser.widgetConfigsRaw.keys
        val conflicts = BackupConflicts(
            overlap(localUser.watchlists.map { it.id }, incomingUser.watchlists.map { it.id }),
            rowOverlap(localRows, incomingRows, "transactions"),
            rowOverlap(localRows, incomingRows, "plans"),
            overlap(localUser.alerts.map { it.id }, incomingUser.alerts.map { it.id }),
            localWidgets.intersect(incomingWidgets).size,
        )
        val raw = incomingLedger.rawRows
        val counts = BackupCounts(
            incomingUser.watchlists.size, incomingUser.items.size,
            incomingLedger.transactions.size, incomingLedger.plans.size,
            incomingUser.alerts.size, incomingWidgets.size,
            raw.transactions.size + raw.plans.size + raw.occurrences.size,
        )
        val merging = mode == RestoreMode.MERGE
        val detached = detachBackupWidgets(incomingUser, incomingJson.optJSONObject("widgetConfigs"))
        val (bound, keptLocal) = if (merging) mergeBackupUsers(localUser, detached) to 0
        else keepLiveLocalWidgets(localUser, detached, liveWidgetIds)
        val ledgerJson = if (merging) mergeLedger(current.ledgerJson, imported.ledgerJson, localRows, incomingRows)
        else imported.ledgerJson
        val ledgerDocument = if (merging) parse(ledgerJson) else incomingDocument
        val ledger = if (merging) parseLedger(ledgerJson, ledgerDocument.root) else incomingLedger
        val holdings = try {
            if (ledger.transactions.isNotEmpty() || ledger.rawRows == RawLedgerRows()) ledger.displayHoldings()
            else bound.holdings
        } catch (_: ArithmeticException) {
            invalid()
        }
        if (holdings.values.any { !it.shares.isFinite() || !it.avgCost.isFinite() }) invalid()
        // Auto-backup names a folder granted on one device; a restore keeps this device's setting
        // instead of importing a URI that cannot be written here, in memory and in the file alike.
        val localAutoBackup = localUser.settings
        val privacy = if (localPrivacyAvailable) localUser.settings else incomingUser.settings
        val user = bound.copy(
            holdings = holdings,
            settings = bound.settings.copy(
                autoBackup = localAutoBackup.autoBackup,
                autoBackupFolder = localAutoBackup.autoBackupFolder,
                autoBackupLastAt = localAutoBackup.autoBackupLastAt,
                autoBackupLastOk = localAutoBackup.autoBackupLastOk,
                autoBackupLastName = localAutoBackup.autoBackupLastName,
                appLockEnabled = privacy.appLockEnabled,
                hideAppContent = privacy.hideAppContent,
            ),
        )
        val storedUser = if (merging) localJson else incomingJson
        if (merging) {
            incomingJson.keys().forEach { if (!storedUser.has(it)) storedUser.put(it, incomingJson.get(it)) }
            // The merged DRIP choice is authoritative. An empty merge omits the key from `known`,
            // so the copied incoming "drip" must not be allowed to survive and re-enable it.
            storedUser.remove("drip")
        }
        val known = Codec.encodeUserObject(user)
        storedUser.remove("widgetConfigsDetached")
        known.keys().forEach { storedUser.put(it, known.get(it)) }
        val snapshot = BackupSnapshot(storedUser.toString(), ledgerJson)
        validateSize(snapshot)
        checkTokens(parse(snapshot.userJson), ledgerDocument)
        return RestorePreparation(
            RestorePreview(bundle.createdAt, counts, conflicts, incomingWidgets.size, keptLocal), snapshot, user, ledger,
        )
    }

    fun read(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return output.toByteArray()
            checkSize(output.size() + count)
            output.write(buffer, 0, count)
        }
    }

    private fun text(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (_: CharacterCodingException) {
        throw BackupException(BackupProblem.INVALID)
    }

    private fun decodePlain(text: String, document: JsonDocument): BackupBundle {
        val envelope = document.root.json
        if (envelope.opt("format") != FORMAT) invalid()
        checkVersion(envelope, "version", VERSION)
        val createdAt = try {
            Instant.parse(envelope.opt("createdAt") as? String ?: invalid())
        } catch (_: java.time.DateTimeException) {
            invalid()
        }
        val appVersion = (envelope.opt("appVersion") as? String)?.takeIf { it.isNotBlank() } ?: invalid()
        val user = envelope.optJSONObject("user") ?: invalid()
        val ledger = document.embeddedLedger ?: invalid()
        parseUser(user)
        parseLedger(text, ledger, strictRows = true, preserveRaw = false)
        val fields = document.root.fields
        return BackupBundle(createdAt, appVersion, BackupSnapshot(
            text.substring(fields.getValue("user")).trim(),
            text.substring(fields.getValue("ledger")).trim(),
        ))
    }

    private fun parseUser(user: JSONObject): UserData {
        checkVersion(user, "v", 1)
        val items = user.optJSONArray("items") ?: invalid()
        verifyObjectRows(items, "s")
        user.optJSONArray("watchlists")?.let { lists ->
            verifyObjectRows(lists, "id")
            for (i in 0 until lists.length()) {
                val symbols = lists.getJSONObject(i).optJSONArray("s") ?: invalid()
                for (j in 0 until symbols.length()) {
                    if ((symbols.opt(j) as? String).isNullOrBlank()) invalid()
                }
            }
        }
        user.optJSONArray("alerts")?.let { alerts ->
            for (i in 0 until alerts.length()) {
                val alert = alerts.optJSONObject(i) ?: invalid()
                if ((alert.opt("s") as? String).isNullOrBlank() || alert.opt("id") !is Number ||
                    !alert.optDouble("v", Double.NaN).isFinite()) invalid()
            }
        }
        for (name in listOf("watchlists", "alerts", "widgetConfigsDetached")) {
            if (user.has(name) && user.optJSONArray(name) == null) invalid()
        }
        for (name in listOf("holdings", "notes", "widgets", "settings", "wthemes", "widgetConfigs")) {
            if (user.has(name) && user.optJSONObject(name) == null) invalid()
        }
        user.optJSONObject("widgetConfigs")?.let { configs ->
            configs.keys().forEach { id ->
                if (id.toIntOrNull()?.toString() != id || configs.optJSONObject(id) == null) invalid()
            }
        }
        user.optJSONObject("holdings")?.let { holdings ->
            holdings.keys().forEach { symbol ->
                val holding = holdings.optJSONObject(symbol) ?: invalid()
                if (!holding.optDouble("q", Double.NaN).isFinite() ||
                    !holding.optDouble("c", Double.NaN).isFinite()) invalid()
                for (key in listOf("quantityExact", "averageCostExact")) {
                    if (!holding.isNull(key)) {
                        val text = holding.opt(key) as? String ?: invalid()
                        if (text.length > 256) invalid()
                        val amount = text.toBigDecimalOrNull() ?: invalid()
                        if (!amount.isSafeBackupAmount()) invalid()
                    }
                }
            }
        }
        return Codec.decodeUser(user)
    }

    private fun verifyObjectRows(rows: JSONArray, key: String) {
        for (i in 0 until rows.length()) {
            if ((rows.optJSONObject(i)?.opt(key) as? String).isNullOrBlank()) invalid()
        }
    }

    private fun parseLedger(
        value: String, source: JsonObjectSource, strictRows: Boolean = false, preserveRaw: Boolean = true,
    ): Ledger {
        checkVersion(source.json, "version", Ledger.CURRENT_VERSION)
        return try {
            LedgerCodec.decode(value, source, strictRows, preserveRaw).also { decoded ->
                val tradeAmounts = decoded.transactions.asSequence().flatMap {
                    sequenceOf(it.quantity, it.unitPrice, it.fees, it.fxRate).filterNotNull()
                }
                val planAmounts = decoded.plans.asSequence().flatMap { sequenceOf(it.amountCash, it.shares).filterNotNull() }
                if ((tradeAmounts + planAmounts).any { !it.isSafeBackupAmount() }) invalid()
                if (decoded.plans.any { it.fractionalScale > 128 }) invalid()
                if (decoded.plans.any { plan ->
                        listOfNotNull(plan.startDate, plan.endDate).any { it.year !in LedgerCodec.PLAN_YEARS }
                    }) invalid()
            }
        } catch (_: JSONException) {
            invalid()
        }
    }

    private fun BigDecimal.isSafeBackupAmount() = scale() in -128..128 && precision() <= 128

    private fun mergeLedger(
        localText: String, incomingText: String, local: JsonObjectSource, incoming: JsonObjectSource,
    ): String = buildString {
        append('{')
        for (key in local.fields.keys + incoming.fields.keys + ledgerCollections) {
            if (length > 1) append(',')
            append(JSONObject.quote(key)).append(':')
            if (key !in ledgerCollections) {
                val localRange = local.fields[key]
                if (localRange != null) appendRange(localText, localRange)
                else appendRange(incomingText, incoming.fields.getValue(key))
                continue
            }
            append('[')
            val ids = HashSet<List<String>>()
            val unidentified = HashMap<String, Int>()
            val kept = local.rows[key].orEmpty()
            val localArray = local.json.optJSONArray(key)
            val incomingArray = incoming.json.optJSONArray(key)
            var count = 0
            fun appendRow(text: String, range: IntRange) {
                if (++count > MAX_JSON_MEMBERS) throw BackupException(BackupProblem.TOO_LARGE)
                if (count > 1) append(',')
                appendRange(text, range)
            }
            for ((index, range) in kept.withIndex()) {
                val id = ledgerRowId(localArray?.optJSONObject(index), key)
                if (id != null) ids.add(id) else unidentified.merge(localText.substring(range).trim(), 1, Int::plus)
                appendRow(localText, range)
            }
            for ((index, range) in incoming.rows[key].orEmpty().withIndex()) {
                val id = ledgerRowId(incomingArray?.optJSONObject(index), key)
                val add = if (id != null) ids.add(id) else {
                    val raw = incomingText.substring(range).trim()
                    val matches = unidentified[raw] ?: 0
                    if (matches > 0) unidentified[raw] = matches - 1
                    matches == 0
                }
                if (add) appendRow(incomingText, range)
            }
            append(']')
        }
        append('}')
    }

    private fun StringBuilder.appendRange(text: String, range: IntRange) {
        checkSize(length + range.last - range.first + 1)
        append(text, range.first, range.last + 1)
    }

    private fun rowOverlap(first: JsonObjectSource, second: JsonObjectSource, collection: String): Int {
        fun ids(source: JsonObjectSource): List<List<String>> {
            val rows = source.json.optJSONArray(collection) ?: return emptyList()
            return (0 until rows.length()).mapNotNull { ledgerRowId(rows.optJSONObject(it), collection) }
        }
        return overlap(ids(first), ids(second))
    }

    private fun <T> overlap(first: List<T>, second: List<T>) = first.toSet().intersect(second.toSet()).size

    internal fun checkVersion(json: JSONObject, key: String, version: Int) {
        val number = json.opt(key)
        if (number !is Int && number !is Long) invalid()
        if ((number as Number).toLong() != version.toLong()) throw BackupException(BackupProblem.VERSION)
    }

    private fun parse(value: String, envelope: Boolean = false): JsonDocument {
        checkSize(value.length)
        try {
            return BoundedJson(value, maxCiphertextChars = if (envelope) MAX_BYTES else 0).read()
        } catch (_: JsonLimitException) {
            throw BackupException(BackupProblem.TOO_LARGE)
        } catch (_: JSONException) {
            invalid()
        }
    }

    private fun validateSize(snapshot: BackupSnapshot) {
        var bytes = 0
        for (text in listOf(snapshot.userJson, snapshot.ledgerJson)) {
            checkSize(text.length)
            var index = 0
            while (index < text.length) {
                val c = text[index++]
                bytes += when {
                    c.code < 0x80 -> 1
                    c.code < 0x800 -> 2
                    c.isHighSurrogate() && index < text.length && text[index].isLowSurrogate() -> {
                        index++
                        4
                    }
                    else -> 3
                }
            }
            checkSize(bytes)
        }
    }

    private fun checkTokens(user: JsonDocument, ledger: JsonDocument) {
        if (user.tokens + ledger.tokens + ENVELOPE_TOKENS > MAX_JSON_TOKENS) {
            throw BackupException(BackupProblem.TOO_LARGE)
        }
    }

    private fun checkSize(bytes: Int) {
        if (bytes > MAX_BYTES) throw BackupException(BackupProblem.TOO_LARGE)
    }

    internal fun invalid(): Nothing = throw BackupException(BackupProblem.INVALID)
}
