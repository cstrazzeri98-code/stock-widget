package io.github.sebytzr16.stockwidget.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.sebytzr16.stockwidget.core.RefreshSchedule
import io.github.sebytzr16.stockwidget.repository
import java.util.concurrent.TimeUnit

/**
 * Background refresh for widgets and alerts. The periodic run skips the network while all
 * tracked markets are closed ("Only while markets are open"); crypto keeps it going.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = applicationContext.repository
        val now = inputData.getBoolean(KEY_NOW, false)
        val result = try {
            // Date-only reminders do not wait for an open market or a fresh price.
            repo.refreshReminderFundamentals()
            repo.checkDateReminders()
            if (!now && !repo.shouldRefreshInBackground(System.currentTimeMillis())) {
                null
            } else {
                repo.refresh(force = now)
            }
        } finally {
            // The five-minute chain is a self-rescheduling one-off; queue the next run whatever
            // happened, even a failed or throwing one, so a single bad run cannot stop it.
            // Re-read the setting right before enqueuing: a run that started before the user
            // switched to a periodic interval must not resurrect the chain schedule() cancelled.
            if (RefreshSchedule.usesChain(repo.settings.refreshMinutes)) enqueueChain(applicationContext, replace = true)
        }
        return when {
            result == null -> Result.success()
            result.ok == 0 && result.failed > 0 && runAttemptCount < 2 -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "refresh_periodic"
        private const val CHAIN = "refresh_chain"
        private const val NOW = "refresh_now"
        private const val KEY_NOW = "now"

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /**
         * (Re)schedules the background refresh. 15 minutes and up use a periodic job; Live and
         * 5 minutes use a self-rescheduling one-off chain because WorkManager's minimum periodic
         * interval is 15 minutes. The other schedule is cancelled so only one stays active.
         */
        fun schedule(context: Context, minutes: Int) {
            val work = WorkManager.getInstance(context)
            if (RefreshSchedule.usesChain(minutes)) {
                work.cancelUniqueWork(PERIODIC)
                // Keep a chain that is already pending: app start and widget updates call this on
                // every process start, and REPLACE would push the next run back each time.
                enqueueChain(context, replace = false)
            } else {
                work.cancelUniqueWork(CHAIN)
                val request = PeriodicWorkRequestBuilder<RefreshWorker>(
                    RefreshSchedule.periodicMinutes(minutes).toLong(),
                    TimeUnit.MINUTES,
                )
                    .setConstraints(online)
                    .build()
                work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
                // A chain run that was already in flight may have re-enqueued after the cancel
                // above (it still saw chain mode when it started). Cancel once more now that the
                // periodic schedule is in place, so the switch never leaves two schedules alive.
                work.cancelUniqueWork(CHAIN)
            }
        }

        /**
         * Queues the next five-minute run. [replace] cancels a pending run (used when a run
         * finishes); otherwise an existing run is kept so a restart cannot postpone the chain.
         */
        private fun enqueueChain(context: Context, replace: Boolean) {
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInitialDelay(RefreshSchedule.CHAIN_MINUTES, TimeUnit.MINUTES)
                .setConstraints(online)
                .build()
            val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            WorkManager.getInstance(context).enqueueUniqueWork(CHAIN, policy, request)
        }

        /** A one-off refresh as soon as there's a network, e.g. right after a widget is placed. */
        fun refreshNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(online)
                .setInputData(workDataOf(KEY_NOW to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
        }
    }
}
