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
import io.github.kopecmi8.hasstiles.widget.WidgetUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Fallback when there's no live connection: fetches states over REST every 15 minutes. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // A call still on its way would have its entities left out of the refresh.
        withTimeoutOrNull(CALLS_WAIT_MS) { HaCommands.join() }
        val refreshed = refresh(applicationContext)
        // Without live updates Android may end the app as soon as this returns.
        WidgetUpdater.catchUp(applicationContext)
        val again = !refreshed && Reachability.offline.value && inputData.getBoolean(KEY_RETRY, false) && runAttemptCount < MAX_RETRIES
        return if (again) Result.retry() else Result.success()
    }

    companion object {
        private const val PERIODIC = "refresh_periodic"
        private const val KEY_RETRY = "retry"
        private const val MAX_RETRIES = 3

        /** Longer than a call takes to time out. */
        private const val CALLS_WAIT_MS = 40_000L
        private const val NOW = "refresh_now"
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Fetches all states once. Returns false when it failed. */
        suspend fun refresh(context: Context): Boolean {
            val server = Settings.server(context)
            if (!server.isConfigured) return false
            val ids = WidgetConfigStore.allEntityIds(context)
            if (ids.isEmpty()) return true
            return try {
                val loaded = HaRestClient(server).states()
                val fetched = loaded.all.filter { it.entityId in ids }
                if (loaded.complete) StateRepository.loadedAll(ids, loaded.all.map { it.entityId }.toSet())
                StateRepository.upsertAll(HaCommands.withoutCallsInFlight(fetched))
                if (fetched.any { it.domain == "climate" }) HaRestClient(server).loadTemperatureUnit()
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
            }
        }

        /**
         * On Wi-Fi the away address may be taken although the phone is at home: right after Wi-Fi
         * connects, or while Home Assistant restarts, mDNS may not find it yet. Tries the home one
         * a few more times, so items shown only at home don't stay hidden until the next network.
         */
        suspend fun recheckHomeWhenAway(context: Context) {
            HaEndpoint.active.collectLatest { active ->
                if (active?.kind != HaEndpoint.Kind.REMOTE) return@collectLatest
                if (!WidgetConfigStore.followsConnectionFlow(context).first()) return@collectLatest
                for (wait in HOME_RECHECKS_MS) {
                    delay(wait)
                    if (!HaEndpoint.recheckHome(Settings.server(context))) break
                }
            }
        }

        private const val NETWORK_SETTLE_MS = 3_000L

        /** Not for long: on somebody else's Wi-Fi the home address never answers. */
        private val HOME_RECHECKS_MS = listOf(20_000L, 60_000L, 180_000L, 600_000L)

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
