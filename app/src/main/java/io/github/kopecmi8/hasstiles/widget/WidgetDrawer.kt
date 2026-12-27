package io.github.kopecmi8.hasstiles.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.glance.EmittableWithChildren
import androidx.glance.GlanceId
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.AppWidgetSession
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.session.runSession
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Draws the widgets and puts them on the home screen.
 *
 * Glance's own update draws in a session run by a background job, which waits for more changes for 45
 * seconds or longer. Since Android 16 an app's jobs get some 20 minutes an hour also while a
 * foreground service runs. With live updates a change every two minutes uses that up; Android then stops
 * the job, Glance keeps handing changes to the session as if it ran, and the widget shows old states
 * until the job may run again. So there the same sessions run here instead, with no job.
 */
// Glance has sessions without a job, but keeps them to its own libraries: WidgetDrawerTest covers what is used of them.
@SuppressLint("RestrictedApi")
object WidgetDrawer {
    /** A drawing goes on when whoever asked for it is gone: a screen closed right after saving, say. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The sessions running now, by app widget ID. Guarded by [lock], and so is sending to one. */
    private val sessions = mutableMapOf<Int, DrawingSession>()
    private val lock = Mutex()

    /** Older versions leave the drawing to Glance: they don't limit its job while live updates run. */
    val drawsItself: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    private class DrawingSession(id: AppWidgetId, options: Bundle) : AppWidgetSession(HassTilesWidget(), id, options) {
        /** How many times it was drawn; [ENDED] once it won't be any more. */
        val drawings = MutableStateFlow(0)

        /** When it was last asked to draw, [System.nanoTime]. */
        var askedAt = System.nanoTime()
        var job: Job? = null

        override suspend fun processEmittableTree(context: Context, root: EmittableWithChildren): Boolean =
            super.processEmittableTree(context, root).also { done -> if (done) drawings.update { if (it == ENDED) it else it + 1 } }
    }

    /**
     * Draws a widget as it is now, and returns once it is handed to the launcher, or to Glance.
     * [newOptions] are the widget's when they have just changed, its size among them.
     */
    suspend fun draw(context: Context, appWidgetId: Int, newOptions: Bundle? = null) {
        val app = context.applicationContext
        scope.async { drawNow(app, appWidgetId, newOptions) }.await()
    }

    private suspend fun drawNow(context: Context, appWidgetId: Int, newOptions: Bundle?) {
        // Throws for a widget removed from the home screen a moment ago.
        val glanceId = runCatching { GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
        if (!drawsItself) {
            HassTilesWidget().update(context, glanceId)
            return
        }
        // Again if the running session failed meanwhile: it may have ended without reading this.
        if (!ask(context, glanceId, appWidgetId, newOptions)) ask(context, glanceId, appWidgetId, newOptions)
    }

    /** Has a session draw the widget and waits for it. False if that one was running already, and ended instead. */
    private suspend fun ask(context: Context, glanceId: GlanceId, appWidgetId: Int, newOptions: Bundle?): Boolean {
        val (session, drawnBefore) = lock.withLock {
            // One that failed stays here a moment longer.
            val running = sessions[appWidgetId]?.takeIf { it.job?.isActive == true }
            if (running == null) {
                start(context, glanceId, appWidgetId, newOptions) to null
            } else {
                running.askedAt = System.nanoTime()
                val before = running.drawings.value
                if (newOptions != null) running.updateAppWidgetOptions(newOptions)
                running.updateGlance()
                running to before
            }
        }
        val drawings = withTimeoutOrNull(TIMEOUT_MS) { session.drawings.first { it > (drawnBefore ?: 0) || it == ENDED } }
        if (drawings == null) Log.w(TAG, "Widget $appWidgetId takes long to draw")
        return drawnBefore == null || drawings != ENDED
    }

    private fun start(context: Context, glanceId: GlanceId, appWidgetId: Int, newOptions: Bundle?): DrawingSession {
        val options = newOptions ?: AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val session = DrawingSession(glanceId as AppWidgetId, options)
        sessions[appWidgetId] = session
        // On the main thread, as Glance does: a composition isn't made for several at once.
        val job = scope.launch(Dispatchers.Main) {
            try {
                session.runSession(context)
            } catch (e: CancellationException) {
                // Stopped, or Glance ended it after a failure, which the widget says by then.
            } catch (e: Throwable) {
                // Any, as Glance does: one widget out of memory for its icons mustn't end the app.
                Log.w(TAG, "Could not draw widget $appWidgetId", e)
                WidgetUpdater.failed(appWidgetId)
            }
        }
        session.job = job
        job.invokeOnCompletion {
            session.drawings.value = ENDED
            scope.launch { lock.withLock { sessions.remove(appWidgetId, session) } }
        }
        scope.launch { stopWhenIdle(appWidgetId, session) }
        return session
    }

    /** A session costs nothing while nothing changes, but holds the widget in memory. */
    private suspend fun stopWhenIdle(appWidgetId: Int, session: DrawingSession) {
        while (session.job?.isActive == true) {
            val idleMs = (System.nanoTime() - session.askedAt) / 1_000_000
            if (idleMs < IDLE_MS) {
                delay(IDLE_MS - idleMs)
                continue
            }
            lock.withLock {
                // Asked to draw while this waited for the lock?
                if ((System.nanoTime() - session.askedAt) / 1_000_000 >= IDLE_MS) stop(appWidgetId, session)
            }
        }
    }

    private fun stop(appWidgetId: Int, session: DrawingSession) {
        sessions.remove(appWidgetId, session)
        session.close()
        session.job?.cancel()
    }

    /** The widget is gone from the home screen. */
    suspend fun forget(appWidgetId: Int) = lock.withLock {
        sessions[appWidgetId]?.let { stop(appWidgetId, it) }
        WidgetUpdater.forget(appWidgetId)
    }

    /** [draw] for every widget on the home screen. */
    suspend fun drawAll(context: Context) = WidgetConfigStore.placedWidgetIds(context).forEach { draw(context, it) }

    /** [draw] without waiting for it, for a tap that has a service to call or a screen about to close. */
    fun drawSoon(context: Context, vararg appWidgetIds: Int, newOptions: Bundle? = null): Job {
        val app = context.applicationContext
        return scope.launch {
            appWidgetIds.forEach { id ->
                try {
                    draw(app, id, newOptions)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not draw widget $id", e)
                }
            }
        }
    }

    /** [drawSoon] for every widget on the home screen. */
    fun drawAllSoon(context: Context): Job = drawSoon(context, *WidgetConfigStore.placedWidgetIds(context).toIntArray())

    private const val TAG = "WidgetDrawer"
    private const val TIMEOUT_MS = 10_000L
    private const val IDLE_MS = 60_000L
    private const val ENDED = Int.MAX_VALUE
}
