package io.github.kopecmi8.hasstiles.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Draws the widgets and puts them on the home screen.
 *
 * Glance's own update draws in a background job that then waits for more changes for 45 seconds or
 * longer. Android gives an app's jobs some 20 minutes an hour, since Android 16 also while a foreground
 * service runs. With live updates a few changes a minute use that up; Android then stops the job, Glance
 * keeps handing changes to it as if it ran, and the widget shows old states until the job may run
 * again. So the widgets are drawn here instead, with no job.
 */
object WidgetDrawer {
    /** Outlives whoever asked for the drawing. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** One drawing at a time: each takes the states when it starts, so the last one has the latest. */
    private val drawing = Mutex()

    /** Android before 12 asks Glance for the rows of a scrolling list later, which takes its job. */
    val drawsItself: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** Draws a widget as it is now, and returns once it is handed to the launcher. */
    suspend fun draw(context: Context, appWidgetId: Int) {
        // Throws for a widget removed from the home screen a moment ago.
        val glanceId = runCatching { GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
        if (drawsItself) {
            try {
                drawing.withLock {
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
                return
            } catch (e: Exception) {
                // Also a cancellation, unless it is of whoever asked: Glance ends a failed composition with one.
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Could not draw widget $appWidgetId", e)
                WidgetUpdater.failed(appWidgetId)
            }
        }
        // After a failure Glance tries it its way, and says on the widget when it can't be drawn.
        HassTilesWidget().update(context, glanceId)
    }

    /** [draw] for every widget on the home screen. */
    suspend fun drawAll(context: Context) = WidgetConfigStore.placedWidgetIds(context).forEach { draw(context, it) }

    /** [draw] without waiting for it, for a tap that has a service to call. */
    fun drawSoon(context: Context, appWidgetId: Int) {
        val app = context.applicationContext
        scope.launch { draw(app, appWidgetId) }
    }

    /** [drawAll] without waiting for it. */
    fun drawAllSoon(context: Context) {
        val app = context.applicationContext
        scope.launch { drawAll(app) }
    }

    private const val TAG = "WidgetDrawer"
    private const val TIMEOUT_MS = 10_000L
}
