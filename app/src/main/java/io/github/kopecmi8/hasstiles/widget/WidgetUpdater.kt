package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.ha.Reachability
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.withIndex

/**
 * Redraws every widget when states change. Changes that arrive together (a scene switching ten
 * lights) are merged into one redraw.
 */
object WidgetUpdater {
    @OptIn(FlowPreview::class)
    suspend fun redrawOnChanges(context: Context) {
        StateRepository.states.drop(1).debounce(250).collect {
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
     * Redraws every widget when Home Assistant stops or starts being reachable. Also for the first
     * result in a process: the widgets may still show what the previous one found out.
     */
    suspend fun redrawOnReachability(context: Context) {
        Reachability.offline.filterNotNull().collect { HassTilesWidget().updateAll(context) }
    }

    /** Without live updates nothing would notice the way back to Home Assistant until the next periodic refresh. */
    suspend fun refreshOnNetworkChange(context: Context) {
        HaEndpoint.networkChanges.drop(1).collect {
            if (Reachability.offline.value == true && LiveStatusHolder.status.value == LiveStatus.OFF) {
                RefreshWorker.refreshSoon(context)
            }
        }
    }
}
