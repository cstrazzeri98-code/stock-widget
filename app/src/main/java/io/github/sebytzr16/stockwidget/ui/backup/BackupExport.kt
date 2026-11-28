package io.github.sebytzr16.stockwidget.ui.backup

import io.github.sebytzr16.stockwidget.core.backup.BackupException
import io.github.sebytzr16.stockwidget.core.backup.BackupProblem
import java.io.Closeable

internal interface ExportDestination : Closeable {
    fun write(contents: ByteArray)
    fun signalFailure()
}

internal fun writeBackupDocument(
    contents: ByteArray,
    open: () -> ExportDestination,
    delete: () -> Boolean,
) {
    try {
        val destination = open()
        try {
            destination.write(contents)
            destination.close()
        } catch (failure: Exception) {
            runCatching(destination::signalFailure)
            runCatching(destination::close)
            throw failure
        }
    } catch (failure: Exception) {
        if (runCatching(delete).getOrDefault(false)) throw failure
        throw BackupException(BackupProblem.PARTIAL_EXPORT)
    }
}
