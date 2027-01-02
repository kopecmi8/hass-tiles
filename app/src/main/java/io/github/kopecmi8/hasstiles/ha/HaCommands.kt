package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import android.util.Log
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ui.ErrorToast
import io.github.kopecmi8.hasstiles.widget.WidgetDrawer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Service calls shared by widget taps and the control sheet. */
object HaCommands {
    /** Outlives the screen that asked: closing the sheet right after a tap must not cancel the call. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Entities with a service call in flight, and how many calls. */
    private val inFlight = mutableMapOf<String, Int>()

    /** How many of [launch] and [launchRefresh] are still running. */
    private val running = MutableStateFlow(0)

    /** Waits until nothing launched here is running, what it changes drawn included. */
    suspend fun join() {
        running.first { it == 0 }
    }

    /**
     * Runs [block] in [scope]. One that takes long outlasts the tap or screen it comes from, and without
     * live updates Android may then stop the app before the answer, or the way back after a
     * failure, is on the widget. So a [RefreshWorker] keeps it running until then.
     */
    private fun launchKept(app: Context, block: suspend () -> Unit): Job {
        running.update { it + 1 }
        val job = scope.launch { block() }
        job.invokeOnCompletion { running.update { it - 1 } }
        if (WidgetDrawer.drawsItself) scope.launch {
            if (withTimeoutOrNull(KEEP_AFTER_MS) { job.join() } == null && LiveStatusHolder.status.value == LiveStatus.OFF) {
                RefreshWorker.refreshSoon(app)
            }
        }
        return job
    }

    internal fun begin(entityIds: List<String>) = synchronized(inFlight) {
        entityIds.forEach { inFlight[it] = (inFlight[it] ?: 0) + 1 }
    }

    internal fun end(entityIds: List<String>) = synchronized(inFlight) {
        entityIds.forEach { id ->
            val left = (inFlight[id] ?: 1) - 1
            if (left > 0) inFlight[id] = left else inFlight.remove(id)
        }
    }

