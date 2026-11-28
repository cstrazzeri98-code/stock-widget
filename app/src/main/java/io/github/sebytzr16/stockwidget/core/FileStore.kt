package io.github.sebytzr16.stockwidget.core

import io.github.sebytzr16.stockwidget.core.backup.BackupFiles
import io.github.sebytzr16.stockwidget.core.backup.BackupSnapshot
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.RawLedgerRows
import io.github.sebytzr16.stockwidget.core.ledger.migrateHoldings
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

enum class StorageNoticeKind {
    USER_RECOVERED, USER_UNAVAILABLE, USER_SAVE_FAILED, LEDGER_RECOVERED_FROM_BACKUP,
    LEDGER_RECOVERED, LEDGER_UNAVAILABLE, LEDGER_FUTURE_VERSION, LEDGER_ROWS_PRESERVED,
}

data class StorageNotice(val kind: StorageNoticeKind, val detail: String? = null)

internal data class UserLoad(val user: UserData, val notice: StorageNotice? = null)

data class LedgerLoad(
    val ledger: Ledger?,
    val notices: List<StorageNotice> = emptyList(),
    val canUseLegacyHoldings: Boolean = false,
    val legacyHoldings: Map<String, Holding>? = null,
)

/** Local storage for user settings, market data and the transaction ledger. */
class FileStore internal constructor(private val dir: File, private val readFile: (File) -> ByteArray) {
    constructor(dir: File) : this(dir, { Files.readAllBytes(it.toPath()) })

    private val userFile = File(dir, "user.json")
    private val marketFile = File(dir, "market.json")
    private val ledgerFile = File(dir, "ledger.json")
    private val legacyBackup = File(dir, "user.v1.backup.json")
    private var userReadFailedAtStartup = false
    private var ledgerReadFailure: LedgerLoad? = null
    private val backupFiles = BackupFiles(dir)
    private var restoreRecoveryFailed = false

    init {
        try {
            backupFiles.recover()
        } catch (_: IOException) {
            restoreRecoveryFailed = true
        }
    }

    fun loadUser(): UserData = loadUserState().user

    @Synchronized
    internal fun loadUserState(now: Long = System.currentTimeMillis()): UserLoad {
        if (restoreRecoveryFailed) return UserLoad(UserData(), StorageNotice(StorageNoticeKind.USER_UNAVAILABLE))
        val source = try {
            readBytes(userFile)
        } catch (e: IOException) {
            userReadFailedAtStartup = true
            return UserLoad(UserData(), StorageNotice(StorageNoticeKind.USER_UNAVAILABLE, e.message))
        }
        return try {
            UserLoad(source?.let(::decodeUser) ?: UserData())
        } catch (e: JSONException) {
            UserLoad(UserData(), recoverUser(now, e))
        }
    }

    fun loadMarket(): MarketData =
        runCatching { readBytes(marketFile)?.let { Codec.decodeMarket(it.toString(Charsets.UTF_8)) } }
            .getOrNull()?.pruneSnapshots(System.currentTimeMillis()) ?: MarketData()

    @Synchronized
    fun saveUser(user: UserData): List<StorageNotice> {
        if (restoreRecoveryFailed) return listOf(StorageNotice(StorageNoticeKind.USER_SAVE_FAILED))
        val source = try {
            readBytes(userFile)
        } catch (e: IOException) {
            return listOf(StorageNotice(StorageNoticeKind.USER_SAVE_FAILED, e.message))
        }
        // The caller's state was initialized from defaults and cannot replace a recovered file.
        if (userReadFailedAtStartup) {
            return listOf(StorageNotice(StorageNoticeKind.USER_SAVE_FAILED, "Restart to reload settings before saving"))
        }
        val notice = try {
            source?.let(::decodeUser)
            null
        } catch (e: JSONException) {
            recoverUser(System.currentTimeMillis(), e)
        }
        val notices = listOfNotNull(notice)
        if (notice?.kind == StorageNoticeKind.USER_UNAVAILABLE) return notices
        return try {
            writeAtomic(userFile, Codec.encodeUser(user).toByteArray(Charsets.UTF_8))
            notices
        } catch (e: IOException) {
            notices + StorageNotice(StorageNoticeKind.USER_SAVE_FAILED, e.message)
        } catch (e: JSONException) {
            notices + StorageNotice(StorageNoticeKind.USER_SAVE_FAILED, e.message)
        }
    }

