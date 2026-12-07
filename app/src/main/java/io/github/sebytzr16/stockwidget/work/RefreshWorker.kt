package io.github.sebytzr16.stockwidget.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import io.github.sebytzr16.stockwidget.core.RefreshSchedule
import io.github.sebytzr16.stockwidget.repository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Background refresh for widgets and alerts. The periodic run skips the network while all
 * tracked markets are closed ("Only while markets are open"); crypto keeps it going.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = applicationContext.repository
        val now = inputData.getBoolean(KEY_NOW, false)
        val chain = inputData.getBoolean(KEY_CHAIN, false)
        val failed = try {
            // Date-only reminders do not wait for an open market or a fresh price.
            repo.refreshReminderFundamentals()
            repo.checkDateReminders()
            if (!now && !repo.shouldRefreshInBackground(System.currentTimeMillis())) {
                false
            } else {
                val result = repo.refresh(force = now)
                result.ok == 0 && result.failed > 0
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!chain) throw e
            Log.w("RefreshWorker", "Background refresh failed", e)
            true
        }
        return when (RefreshSchedule.completion(failed, runAttemptCount, chain, repo.settings.refreshMinutes)) {
            RefreshSchedule.Completion.RETRY -> Result.retry()
            RefreshSchedule.Completion.CONTINUE_CHAIN -> {
                val work = WorkManager.getInstance(applicationContext)
                val successorTag = "$CHAIN-after-$id"
                // A process can stop after committing the enqueue but before reporting success.
                if (work.getWorkInfosByTagFlow(successorTag).first().isEmpty()) {
                    enqueueSuccessor(applicationContext, successorTag)?.await()
                }
                Result.success()
            }
            RefreshSchedule.Completion.DONE -> Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "refresh_periodic"
        private const val LEGACY_CHAIN = "refresh_chain"
        private const val CHAIN = "refresh_chain_v2"
        private const val NOW = "refresh_now"
        private const val KEY_NOW = "now"
        private const val KEY_CHAIN = "chain"

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /**
         * (Re)schedules the background refresh. 15 minutes and up use a periodic job; Live and
         * 5 minutes use a self-rescheduling one-off chain because WorkManager's minimum periodic
         * interval is 15 minutes. The other schedule is cancelled so only one stays active.
         */
        @Synchronized
        fun schedule(context: Context, minutes: Int) {
            val work = WorkManager.getInstance(context)
            // Previously enqueued chain requests did not identify themselves in their input.
            work.cancelUniqueWork(LEGACY_CHAIN)
            if (RefreshSchedule.usesChain(minutes)) {
                work.cancelUniqueWork(PERIODIC)
                // Keep a chain that is already pending: app start and widget updates call this on
                // every process start, and REPLACE would push the next run back each time.
                work.enqueueUniqueWork(CHAIN, ExistingWorkPolicy.KEEP, chainRequest())
            } else {
                work.cancelUniqueWork(CHAIN)
                val request = PeriodicWorkRequestBuilder<RefreshWorker>(
                    RefreshSchedule.periodicMinutes(minutes).toLong(),
                    TimeUnit.MINUTES,
                )
                    .setConstraints(online)
                    .build()
                work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
            }
        }

        @Synchronized
        private fun enqueueSuccessor(context: Context, tag: String): androidx.work.Operation? {
            if (!RefreshSchedule.usesChain(context.repository.settings.refreshMinutes)) return null
            // APPEND makes the successor wait for this request's success and inherit cancellation.
            return WorkManager.getInstance(context).enqueueUniqueWork(CHAIN, ExistingWorkPolicy.APPEND, chainRequest(tag))
        }

        private fun chainRequest(tag: String = CHAIN) = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInitialDelay(RefreshSchedule.CHAIN_MINUTES, TimeUnit.MINUTES)
            .setConstraints(online)
            .setInputData(workDataOf(KEY_CHAIN to true))
            .addTag(tag)
            .build()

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
