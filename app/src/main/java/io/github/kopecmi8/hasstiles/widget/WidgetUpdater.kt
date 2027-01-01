package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.ha.Reachability
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.withIndex
import java.util.concurrent.ConcurrentHashMap

/** Redraws the widgets when what they show changes. */
object WidgetUpdater {
    /** What each widget looked like when last drawn in this process ([WidgetStates.looks]), by app widget ID. */
    private val drawn = ConcurrentHashMap<Int, Any>()
    private val draws = MutableStateFlow(0)

    fun drawn(appWidgetId: Int, looks: Any) {
        drawn[appWidgetId] = looks
        // The states may have changed since the widget took them, and back to what was drawn before,
        // so that change looked like none: compare once more.
        draws.update { it + 1 }
    }

    /**
     * The widget couldn't be drawn. The next change of any state tries again, but nothing sooner: one
     * that never can be would be tried again and again.
     */
    fun failed(appWidgetId: Int) {
        drawn[appWidgetId] = Failed(StateRepository.states.value)
    }

    private class Failed(val states: Map<String, EntityState>)

    fun forget(appWidgetId: Int) {
        drawn.remove(appWidgetId)
    }

    /** Redraws a widget when a state change makes it look different. */
    suspend fun redrawOnChanges(context: Context) = redrawOnChanges(context, { WidgetConfigStore.placedWidgetIds(context) }) { WidgetDrawer.draw(context, it) }

    /**
     * Redraws now what [redrawOnChanges] would in a moment, and returns when it's done, for work that
     * keeps the app running only until it ends. Glance's own drawing has a job that does that.
     */
    suspend fun catchUp(context: Context) {
        if (!WidgetDrawer.drawsItself) return
        val now = WidgetStates.current()
        WidgetConfigStore.placedWidgetIds(context).filter { looksDifferent(context, it, now) }.forEach { WidgetDrawer.draw(context, it) }
    }

    /** [redrawOnChanges] of the widgets [placed], drawn by [update], so it can be tested without Glance. */
    internal suspend fun redrawOnChanges(context: Context, placed: () -> Set<Int>, update: suspend (Int) -> Unit) {
        // An entity that never had a state changes only what is missing.
        val changes = combine(StateRepository.states, StateRepository.missing, draws) { _, _, _ -> }.drop(1)
        paced(changes) {
            val now = WidgetStates.current()
            val outdated = placed().filter { looksDifferent(context, it, now) }
            outdated.forEach { update(it) }
            outdated.isNotEmpty()
        }
    }

    /**
     * Calls [redraw] soon after a change, with those that arrive together (a scene switching ten
     * lights) merged into one, and then at most every [intervalMs] while changes keep coming: a power
     * meter may change several times a second, and the launcher has to lay out the widget for each
     * redraw. A [redraw] that had nothing to do (false) doesn't make the next change wait. The last
     * change is never left out. A tap on the widget doesn't wait for this, it redraws by itself.
     */
    internal suspend fun paced(
        changes: Flow<Unit>,
        mergeMs: Long = MERGE_MS,
        intervalMs: Long = MIN_INTERVAL_MS,
        redraw: suspend () -> Boolean,
    ) = changes.conflate().collect {
        val start = System.nanoTime()
        delay(mergeMs)
        // Counted from the change: drawing several widgets one after another takes a while by itself.
        if (redraw()) delay(intervalMs - (System.nanoTime() - start) / 1_000_000)
    }

    /** Whether the widget would look different [now] than when it was last drawn. */
    private suspend fun looksDifferent(context: Context, appWidgetId: Int, now: WidgetStates): Boolean {
        // None since the process started: what is on the screen may be older than any state here.
        val last = drawn[appWidgetId]
        if (last is Failed && last.states === now.states) return false
        return last != now.looks(context, WidgetConfigStore.get(context, appWidgetId), Settings.tokenRejected(context))
    }

    /**
     * Redraws every widget when Home Assistant rejects the token or a new one is saved, also where
     * there was none: until then the widgets say so instead of showing their items. A widget
     * doesn't see the settings change by itself, and without live updates no state change would
     * redraw it either.
     */
    suspend fun redrawOnTokenRejection(context: Context) {
        // The first value is what the widgets were drawn with, unless HA rejected the token while
        // the process was starting (a worker's request before this first read): redraw for that.
        Settings.serverFlow(context).map { it.isConfigured to it.tokenRejected }.distinctUntilChanged().withIndex()
            .filter { (index, server) -> index > 0 || server.second }
            .collect { WidgetDrawer.drawAll(context) }
    }

    /**
     * Redraws every widget when the app starts reaching Home Assistant at home, or away: items shown
     * only at home or only away come and go.
     */
    suspend fun redrawOnConnectionChange(context: Context) {
        ConnectionPlace.home.drop(1).collect { WidgetDrawer.drawAll(context) }
    }

    /** Redraws every widget when Home Assistant stops or starts being reachable. */
    suspend fun redrawOnReachability(context: Context) {
        // The first value is what the widgets were drawn with.
        Reachability.offline.drop(1).collect { offline ->
            WidgetDrawer.drawAll(context)
            // Back, but the live connection isn't (a proxy that doesn't pass WebSockets on), so it
            // doesn't bring the states that changed meanwhile.
            val live = LiveStatusHolder.status.value
            val trying = live == LiveStatus.CONNECTING || live == LiveStatus.RECONNECTING || live == LiveStatus.BLOCKED
            if (!offline && trying) RefreshWorker.refreshSoon(context)
        }
    }

    /**
     * A blocked live connection doesn't bring the states it would have on connecting, so they are
     * fetched once instead: the periodic refresh may be 15 minutes away.
     */
    suspend fun refreshWhenBlocked(context: Context) {
        LiveStatusHolder.status.collect { if (it == LiveStatus.BLOCKED) RefreshWorker.refreshSoon(context) }
    }

    /**
     * Without live updates nothing else would notice a network change until the next periodic
     * refresh, which doesn't even run without a network.
     */
    suspend fun checkOnNetworkChange(context: Context) {
        HaEndpoint.networkChanges.drop(1).collectLatest {
            // Switching from one network to another often goes through none.
            delay(NETWORK_SETTLE_MS)
            if (LiveStatusHolder.status.value != LiveStatus.OFF) return@collectLatest
            val server = Settings.server(context)
            when {
                !server.isConfigured || server.tokenRejected -> Unit
                HaEndpoint.noWayFromHere(server) -> Reachability.lost()
                // Right after Wi-Fi connects, mDNS may not find Home Assistant yet: hence the retries.
                Reachability.offline.value -> RefreshWorker.refreshSoon(context, retry = true)
            }
        }
    }

    private const val NETWORK_SETTLE_MS = 3_000L
    private const val MERGE_MS = 100L
    private const val MIN_INTERVAL_MS = 1_000L
}
