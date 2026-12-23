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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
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

        /** The widgets' entities the last full refresh didn't get. */
        @Volatile private var missingBefore: Set<String> = emptySet()

        /** Fetches all states once. Returns false when it failed. */
        suspend fun refresh(context: Context): Boolean {
            val server = Settings.server(context)
            if (!server.isConfigured) return false
            val ids = WidgetConfigStore.allEntityIds(context)
            if (ids.isEmpty()) return true
            return try {
                val fetched = HaRestClient(server).states().filter { it.entityId in ids }
                // One Home Assistant no longer has would keep its last state for good, and with
                // it whatever a condition on it decided; unknown, it doesn't hide anything. Only
                // when missing twice in a row: while Home Assistant starts, the entities of an
                // integration still loading are missing too.
                val missing = ids - fetched.map { it.entityId }.toSet()
                StateRepository.removeAll(missing intersect missingBefore)
                missingBefore = missing
                StateRepository.upsertAll(HaCommands.withoutCallsInFlight(fetched))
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

        /**
         * After the phone changes network, fetches the states once, if a widget shows something only
         * at home or only away: that picks the address for the new network ([ConnectionPlace]) also
         * while the screen is off and nothing else talks to Home Assistant.
         */
        suspend fun refreshOnNetworkChange(context: Context) {
            // Also the first value: the place saved before the process ended may be another network's.
            HaEndpoint.networkChanges.collectLatest {
                if (!WidgetConfigStore.followsConnectionFlow(context).first()) return@collectLatest
                // Switching from one network to another often goes through none.
                delay(NETWORK_SETTLE_MS)
                refreshSoon(context, retry = true)
                // Right after Wi-Fi connects mDNS may not find Home Assistant yet, and the away
                // address answers instead: once more a little later, so it isn't taken for away.
                delay(HOME_RECHECK_MS)
                if (ConnectionPlace.home.value == false && HaEndpoint.mayFindHomeLater(Settings.server(context))) {
                    HaEndpoint.invalidate()
                    refreshSoon(context, retry = true)
                }
            }
        }

        private const val NETWORK_SETTLE_MS = 3_000L
        private const val HOME_RECHECK_MS = 20_000L

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
