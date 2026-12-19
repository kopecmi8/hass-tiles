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
import kotlinx.serialization.json.JsonArray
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
    ): Boolean = call(context, listOf(entityId), domain, service, data, optimistic, afterLocalChange)

    /**
     * [call] for several entities at once, in one service call: a room's lights, say. [optimistic]
     * applies to each of them.
     */
    suspend fun call(
        context: Context,
        entityIds: List<String>,
        domain: String,
        service: String,
        data: JsonObject = JsonObject(emptyMap()),
        optimistic: ((EntityState) -> EntityState)? = null,
        afterLocalChange: suspend () -> Unit = {},
    ): Boolean {
        if (entityIds.isEmpty()) return false
        val server = Settings.server(context)
        if (!server.isConfigured) return false
        if (server.tokenRejected) {
            TokenRejection.tellUser(context)
            return false
        }
        val before = entityIds.mapNotNull { StateRepository.states.value[it] }
        val shown = if (optimistic != null) before.map(optimistic) else emptyList()
        if (shown.isNotEmpty()) {
            StateRepository.upsertAll(shown)
            afterLocalChange()
        }
        return try {
            val target = entityIds.singleOrNull()?.let(::JsonPrimitive)
                ?: JsonArray(entityIds.map(::JsonPrimitive))
            val body = JsonObject(data + ("entity_id" to target))
            StateRepository.upsertAll(HaRestClient(server).callService(domain, service, body))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$domain.$service failed for ${entityIds.joinToString()}: ${e.message}")
            // Otherwise the tile just flips back, and nothing says why.
            if (TokenRules.of(e) == HaFailure.TOKEN_REJECTED) TokenRejection.tellUser(context)
            if (shown.isNotEmpty()) {
                shown.zip(before).forEach { (shownState, beforeState) ->
                    StateRepository.change(shownState.entityId) { current -> rolledBack(current, shownState, beforeState) }
                }
                afterLocalChange()
            }
            false
        }
    }

    /**
     * What a failed call leaves: the state from before, unless the entity changed meanwhile. After
     * a timeout HA has often run the service anyway, and the live connection may already have
     * brought the real state, which must not be overwritten.
     */
    internal fun rolledBack(current: EntityState?, shown: EntityState, before: EntityState): EntityState? =
        if (current == shown) before else current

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

    /** Fire and forget for several entities, see the other [call]. */
    fun launch(
        context: Context,
        entityIds: List<String>,
        domain: String,
        service: String,
        data: JsonObject = JsonObject(emptyMap()),
        optimistic: ((EntityState) -> EntityState)? = null,
        afterLocalChange: suspend () -> Unit = {},
    ): Job {
        val app = context.applicationContext
        return scope.launch { call(app, entityIds, domain, service, data, optimistic, afterLocalChange) }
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
