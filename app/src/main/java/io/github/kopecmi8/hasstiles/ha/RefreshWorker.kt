package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** Fallback when there's no live connection: fetches states over REST every 15 minutes. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val refreshed = refresh(applicationContext)
        val again = !refreshed && Reachability.offline.value && inputData.getBoolean(KEY_RETRY, false) && runAttemptCount < MAX_RETRIES
        return if (again) Result.retry() else Result.success()
    }

    companion object {
        private const val PERIODIC = "refresh_periodic"
        private const val KEY_RETRY = "retry"
        private const val MAX_RETRIES = 3
        private const val NOW = "refresh_now"
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Fetches all states once. Returns false when it failed. */
        suspend fun refresh(context: Context): Boolean {
            val server = Settings.server(context)
            if (!server.isConfigured) return false
            val ids = WidgetConfigStore.allEntityIds(context)
            if (ids.isEmpty()) return true
            return try {
                StateRepository.upsertAll(HaCommands.withoutCallsInFlight(HaRestClient(server).states().filter { it.entityId in ids }))
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i("RefreshWorker", "Refresh failed: ${e.message}")
                false
            }
        }

        fun schedulePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).setConstraints(network).build(),
            )
        }

        /** [retry]: a few more tries, 10 s and more apart, while Home Assistant can't be reached. */
        fun refreshSoon(context: Context, retry: Boolean = false) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setConstraints(network)
                    .setInputData(workDataOf(KEY_RETRY to retry))
                    .setBackoffCriteria(BackoffPolicy.LINEAR, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                    .build(),
            )
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
