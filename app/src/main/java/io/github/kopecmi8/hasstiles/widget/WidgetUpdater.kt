package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.ha.Reachability
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.withIndex

/**
 * Redraws every widget when states change. Changes that arrive together (a scene switching ten
 * lights) are merged into one redraw.
 */
object WidgetUpdater {
    @OptIn(FlowPreview::class)
    suspend fun redrawOnChanges(context: Context) {
        // An entity that never had a state changes only what is missing.
        combine(StateRepository.states, StateRepository.missing, ::Pair).drop(1).debounce(250).collect {
            HassTilesWidget().updateAll(context)
        }
    }

    /**
     * Redraws every widget when Home Assistant rejects the token or a new one is saved. A widget
     * whose Glance session has ended doesn't see the settings change by itself, and without live
     * updates no state change would redraw it either.
     */
    suspend fun redrawOnTokenRejection(context: Context) {
        // The first value is what the widgets were drawn with, unless HA rejected the token while
        // the process was starting (a worker's request before this first read): redraw for that.
        Settings.serverFlow(context).map { it.tokenRejected }.distinctUntilChanged().withIndex()
            .filter { (index, rejected) -> index > 0 || rejected }
            .collect { HassTilesWidget().updateAll(context) }
    }

    /**
     * Redraws every widget when the app starts reaching Home Assistant at home, or away: items shown
     * only at home or only away come and go. A widget whose Glance session has ended doesn't see it.
     */
    suspend fun redrawOnConnectionChange(context: Context) {
        ConnectionPlace.home.drop(1).collect { HassTilesWidget().updateAll(context) }
    }

    /** Redraws every widget when Home Assistant stops or starts being reachable. */
    suspend fun redrawOnReachability(context: Context) {
        // The first value is what the widgets were drawn with.
        Reachability.offline.drop(1).collect { offline ->
            HassTilesWidget().updateAll(context)
            // Back, but the live connection isn't (a proxy that doesn't pass WebSockets on), so it
            // doesn't bring the states that changed meanwhile.
            val live = LiveStatusHolder.status.value
            if (!offline && (live == LiveStatus.CONNECTING || live == LiveStatus.RECONNECTING)) RefreshWorker.refreshSoon(context)
        }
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
}
