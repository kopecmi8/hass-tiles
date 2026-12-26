package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import io.github.kopecmi8.hasstiles.HassTilesApp
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import kotlinx.coroutines.launch

class HassTilesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HassTilesWidget()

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