    /**
     * [states] without the entities a service call is still busy with. A refresh while a light is
     * turning on gets "off" from Home Assistant until the light reports back, often a second later;
     * it would put the light back to off over the optimistic "on". The call's answer, or the live
     * connection, brings the real state.
     */
    fun withoutCallsInFlight(states: Collection<EntityState>): List<EntityState> = synchronized(inFlight) {
        states.filter { it.entityId !in inFlight }
    }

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
     * [call] for several entities at once, in one service call: a group's lights, say. [optimistic]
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
            ErrorToast.show(context, R.string.toast_token_rejected)
            return false
        }
        val before = entityIds.mapNotNull { StateRepository.states.value[it] }
        val agesBefore = before.associate { it.entityId to StateRepository.ageOf(it.entityId) }
        val shown = if (optimistic != null) before.map(optimistic) else emptyList()
        begin(entityIds)
        return try {
            if (shown.isNotEmpty()) {
                StateRepository.upsertAll(shown)
                afterLocalChange()
            }
            val target = entityIds.singleOrNull()?.let(::JsonPrimitive)
                ?: JsonArray(entityIds.map(::JsonPrimitive))
            val body = JsonObject(data + ("entity_id" to target))
            StateRepository.upsertAll(HaRestClient(server).callService(domain, service, body))
            if (domain in SETTLED_DOMAINS) {
                val app = context.applicationContext
                launchKept(app) { settle(entityIds) { refresh(app, it) } }.invokeOnCompletion { failure ->
                    // Apart from the looks before, as a [RefreshWorker] waits for what is kept.
                    if (failure == null) scope.launch { settle(entityIds, SETTLE_LATER_MS, forAll = 0) { refresh(app, it) } }
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$domain.$service failed for ${entityIds.joinToString()}: ${e.message}")
            // Otherwise the tile just flips back, and nothing says why.
            when {
                // Told that it failed, the user would tap again and run it twice.
                e is ServiceStillRunning -> Unit
                e is HaException.Http && e.isFromGateway -> ErrorToast.show(context, R.string.toast_unreachable)
                else -> when (TokenRules.of(e)) {
                    HaFailure.TOKEN_REJECTED -> ErrorToast.show(context, R.string.toast_token_rejected)
                    HaFailure.REDIRECTED -> ErrorToast.show(context, R.string.toast_redirected)
                    HaFailure.UNREACHABLE -> ErrorToast.show(context, R.string.toast_unreachable)
                    // One that stays as it was must not go unnoticed: a wrong code, an open window, a robot that is offline.
                    HaFailure.SERVER_ERROR -> when (domain) {
                        "alarm_control_panel" -> ErrorToast.show(context, R.string.toast_alarm_refused)
                        "lock" -> ErrorToast.show(context, R.string.toast_lock_refused)
                        "vacuum", "lawn_mower" -> ErrorToast.show(
                            context, if (service == "clean_area") R.string.control_clean_areas_send_failed else R.string.toast_robot_refused,
                        )
                    }
                }
            }
            if (shown.isNotEmpty()) {
                shown.zip(before).forEach { (shownState, beforeState) ->
                    // Home Assistant may have run it all the same: a refresh on its way knows better.
                    StateRepository.change(shownState.entityId, at = agesBefore[shownState.entityId]) { current ->
                        rolledBack(current, shownState, beforeState)
                    }
                }
                afterLocalChange()
            }
            false
        } finally {
            end(entityIds)
        }
    }

    /**
     * Fetches the real state of [entityIds] ([SETTLED_DOMAINS]) a while after a call. Locks show as locking or
     * unlocking since the tap, and one that was already so, or didn't move, reports nothing that would
     * end it; without live updates nor does one that finished later. A door mustn't look locked when it
     * isn't, so this doesn't wait for the next refresh. Nor may a robot that has set off look docked: a
     * tap to pause it would start it again. Nor may a script that has ended still offer to be stopped, or a
     * cover that has closed. With live updates they report that themselves. The first [forAll] looks are
     * for all, those after them only while something still moves or runs: a garage door takes its time,
     * and a script may wait for minutes.
     */
    internal suspend fun settle(
        entityIds: List<String>,
        waits: List<Long> = SETTLE_CHECKS_MS,
        forAll: Int = SETTLE_CHECKS_ALL,
        refresh: suspend (String) -> Unit,
    ) {
        fun anyIn(states: Set<String>, ids: List<String>) = ids.any { StateRepository.states.value[it]?.state in states }
        waits.forEachIndexed { i, wait ->
            if (i >= forAll && !anyIn(MOVING, entityIds) && !anyIn(RUNNING, entityIds.filter { it.startsWith("script.") })) return
            delay(wait)
            val lockMoving = anyIn(LOCK_MOVING, entityIds.filter { it.startsWith("lock.") })
            if (!lockMoving && LiveStatusHolder.status.value == LiveStatus.CONNECTED) return
            entityIds.forEach { refresh(it) }
        }
    }

    /**
     * What a failed call leaves: the state from before, unless the entity changed meanwhile. After
     * a timeout HA has often run the service anyway, and the live connection may already have
     * brought the real state, which must not be overwritten.
     */
    internal fun rolledBack(current: EntityState?, shown: EntityState, before: EntityState): EntityState? =
        if (current == shown) before else current

    /**
     * Fire and forget, for UI callbacks. [onDone] gets whether the call went through, even after
     * the screen that asked has closed.
     */
    fun launch(
        context: Context,
        entityId: String,
        domain: String,
        service: String,
        data: JsonObject = JsonObject(emptyMap()),
        optimistic: ((EntityState) -> EntityState)? = null,
        afterLocalChange: suspend () -> Unit = {},
        onDone: suspend (Boolean) -> Unit = {},
    ): Job {
        val app = context.applicationContext
        return launchKept(app) { onDone(call(app, entityId, domain, service, data, optimistic, afterLocalChange)) }
    }

    /** Fire and forget for several entities, see the other [call] and [launch]. */
    fun launch(
        context: Context,
        entityIds: List<String>,
        domain: String,
        service: String,
        data: JsonObject = JsonObject(emptyMap()),
        optimistic: ((EntityState) -> EntityState)? = null,
        afterLocalChange: suspend () -> Unit = {},
        onDone: suspend (Boolean) -> Unit = {},
    ): Job {
        val app = context.applicationContext
        return launchKept(app) { onDone(call(app, entityIds, domain, service, data, optimistic, afterLocalChange)) }
    }

    /** Runs [block], which ends in a service call, to its end even if the screen that asked closes meanwhile. */
    fun launchBefore(context: Context, block: suspend () -> Unit): Job = launchKept(context.applicationContext, block)

    /** [RefreshWorker.refresh] that goes on even if whoever asked stops waiting; [onDone] runs after it. */
    fun launchRefresh(context: Context, onDone: suspend () -> Unit): Job {
        val app = context.applicationContext
        return launchKept(app) {
            RefreshWorker.refresh(app)
            onDone()
        }
    }

    /** Fetches one entity, so a screen opened from the widget shows its state as it is now. */
    suspend fun refresh(context: Context, entityId: String) {
        val server = Settings.server(context)
        if (!server.isConfigured) return
        try {
            val since = StateRepository.loadStarts()
            HaRestClient(server).state(entityId)?.let { StateRepository.upsertLoaded(withoutCallsInFlight(listOf(it)), since) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not refresh $entityId: ${e.message}")
        }
    }

    private const val TAG = "HaCommands"

    private val LOCK_MOVING = setOf("locking", "unlocking", "opening")
    private val MOVING = LOCK_MOVING + "closing" + "returning"

    /** A script's. Anything else may be on for good. */
    private val RUNNING = setOf("on")

    /** Domains whose state follows a call only a while later, and matters for what the next tap does, see [settle]. */
    private val SETTLED_DOMAINS = setOf("lock", "vacuum", "lawn_mower", "cover", "valve", "media_player", "script", "climate")

    /** A bolt takes a few seconds; the second look is for slow ones, and for robots; the third for what still moves or runs. */
    private val SETTLE_CHECKS_MS = listOf(3_000L, 10_000L, 30_000L)

    /** How many of those looks are for all. */
    private const val SETTLE_CHECKS_ALL = 2

    /** The looks after those, for what goes on for minutes; then it is up to the next refresh. */
    private val SETTLE_LATER_MS = listOf(60_000L, 120_000L, 240_000L)

    /** Before the broadcast of a tap on the widget ends, which is after 5 s. */
    private const val KEEP_AFTER_MS = 4_000L
}
