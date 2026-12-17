package io.github.kopecmi8.hasstiles.ha

import android.app.NotificationManager.IMPORTANCE_DEFAULT
import android.app.NotificationManager.IMPORTANCE_LOW
import android.app.NotificationManager.IMPORTANCE_MIN
import android.app.NotificationManager.IMPORTANCE_NONE
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveChannelTest {

    private val android8 = LiveChannel.Choice(LiveChannel.ID_ANDROID_8, IMPORTANCE_LOW, obsoleteId = LiveChannel.ID)
    private val standard = LiveChannel.Choice(LiveChannel.ID, IMPORTANCE_MIN, obsoleteId = LiveChannel.ID_ANDROID_8)

    @Test
    fun `Android 8 uses a low-importance channel of its own`() {
        assertEquals(android8, LiveChannel.choose(26, oldImportance = null, android8Importance = null))
        assertEquals(android8, LiveChannel.choose(27, oldImportance = null, android8Importance = null))
    }

    @Test
    fun `Android 8 moves an untouched old channel to its own`() {
        assertEquals(android8, LiveChannel.choose(26, oldImportance = IMPORTANCE_MIN, android8Importance = null))
    }

    @Test
    fun `Android 8 keeps an old channel the user changed`() {
        assertEquals(standard, LiveChannel.choose(26, oldImportance = IMPORTANCE_NONE, android8Importance = null))
        assertEquals(standard, LiveChannel.choose(27, oldImportance = IMPORTANCE_DEFAULT, android8Importance = null))
    }

    @Test
    fun `Android 8 stays on its own channel once moved`() {
        assertEquals(android8, LiveChannel.choose(26, oldImportance = null, android8Importance = IMPORTANCE_LOW))
        assertEquals(android8, LiveChannel.choose(26, oldImportance = null, android8Importance = IMPORTANCE_NONE))
    }

    @Test
    fun `after a system update an untouched Android 8 channel goes back to the minimum one`() {
        assertEquals(standard, LiveChannel.choose(28, oldImportance = null, android8Importance = IMPORTANCE_LOW))
    }

    @Test
    fun `after a system update an Android 8 channel the user changed is kept`() {
        assertEquals(android8, LiveChannel.choose(28, oldImportance = null, android8Importance = IMPORTANCE_NONE))
        assertEquals(android8, LiveChannel.choose(29, oldImportance = null, android8Importance = IMPORTANCE_DEFAULT))
    }

    @Test
    fun `Android 9 and later use the minimum-importance channel and drop the Android 8 one`() {
        for (sdk in listOf(28, 30, 33, 36)) {
            assertEquals(standard, LiveChannel.choose(sdk, oldImportance = null, android8Importance = null))
            assertEquals(standard, LiveChannel.choose(sdk, oldImportance = IMPORTANCE_MIN, android8Importance = null))
        }
    }
}
