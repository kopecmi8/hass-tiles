package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker

object ActionKeys {
    val entity = ActionParameters.Key<String>("entity")
    val domain = ActionParameters.Key<String>("domain")
    val service = ActionParameters.Key<String>("service")
    val optimistic = ActionParameters.Key<String>("optimistic")
}

/** Tap on a tile: call the service, show the expected state at once, then the real one. */
class ServiceAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val entityId = parameters[ActionKeys.entity] ?: return
        val domain = parameters[ActionKeys.domain] ?: return
        val service = parameters[ActionKeys.service] ?: return

        // A tap is the user interacting with the widget, so Android lets us (re)start live updates.
        LiveUpdateService.start(context)

        val optimisticState = parameters[ActionKeys.optimistic]
        HaCommands.call(
            context, entityId, domain, service,
            optimistic = optimisticState?.let { state -> { it.copy(state = state) } },
            afterLocalChange = { HassTilesWidget().update(context, glanceId) },
        )
    }
}

/** Tap on the refresh icon. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        LiveUpdateService.start(context)
        RefreshWorker.refresh(context)
        HassTilesWidget().update(context, glanceId)
    }
}
