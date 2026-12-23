package io.github.kopecmi8.hasstiles.ha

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
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** Fallback when there's no live connection: fetches states over REST every 15 minutes. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        refresh(applicationContext)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "refresh_periodic"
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
                Reachability.reached()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A rejected token has its own message, and any other answer means HA is there.
                // An open live connection knows better than one failed request.
                if (TokenRules.of(e) == HaFailure.UNREACHABLE && LiveStatusHolder.status.value != LiveStatus.CONNECTED) {
                    Reachability.lost()
                }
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

        fun refreshSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(network).build(),
            )
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
