package io.github.kopecmi8.hasstiles.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Draws the widgets and puts them on the home screen.
 *
 * Glance's own update draws in a background job that then waits for more changes for 45 seconds or
 * longer. Since Android 16 an app's jobs get some 20 minutes an hour also while a foreground service
 * runs. With live updates a change every two minutes uses that up; Android then stops the job, Glance
 * keeps handing changes to it as if it ran, and the widget shows old states until the job may run
 * again. So there the widgets are drawn here instead, with no job.
 */
object WidgetDrawer {
    /** A drawing goes on when whoever asked for it is gone: a screen closed right after saving, say. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** One drawing at a time: each takes the states when it starts, so the last one has the latest. */
    private val drawing = Mutex()

    /**
     * Older versions leave the drawing to Glance: they don't limit its job while live updates run, and
     * before Android 13 a widget drawn without it can keep the layout it had.
     */
    val drawsItself: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    /**
     * Draws a widget as it is now, and returns once it is handed to the launcher, or to Glance.
     * [ifStill] is asked when its turn comes: one drawn meanwhile may not need it any more.
     */
    suspend fun draw(context: Context, appWidgetId: Int, ifStill: suspend () -> Boolean = { true }) {
        val app = context.applicationContext
        scope.async { drawNow(app, appWidgetId, ifStill) }.await()
    }

    private suspend fun drawNow(context: Context, appWidgetId: Int, ifStill: suspend () -> Boolean) {
        // Throws for a widget removed from the home screen a moment ago.
        val glanceId = runCatching { GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
        if (drawsItself) {
            try {
                drawing.withLock { if (ifStill()) compose(context, glanceId, appWidgetId) }
                return
            } catch (e: Throwable) {
                // Any, as Glance does: one widget out of memory for its icons mustn't end the app. Also a
                // cancellation, which Glance ends a failed composition with; nobody cancels this scope.
                Log.w(TAG, "Could not draw widget $appWidgetId", e)
                WidgetUpdater.failed(appWidgetId)
            }
        }
        // After a failure Glance tries it its way, and says on the widget when it can't be drawn.
        HassTilesWidget().update(context, glanceId)
    }

    private suspend fun compose(context: Context, glanceId: GlanceId, appWidgetId: Int) {
        val manager = AppWidgetManager.getInstance(context)
        // On the main thread, as Glance does: a composition isn't made for several at once.
        val views = withContext(Dispatchers.Main) {
            withTimeout(TIMEOUT_MS) {
                HassTilesWidget().compose(
                    context, glanceId, options = manager.getAppWidgetOptions(appWidgetId), state = WidgetStates.current(),
                )
            }
        }
        manager.updateAppWidget(appWidgetId, views)
    }

    /** [draw] for every widget on the home screen. */
    suspend fun drawAll(context: Context) = WidgetConfigStore.placedWidgetIds(context).forEach { draw(context, it) }

    /** [draw] without waiting for it, for a tap that has a service to call or a screen about to close. */
    fun drawSoon(context: Context, vararg appWidgetIds: Int): Job {
        val app = context.applicationContext
        return scope.launch {
            appWidgetIds.forEach { id ->
                try {
                    draw(app, id)
                } catch (e: Exception) {
                    Log.w(TAG, "Glance could not draw widget $id", e)
                }
            }
        }
    }

    /** [drawSoon] for every widget on the home screen. */
    fun drawAllSoon(context: Context): Job = drawSoon(context, *WidgetConfigStore.placedWidgetIds(context).toIntArray())

    private const val TAG = "WidgetDrawer"
    private const val TIMEOUT_MS = 10_000L
}
