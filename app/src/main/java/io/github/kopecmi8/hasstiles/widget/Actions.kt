package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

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

        val server = Settings.server(context)
        if (!server.isConfigured) return

        val before = StateRepository.states.value[entityId]
        parameters[ActionKeys.optimistic]?.let { optimistic ->
            before?.let { StateRepository.upsert(it.copy(state = optimistic)) }
            HassTilesWidget().update(context, glanceId)
        }

        try {
            val changed = HaRestClient(server).callService(domain, service, buildJsonObject { put("entity_id", entityId) })
            StateRepository.upsertAll(changed)
        } catch (e: Exception) {
            Log.w("ServiceAction", "$domain.$service failed for $entityId: ${e.message}")
            before?.let { StateRepository.upsert(it) }
            HassTilesWidget().update(context, glanceId)
        }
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
