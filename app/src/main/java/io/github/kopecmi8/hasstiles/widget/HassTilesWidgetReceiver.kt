package io.github.kopecmi8.hasstiles.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.kopecmi8.hasstiles.HassTilesApp
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ha.Demo
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class HassTilesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HassTilesWidget()

    // Glance would draw in a background job, see WidgetDrawer.
    @SuppressLint("MissingSuperCall")
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (WidgetDrawer.drawsItself) draw(context, appWidgetIds) else super.onUpdate(context, appWidgetManager, appWidgetIds)
        (context.applicationContext as HassTilesApp).appScope.launch { Demo.fillNew(context, appWidgetIds.toList()) }
    }

    // The launcher resized the widget, or the phone was turned.
    @SuppressLint("MissingSuperCall")
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        if (WidgetDrawer.drawsItself) draw(context, intArrayOf(appWidgetId), newOptions)
        else super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }

    /** Draws them while the broadcast keeps the app running; what takes longer than one may goes on without it. */
    private fun draw(context: Context, appWidgetIds: IntArray, newOptions: Bundle? = null) {
        // Null when not called for a broadcast.
        val broadcast: PendingResult? = goAsync()
        val drawing = WidgetDrawer.drawSoon(context, *appWidgetIds, newOptions = newOptions)
        (context.applicationContext as HassTilesApp).appScope.launch {
            withTimeoutOrNull(BROADCAST_WAIT_MS) { drawing.join() }
            try {
                broadcast?.finish()
            } catch (e: IllegalStateException) {
                // Some phones have finished it by themselves (Glance guards against it too, b/257513022).
                Log.w("HassTilesWidget", "Broadcast already finished", e)
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RefreshWorker.schedulePeriodic(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        (context.applicationContext as HassTilesApp).appScope.launch {
            appWidgetIds.forEach { WidgetDrawer.forget(it) }
            WidgetConfigStore.delete(context, appWidgetIds)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        LiveUpdateService.stop(context)
        RefreshWorker.cancelAll(context)
    }
}
