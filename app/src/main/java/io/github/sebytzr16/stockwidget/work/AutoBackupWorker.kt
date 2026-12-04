package io.github.sebytzr16.stockwidget.work

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.sebytzr16.stockwidget.core.AutoBackupFrequency
import io.github.sebytzr16.stockwidget.repository
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Scheduled auto-backup. Writes the same JSON a manual export does to the folder the user
 * picked (an ACTION_OPEN_DOCUMENT_TREE tree URI) and keeps the newest five files.
 */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.repository
        val settings = repo.settings
        if (settings.autoBackup == AutoBackupFrequency.OFF) return Result.success()
        val folder = settings.autoBackupFolder
        if (folder.isBlank()) return Result.success()
        return try {
            // The user may switch folders or turn backups off while this run is in flight; the
            // runner rechecks this before committing and before pruning, so the file never lands
            // in a destination the setting no longer names.
            val name = AutoBackupRunner.run(
                applicationContext,
                Uri.parse(folder),
                stillAllowed = {
                    val current = repo.settings
                    current.autoBackup != AutoBackupFrequency.OFF && current.autoBackupFolder == folder
                },
            )
            repo.recordAutoBackup(succeeded = true, fileName = name)
            Result.success()
        } catch (cancelled: CancellationException) {
            // WorkManager stopped this run; report it as cancelled, not as a failed backup, and
            // let the cancellation propagate instead of recording a spurious failure.
            throw cancelled
        } catch (_: Exception) {
            // A revoked folder permission or a missing folder is not retried forever; the
            // setting screen shows the failed result so the user can pick the folder again.
            repo.recordAutoBackup(succeeded = false, fileName = null)
            Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "auto_backup"

        /**
         * (Re)schedules the periodic auto-backup, or cancels it when turned off. The default
         * policy keeps an already-enqueued run, so a process start does not push the next backup
         * another full period out; a deliberate frequency change passes [ExistingPeriodicWorkPolicy.UPDATE].
         */
        fun schedule(
            context: Context,
            frequency: AutoBackupFrequency,
            policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.KEEP,
        ) {
            val work = WorkManager.getInstance(context)
            if (frequency == AutoBackupFrequency.OFF) {
                work.cancelUniqueWork(PERIODIC)
                return
            }
            val days = if (frequency == AutoBackupFrequency.WEEKLY) 7L else 1L
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(days, TimeUnit.DAYS)
                .setInitialDelay(untilNextRun(frequency), TimeUnit.MILLISECONDS)
                .build()
            work.enqueueUniquePeriodicWork(PERIODIC, policy, request)
        }

        /** The first run is one period out, so a fresh setting does not back up on every open. */
        private fun untilNextRun(frequency: AutoBackupFrequency): Long {
            val days = if (frequency == AutoBackupFrequency.WEEKLY) 7L else 1L
            return Duration.ofDays(days).toMillis()
        }
    }
}
