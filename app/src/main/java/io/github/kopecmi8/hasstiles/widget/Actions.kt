package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull

object ActionKeys {
    val entity = ActionParameters.Key<String>("entity")
    val domain = ActionParameters.Key<String>("domain")
    val service = ActionParameters.Key<String>("service")
    val optimistic = ActionParameters.Key<String>("optimistic")
    /** Comma-separated entities to call the service on instead of [entity]: a group's lights. */
    val entities = ActionParameters.Key<String>("entities")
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
        val app = context.applicationContext
        val appWidgetId = GlanceAppWidgetManager(app).getAppWidgetId(glanceId)
        val targets = parameters[ActionKeys.entities]?.split(',')?.filter { it.isNotBlank() } ?: listOf(entityId)
        var drawing: Job? = null
        val call = HaCommands.launch(
            app, targets, domain, service,
            optimistic = optimisticState?.let { state -> { it.copy(state = state) } },
            afterLocalChange = { drawing = WidgetDrawer.drawSoon(app, appWidgetId) },
        )
        // Glance runs this inside a broadcast that lasts until it returns, and Android reports the
        // app as not responding after 10 s; a slow device keeps a call waiting up to the 20 s read
        // timeout. So the call runs in HaCommands' own scope and the broadcast waits for it only a
        // while: a usual answer still arrives while the broadcast keeps the app in the foreground, and
        // lets it say so when the call failed (ErrorToast).
        withTimeoutOrNull(TAP_WAIT_MS) {
            call.join()
            // Without live updates nothing else keeps the app running until the answer is drawn.
            drawing?.join()
            WidgetUpdater.catchUp(app)
        }
    }
}

/** How long a broadcast waits for what it started: Android gives it about 10 s. */
internal const val BROADCAST_WAIT_MS = 5_000L

/** Longer for a tap: an address that doesn't answer takes its time, and later the user can't be told. */
private const val TAP_WAIT_MS = 7_000L

/** Tap on the refresh icon. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        LiveUpdateService.start(context)
        val app = context.applicationContext
        val appWidgetId = GlanceAppWidgetManager(app).getAppWidgetId(glanceId)
        val refresh = HaCommands.launchRefresh(app) {
            WidgetDrawer.draw(app, appWidgetId)
            // It loaded the other widgets' states too.
            WidgetUpdater.catchUp(app)
        }
        // As in ServiceAction: with no answer from any address this takes longer than a broadcast may.
        withTimeoutOrNull(BROADCAST_WAIT_MS) { refresh.join() }
    }
}
