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
 * id of its own. A user who already changed the old channel (turned it off, say) keeps it as it is.
 */
internal object LiveChannel {
    const val ID = "live_updates"
    const val ID_ANDROID_8 = "live_updates_o"

    /** The channel to post to, and [obsoleteId], one left over from an older version or Android 8 before a system update. */
    data class Choice(val id: String, val importance: Int, val obsoleteId: String)

    /** [oldImportance]: the importance of the channel [ID] as it is now, null if there is none. */
    fun choose(sdkInt: Int, oldImportance: Int?): Choice {
        val android8 = sdkInt < Build.VERSION_CODES.P &&
            (oldImportance == null || oldImportance == NotificationManager.IMPORTANCE_MIN)
        return if (android8) {
            Choice(ID_ANDROID_8, NotificationManager.IMPORTANCE_LOW, obsoleteId = ID)
        } else {
            Choice(ID, NotificationManager.IMPORTANCE_MIN, obsoleteId = ID_ANDROID_8)
        }
    }
}
