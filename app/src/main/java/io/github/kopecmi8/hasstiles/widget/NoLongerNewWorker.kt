package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import java.util.concurrent.TimeUnit

/**
 * Redraws a widget once it is no longer new, so the plus on its empty place goes. Nothing else might for
 * long: a widget is otherwise redrawn when a state on it changes, and the periodic refresh needs a network.
 */
class NoLongerNewWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Does nothing for a widget removed meanwhile.
        WidgetDrawer.draw(applicationContext, inputData.getInt(KEY_WIDGET, 0))
        return Result.success()
    }

    companion object {
        private const val KEY_WIDGET = "widget"

        internal fun name(appWidgetId: Int) = "no_longer_new_$appWidgetId"

        /** To be called after a widget is saved: schedules the redraw if the widget is new. */
        suspend fun schedule(context: Context, appWidgetId: Int) {
            val left = WidgetConfigStore.get(context, appWidgetId).newForMs(System.currentTimeMillis()) ?: return
            WorkManager.getInstance(context).enqueueUniqueWork(
                name(appWidgetId),
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<NoLongerNewWorker>()
                    .setInitialDelay(left, TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(KEY_WIDGET to appWidgetId))
                    .build(),
            )
        }
    }
}
