package io.github.kopecmi8.hasstiles.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.kopecmi8.hasstiles.HassTilesApp
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.coroutines.launch

class HassTilesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HassTilesWidget()

    // Glance would draw in a background job, see WidgetDrawer.
    @SuppressLint("MissingSuperCall")
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (WidgetDrawer.drawsItself) draw(context, appWidgetIds) else super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    // The launcher resized the widget, or the phone was turned.
    @SuppressLint("MissingSuperCall")
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        if (WidgetDrawer.drawsItself) draw(context, intArrayOf(appWidgetId))
        else super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }

    /** Draws them while the broadcast keeps the app running. */
    private fun draw(context: Context, appWidgetIds: IntArray) {
        // Null when not called for a broadcast.
        val broadcast: PendingResult? = goAsync()
        (context.applicationContext as HassTilesApp).appScope.launch {
            try {
                appWidgetIds.forEach { WidgetDrawer.draw(context.applicationContext, it) }
            } finally {
                broadcast?.finish()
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
            appWidgetIds.forEach(WidgetUpdater::forget)
            WidgetConfigStore.delete(context, appWidgetIds)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        LiveUpdateService.stop(context)
        RefreshWorker.cancelAll(context)
    }
}