    @Synchronized
    fun saveMarket(m: MarketData) {
        try {
            writeAtomic(marketFile, Codec.encodeMarket(m.pruneSnapshots(System.currentTimeMillis())).toByteArray(Charsets.UTF_8))
        } catch (_: IOException) {
            // Keep running on the in-memory cache.
        }
    }

    @Synchronized
    fun loadLedger(market: MarketData = MarketData(), now: Long = System.currentTimeMillis()): LedgerLoad {
        if (restoreRecoveryFailed) return blockLedgerWrites("Restore recovery is pending")
        ledgerReadFailure?.let { return it }
        val ledgerSource = try {
            readBytes(ledgerFile)
        } catch (e: IOException) {
            return blockLedgerWrites(e.message)
        }
        val existing = try {
            ledgerSource?.let { LedgerCodec.decode(decodeText(it)) }
        } catch (e: JSONException) {
            return recoverLedger(checkNotNull(ledgerSource), market, now)
        }
        if (existing != null) {
            val notice = when {
                existing.isReadOnly -> StorageNotice(StorageNoticeKind.LEDGER_FUTURE_VERSION, existing.version.toString())
                existing.rawRows != RawLedgerRows() -> StorageNotice(StorageNoticeKind.LEDGER_ROWS_PRESERVED)
                else -> null
            }
            return LedgerLoad(existing, listOfNotNull(notice))
        }
        return try {
            val source = readBytes(userFile)
            val holdings = source?.let(::decodeUser)?.holdings.orEmpty()
            if (source == null || holdings.isEmpty()) return LedgerLoad(Ledger())
            val ledger = migrateHoldings(holdings, market, now)
            if (!Files.exists(legacyBackup.toPath(), NOFOLLOW_LINKS)) {
                try {
                    writeAtomic(legacyBackup, source, replace = false)
                } catch (_: FileAlreadyExistsException) {
                    // Another writer already made the backup.
                }
            }
            if (!Files.isRegularFile(legacyBackup.toPath(), NOFOLLOW_LINKS)) {
                throw IOException("Legacy holdings backup is unavailable")
            }
            saveLedger(ledger)
            LedgerLoad(ledger)
        } catch (e: Exception) {
            ledgerUnavailable(e.message, canUseLegacyHoldings = true)
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun saveLedger(ledger: Ledger) {
        if (restoreRecoveryFailed) throw IOException("Restore recovery is pending")
        if (ledgerReadFailure != null) throw IOException("Ledger could not be opened this session")
        if (ledger.isReadOnly) throw IOException("Unsupported ledger version ${ledger.version}")
        val existing = try {
            readBytes(ledgerFile)?.let { LedgerCodec.decode(decodeText(it)) }
        } catch (e: IOException) {
            blockLedgerWrites(e.message)
            throw e
        } catch (e: JSONException) {
            throw IOException("Existing ledger is unreadable", e)
        }
        if (existing != null) {
            if (existing.isReadOnly) throw IOException("Unsupported ledger version ${existing.version}")
            if (existing.rawRows != ledger.rawRows) throw IOException("Unrecognized ledger rows changed on disk")
        }
        writeAtomic(ledgerFile, LedgerCodec.encode(ledger).toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    internal fun backupSnapshot(userJson: String, ledger: Ledger): BackupSnapshot {
        ensureBackupStorage()
        val source = readBytes(userFile)?.let(::decodeText)
        val user = JSONObject(source ?: userJson)
        val current = JSONObject(userJson)
        user.remove("widgetConfigsDetached")
        current.keys().forEach { user.put(it, current.get(it)) }
        val ledgerJson = readBytes(ledgerFile)?.let(::decodeText) ?: LedgerCodec.encode(ledger)
        return BackupSnapshot(user.toString(), ledgerJson)
    }

    @Synchronized
    internal fun restoreBackup(snapshot: BackupSnapshot, current: BackupSnapshot) {
        ensureBackupStorage()
        try {
            backupFiles.restore(snapshot, current)
        } finally {
            if (backupFiles.hasPendingRestore()) restoreRecoveryFailed = true
        }
    }

    private fun ensureBackupStorage() {
        if (restoreRecoveryFailed || userReadFailedAtStartup || ledgerReadFailure != null) {
            throw IOException("Backup storage is unavailable")
        }
    }

    private fun recoverUser(now: Long, reason: Exception): StorageNotice {
        return try {
            val archived = archiveCorruptFile(userFile, now)
            StorageNotice(StorageNoticeKind.USER_RECOVERED, archived ?: userFile.name)
        } catch (e: IOException) {
            StorageNotice(StorageNoticeKind.USER_UNAVAILABLE, e.message ?: reason.message)
        }
    }

    private fun recoverLedger(source: ByteArray, market: MarketData, now: Long): LedgerLoad {
        if (userReadFailedAtStartup) return blockLedgerWrites("Could not load ${userFile.name} at startup")
        val current: UserData?
        val backup: UserData?
        try {
            current = readRecoverySnapshot(userFile)
            backup = if (current == null) readRecoverySnapshot(legacyBackup) else null
        } catch (e: IOException) {
            return blockLedgerWrites(e.message)
        }
        val holdings = (current ?: backup)?.holdings.orEmpty()
        val archived = try {
            archiveCorruptFile(ledgerFile, now, source)
        } catch (e: IOException) {
            return ledgerUnavailable(e.message, canUseLegacyHoldings = true)
        }
        if (archived == null) return loadLedger(market, now)
        val notice = StorageNotice(
            if (backup != null) StorageNoticeKind.LEDGER_RECOVERED_FROM_BACKUP else StorageNoticeKind.LEDGER_RECOVERED,
            archived,
        )
        return try {
            val ledger = migrateHoldings(holdings, market, now)
            // Keep the corrupt file in place until its replacement is ready to commit.
            writeAtomic(ledgerFile, LedgerCodec.encode(ledger).toByteArray(Charsets.UTF_8))
            LedgerLoad(ledger, listOf(notice))
        } catch (e: Exception) {
            ledgerUnavailable(e.message, canUseLegacyHoldings = true, notices = listOf(notice))
                .copy(legacyHoldings = holdings)
        }
    }

    private fun readRecoverySnapshot(file: File): UserData? = try {
        readBytes(file)?.let(::decodeUser)
    } catch (_: JSONException) {
        null
    }

    private fun blockLedgerWrites(detail: String?): LedgerLoad =
        ledgerUnavailable(detail, canUseLegacyHoldings = true).also { ledgerReadFailure = it }

    private fun ledgerUnavailable(
        detail: String?,
        canUseLegacyHoldings: Boolean = false,
        notices: List<StorageNotice> = emptyList(),
    ) = LedgerLoad(null, notices + StorageNotice(StorageNoticeKind.LEDGER_UNAVAILABLE, detail), canUseLegacyHoldings)

    private fun archiveCorruptFile(file: File, now: Long, contents: ByteArray? = null): String? {
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) {
            if (Files.notExists(file.toPath(), NOFOLLOW_LINKS)) return null
            throw IOException("Cannot move ${file.name}")
        }
        var timestamp = now
        while (true) {
            val archived = File(dir, "${file.nameWithoutExtension}.corrupt-$timestamp.json")
            try {
                if (contents == null) Files.move(file.toPath(), archived.toPath())
                else writeAtomic(archived, contents, replace = false)
                return archived.name
            } catch (_: FileAlreadyExistsException) {
                timestamp++
            } catch (_: NoSuchFileException) {
                return null
            }
        }
    }

    private fun decodeUser(bytes: ByteArray): UserData {
        val text = decodeText(bytes)
        val tokener = JSONTokener(text)
        if (tokener.nextValue() !is JSONObject || tokener.nextClean() != '\u0000') {
            throw JSONException("Invalid user file")
        }
        return Codec.decodeUser(text)
    }

    private fun decodeText(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (e: CharacterCodingException) {
        throw JSONException("Invalid UTF-8 in storage file").apply { initCause(e) }
    }

    private fun readBytes(file: File): ByteArray? = try {
        readFile(file)
    } catch (_: NoSuchFileException) {
        null
    }

    private fun writeAtomic(target: File, bytes: ByteArray, replace: Boolean = true) {
        val directory = Files.createDirectories(dir.toPath())
        val tmp = Files.createTempFile(directory, target.name, ".tmp")
        try {
            FileOutputStream(tmp.toFile()).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (replace) Files.move(tmp, target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            else Files.move(tmp, target.toPath())
        } finally {
            Files.deleteIfExists(tmp)
        }
    }
}
