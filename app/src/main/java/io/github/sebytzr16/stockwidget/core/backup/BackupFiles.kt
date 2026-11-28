package io.github.sebytzr16.stockwidget.core.backup

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Called under FileStore's monitor so readers and other writers cannot see a half restore. */
internal class BackupFiles(
    directory: File,
    private val syncDirectory: (Path) -> Unit = ::forceDirectory,
    private val commitMove: (Path, Path) -> Unit = ::replaceAtomically,
) {
    private val dir = directory.toPath().toAbsolutePath()
    private val user = dir.resolve("user.json")
    private val ledger = dir.resolve("ledger.json")
    private val journal = dir.resolve("restore.pending")

    private var uncertain = false

    fun restore(snapshot: BackupSnapshot, current: BackupSnapshot, now: Long = System.currentTimeMillis()) {
        recover()
        if (Files.notExists(dir, NOFOLLOW_LINKS)) {
            Files.createDirectory(dir)
            syncDirectory(dir.parent)
        }
        val oldUser = read(user)
        val oldLedger = read(ledger)
        var time = now
        while (!Files.notExists(safetyCopy(user, time), NOFOLLOW_LINKS) ||
            !Files.notExists(safetyCopy(ledger, time), NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(dir, NOFOLLOW_LINKS) || time == Long.MAX_VALUE) throw IOException("Backup directory unavailable")
            // An indeterminate path status means we cannot safely reserve a name.
            if (listOf(user, ledger).map { safetyCopy(it, time) }.any {
                    !Files.exists(it, NOFOLLOW_LINKS) && !Files.notExists(it, NOFOLLOW_LINKS)
                }) throw IOException("Safety copy unavailable")
            time++
        }
        writeStaged(safetyCopy(user, time), current.userJson.utf8(), replace = false)
        writeStaged(safetyCopy(ledger, time), current.ledgerJson.utf8(), replace = false)
        if (oldUser != null) writeStaged(rollbackCopy(user, time), oldUser, replace = false)
        if (oldLedger != null) writeStaged(rollbackCopy(ledger, time), oldLedger, replace = false)
        syncDirectory(dir)

        val stagedUser = stage(snapshot.userJson.utf8())
        try {
            val stagedLedger = stage(snapshot.ledgerJson.utf8())
            try {
                val marker = "2 $time ${if (oldUser == null) 0 else 1} ${if (oldLedger == null) 0 else 1}"
                try {
                    writeStaged(journal, marker.utf8())
                    syncDirectory(dir)
                    commitMove(stagedUser, user)
                    commitMove(stagedLedger, ledger)
                    syncDirectory(dir)
                    Files.delete(journal)
                    uncertain = true
                    syncDirectory(dir)
                    uncertain = false
                } catch (failure: Exception) {
                    try {
                        if (uncertain) {
                            // The new files are durable, but report failure only after restoring the
                            // old pair or blocking this process from continuing with stale state.
                            writeStaged(journal, marker.utf8())
                        }
                        recover(sweep = false)
                    } catch (recoveryFailure: Exception) {
                        failure.addSuppressed(recoveryFailure)
                    }
                    throw failure
                }
                removeStage(rollbackCopy(user, time))
                removeStage(rollbackCopy(ledger, time))
            } finally {
                removeStage(stagedLedger)
            }
        } finally {
            removeStage(stagedUser)
        }
    }

    /**
     * A surviving marker means the restore was not completed: either neither new file was
     * committed or both were but the marker was not yet deleted. In both cases recovery rolls
     * the pair back to the previous files, so a crash after both moves but before the journal
     * delete undoes the restore. Recovery can be retried. Afterwards it sweeps orphan staging
     * and rollback files and keeps only the newest [KEPT_SAFETY_COPIES] safety copies.
     */
    fun recover(sweep: Boolean = true) {
        recoverJournal()
        if (sweep && Files.notExists(journal, NOFOLLOW_LINKS)) sweepOrphans()
    }

    private fun recoverJournal() {
        val marker = read(journal)?.toString(Charsets.UTF_8)?.split(' ') ?: return
        val legacy = marker.size == 3
        val parts = if (legacy) marker else marker.drop(1)
        val time = parts.firstOrNull()?.toLongOrNull() ?: throw IOException("Invalid restore journal")
        if (parts.size != 3 || (!legacy && marker.first() != "2") ||
            parts.drop(1).any { it != "0" && it != "1" }
        ) throw IOException("Invalid restore journal")

        fun previous(target: Path, existed: String): ByteArray? = if (existed == "0") null else {
            Files.readAllBytes(if (legacy) safetyCopy(target, time) else rollbackCopy(target, time))
        }
        val oldUser = previous(user, parts[1])
        val oldLedger = previous(ledger, parts[2])
        // A marker published just before a failed fsync must be durable before either rollback move.
        syncDirectory(dir)
        if (oldUser != null) writeStaged(user, oldUser) else Files.deleteIfExists(user)
        if (oldLedger != null) writeStaged(ledger, oldLedger) else Files.deleteIfExists(ledger)
        syncDirectory(dir)
        Files.delete(journal)
        uncertain = true
        syncDirectory(dir)
        uncertain = false
        if (!legacy) {
            removeStage(rollbackCopy(user, time))
            removeStage(rollbackCopy(ledger, time))
        }
    }

    /** Best effort: removes leftovers no journal references and old safety copies. */
    private fun sweepOrphans() {
        try {
            val safety = mutableMapOf<Long, MutableList<Path>>()
            Files.newDirectoryStream(dir).use { entries ->
                for (path in entries) {
                    val name = path.fileName.toString()
                    if (name.startsWith("restore-") && (name.endsWith(".tmp") || name.endsWith(".rollback"))) {
                        removeStage(path)
                        continue
                    }
                    val time = safetyCopyTime(name) ?: continue
                    safety.getOrPut(time) { mutableListOf() }.add(path)
                }
            }
            safety.keys.sortedDescending().drop(KEPT_SAFETY_COPIES).forEach { time ->
                safety.getValue(time).forEach(::removeStage)
            }
        } catch (_: IOException) {
            // Retried on the next recovery.
        }
    }

    fun hasPendingRestore(): Boolean = uncertain || !Files.notExists(journal, NOFOLLOW_LINKS)

    private fun rollbackCopy(target: Path, time: Long): Path =
        dir.resolve("restore-$time-${target.fileName}.rollback")

    private fun safetyCopy(target: Path, time: Long): Path =
        dir.resolve("${target.fileName.toString().removeSuffix(".json")}.pre-restore-$time.json")

    private fun read(path: Path): ByteArray? = try {
        Files.readAllBytes(path)
    } catch (_: NoSuchFileException) {
        null
    }

    private fun writeStaged(path: Path, bytes: ByteArray, replace: Boolean = true) {
        val staged = stage(bytes)
        try {
            if (replace) replaceAtomically(staged, path) else Files.move(staged, path)
        } finally {
            removeStage(staged)
        }
    }

    private fun stage(bytes: ByteArray): Path {
        val path = Files.createTempFile(dir, "restore-", ".tmp")
        try {
            FileOutputStream(path.toFile()).use {
                it.write(bytes)
                it.fd.sync()
            }
            return path
        } catch (failure: Exception) {
            removeStage(path)
            throw failure
        }
    }

    private fun removeStage(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (_: IOException) {
            // A leftover temp file is excluded from Android backup.
        }
    }

    private fun String.utf8() = toByteArray(Charsets.UTF_8)
}

internal const val KEPT_SAFETY_COPIES = 3

/** The restore time of a `user.pre-restore-<time>.json` or `ledger.pre-restore-<time>.json` name. */
internal fun safetyCopyTime(name: String): Long? {
    val match = Regex("""(?:user|ledger)\.pre-restore-(\d+)\.json""").matchEntire(name) ?: return null
    return match.groupValues[1].toLongOrNull()
}

private fun replaceAtomically(staged: Path, target: Path) {
    Files.move(staged, target, ATOMIC_MOVE, REPLACE_EXISTING)
}


private fun forceDirectory(path: Path) {
    FileChannel.open(path).use { it.force(true) }
}