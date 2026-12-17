package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import android.util.Log
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Service calls shared by widget taps and the control sheet. */
object HaCommands {
    /** Outlives the screen that asked: closing the sheet right after a tap must not cancel the call. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Calls [domain].[service] on [entityId]. [optimistic] is shown at once and rolled back if the
     * call fails; [afterLocalChange] runs after either, for a widget that wants to redraw right away.
     */
    suspend fun call(
        context: Context,
        entityId: String,
        domain: String,
        service: String,
        data: JsonObject = JsonObject(emptyMap()),
        optimistic: ((EntityState) -> EntityState)? = null,
        afterLocalChange: suspend () -> Unit = {},
    ): Boolean {
        val server = Settings.server(context)
        if (!server.isConfigured) return false
        val before = StateRepository.states.value[entityId]
        if (optimistic != null && before != null) {
            StateRepository.upsert(optimistic(before))
            afterLocalChange()
        }
        return try {
            val body = JsonObject(data + ("entity_id" to JsonPrimitive(entityId)))
            StateRepository.upsertAll(HaRestClient(server).callService(domain, service, body))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$domain.$service failed for $entityId: ${e.message}")
            if (optimistic != null && before != null) {
                StateRepository.upsert(before)
                afterLocalChange()
            }
            false
        }
    }

    /** Fire and forget, for UI callbacks. */
    fun launch(
        context: Context,
        entityId: String,
        domain: String,
        service: String,
        data: JsonObject = JsonObject(emptyMap()),
        optimistic: ((EntityState) -> EntityState)? = null,
        afterLocalChange: suspend () -> Unit = {},
    ): Job {
        val app = context.applicationContext
        return scope.launch { call(app, entityId, domain, service, data, optimistic, afterLocalChange) }
    }

    /** Fetches one entity, so a screen opened from the widget shows its state as it is now. */
    suspend fun refresh(context: Context, entityId: String) {
        val server = Settings.server(context)
        if (!server.isConfigured) return
        try {
            HaRestClient(server).state(entityId)?.let(StateRepository::upsert)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not refresh $entityId: ${e.message}")
        }
    }

    private const val TAG = "HaCommands"
}
