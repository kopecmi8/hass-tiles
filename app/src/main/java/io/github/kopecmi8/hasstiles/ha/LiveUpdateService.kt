package io.github.kopecmi8.hasstiles.ha

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/**
 * Real-time updates. While the screen is on, keeps a WebSocket to Home Assistant open so widgets
 * change the moment a light is switched anywhere. When the screen goes off, it disconnects after a
 * short grace period, so it costs next to nothing in the pocket.
 *
 * Android only lets an app keep a connection like this in a foreground service, which must show a
 * notification; its channel uses the lowest importance so it stays out of the status bar.
 */
class LiveUpdateService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connection = HaLiveConnection(scope)
    private val screenOn = MutableStateFlow(true)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> screenOn.value = true
                Intent.ACTION_SCREEN_OFF -> screenOn.value = false
            }
        }
    }

    private data class Desired(
        val server: ServerSettings,
        val enabled: Boolean,
        val entityIds: Set<String>,
        val screenOn: Boolean,
        /** Changes with the network, so the connection reconnects and picks the address again. */
        val network: Int,
    )

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        startInForeground()

        screenOn.value = getSystemService(PowerManager::class.java).isInteractive
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        // Screen on: connect at once. Screen off: wait a bit, so a quick glance doesn't reconnect.
        val screenWithGrace = screenOn.transformLatest { on ->
            if (!on) delay(SCREEN_OFF_GRACE_MS)
            emit(on)
        }.distinctUntilChanged()

        scope.launch {
            combine(
                Settings.serverFlow(this@LiveUpdateService),
                Settings.liveUpdatesFlow(this@LiveUpdateService),
                WidgetConfigStore.allEntityIdsFlow(this@LiveUpdateService),
                screenWithGrace,
                HaEndpoint.networkChanges,
                ::Desired,
            ).distinctUntilChanged().collect { desired ->
                when {
                    !desired.enabled || !desired.server.isConfigured || desired.entityIds.isEmpty() -> {
                        connection.stop()
                        LiveStatusHolder.status.value = LiveStatus.OFF
                        stopSelf()
                    }
                    !desired.screenOn -> {
                        connection.stop()
                        LiveStatusHolder.status.value = LiveStatus.PAUSED
                    }
                    else -> connection.start(desired.server, desired.entityIds)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        connection.stop()
        scope.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        LiveStatusHolder.status.value = LiveStatus.OFF
        super.onDestroy()
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        // Android 8.x answers a minimum-importance foreground notification with its own, louder
        // "Hass Tiles is running in the background" notification and status bar icon, so there the
        // channel is low (silent, no sound or peek). A channel's importance is fixed once created,
        // hence a channel id of its own. A user who already changed the old channel (turned it
        // off, say) keeps it as it is.
        val legacy = Build.VERSION.SDK_INT < Build.VERSION_CODES.P &&
            manager.getNotificationChannel(CHANNEL_ID)
                .let { it == null || it.importance == NotificationManager.IMPORTANCE_MIN }
        val channelId = if (legacy) CHANNEL_ID_O else CHANNEL_ID
        // The other one is left over from an older version or from Android 8 before a system update.
        manager.deleteNotificationChannel(if (legacy) CHANNEL_ID else CHANNEL_ID_O)
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                getString(R.string.channel_live),
                if (legacy) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_MIN,
            ).apply { setShowBadge(false) }
        )
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.live_notification_title))
            .setContentText(getString(R.string.live_notification_text))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val TAG = "LiveUpdateService"
        private const val CHANNEL_ID = "live_updates"
        private const val CHANNEL_ID_O = "live_updates_o"
        private const val NOTIFICATION_ID = 1
        private const val SCREEN_OFF_GRACE_MS = 20_000L

        /**
         * Android allows starting this only from the foreground: the app's own screens, a tap on
         * the widget, or right after boot. Elsewhere the attempt is ignored.
         */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, LiveUpdateService::class.java))
            } catch (e: Exception) {
                Log.i(TAG, "Live updates not started now: ${e.message}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveUpdateService::class.java))
        }
    }
}
