package io.github.kopecmi8.hasstiles.ha

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore

/** Restarts live updates after a reboot or an app update, if any widget is on the home screen. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (WidgetConfigStore.placedWidgetIds(context).isEmpty()) return
        LiveUpdateService.start(context)
        RefreshWorker.schedulePeriodic(context)
        RefreshWorker.refreshSoon(context)
    }
}
