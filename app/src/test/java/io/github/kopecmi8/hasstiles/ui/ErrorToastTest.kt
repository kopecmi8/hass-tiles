package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.app.NotificationManager
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.TimeUnit

/** Which way a failed tap is reported: Android drops a toast of an app in the background without notifications. */
@RunWith(AndroidJUnit4::class)
class ErrorToastTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val text = app.getString(R.string.toast_unreachable)
    private val realIsInForeground = ErrorToast.isInForeground

    @After
    fun tearDown() {
        ErrorToast.isInForeground = realIsInForeground
    }

    @Test
    fun `without notifications, in the background, an unseen screen shows it`() {
        given(notifications = false, foreground = false)
        ErrorToast.show(app, R.string.toast_unreachable)
        ShadowLooper.idleMainLooper()

        assertNull(ShadowToast.getLatestToast())
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(ErrorToastActivity::class.java.name, intent.component?.className)

        given(notifications = false, foreground = true)
        val screen = Robolectric.buildActivity(ErrorToastActivity::class.java, intent).setup().get()
        assertEquals(text, ShadowToast.getTextOfLatestToast())
        assertTrue(screen.isFinishing)
        assertNotEquals(0, screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    }

    @Test
    fun `the unseen screen waits until Android counts it as open, but not for ever`() {
        given(notifications = false, foreground = false)
        val screen = Robolectric.buildActivity(ErrorToastActivity::class.java, ErrorToastActivity.intent(app, R.string.toast_unreachable)).setup().get()
        assertNull(ShadowToast.getLatestToast())
        assertFalse(screen.isFinishing)

        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertTrue(screen.isFinishing)
    }

    @Test
    fun `with a screen open it is just a toast`() {
        given(notifications = false, foreground = true)
        shownAsToast()
    }

    @Test
    fun `with notifications allowed it is just a toast`() {
        given(notifications = true, foreground = false)
        shownAsToast()
    }

    @Test
    @Config(sdk = [28])
    fun `before Android 10, where a screen could open over anything, it is just a toast`() {
        given(notifications = false, foreground = false)
        shownAsToast()
    }

    private fun shownAsToast() {
        ErrorToast.show(app, R.string.toast_unreachable)
        ShadowLooper.idleMainLooper()
        assertEquals(text, ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    private fun given(notifications: Boolean, foreground: Boolean) {
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(notifications)
        ErrorToast.isInForeground = { foreground }
    }
}
