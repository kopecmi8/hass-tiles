package io.github.kopecmi8.hasstiles.ha

import android.app.NotificationManager
import android.os.Build

/**
 * The notification channel of the live updates notification, kept free of Android calls so it can
 * be unit tested.
 *
 * Android 8.x answers a minimum-importance foreground notification with its own, louder
 * "Hass Tiles is running in the background" notification and status bar icon, so there the channel
 * is low (silent, no sound or peek). A channel's importance is fixed once created, hence a channel
 * id of its own. A user who already changed the old channel (turned it off, say) keeps it as it is,
 * and so does one who changed the Android 8 channel, after a system update to Android 9 or later.
 */
internal object LiveChannel {
    const val ID = "live_updates"
    const val ID_ANDROID_8 = "live_updates_o"

    /** The channel to post to, and [obsoleteId], one left over from an older version or Android 8 before a system update. */
    data class Choice(val id: String, val importance: Int, val obsoleteId: String)

    /**
     * [oldImportance] and [android8Importance]: the importance of the channels [ID] and [ID_ANDROID_8]
     * as they are now, null where there is none. A channel still at the importance the app gave it
     * is one the user left as it was.
     */
    fun choose(sdkInt: Int, oldImportance: Int?, android8Importance: Int?): Choice {
        val android8 = if (sdkInt < Build.VERSION_CODES.P) {
            oldImportance == null || oldImportance == NotificationManager.IMPORTANCE_MIN
        } else {
            android8Importance != null && android8Importance != NotificationManager.IMPORTANCE_LOW
        }
        return if (android8) {
            Choice(ID_ANDROID_8, NotificationManager.IMPORTANCE_LOW, obsoleteId = ID)
        } else {
            Choice(ID, NotificationManager.IMPORTANCE_MIN, obsoleteId = ID_ANDROID_8)
        }
    }
}
