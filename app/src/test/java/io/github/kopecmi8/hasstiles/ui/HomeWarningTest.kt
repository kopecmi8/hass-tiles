package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController

/** The warning at the home address: shown in full after saving, shorter later, and only when needed. */
@RunWith(AndroidJUnit4::class)
class HomeWarningTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null
    private var warning: String? = null

    private val http = ServerSettings(homeUrl = "http://192.168.1.10:8123", remoteUrl = "https://ha.example.com", token = "t")

    private fun show(server: ServerSettings, note: String? = null) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    warning = homeWarning(server, note)
                    warning?.let { text -> WarningNotice(text) }
                }
            }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    @Test
    fun `an unconfirmed address warns that it isn't used`() {
        show(http.copy(homeUnconfirmed = true))
        compose.onNodeWithText(app.getString(R.string.server_home_unconfirmed_label)).assertIsDisplayed()
    }

    @Test
    fun `right after saving the full note is the warning`() {
        show(http.copy(homeUnconfirmed = true), note = "Saved, but")
        compose.onNodeWithText("Saved, but").assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.server_home_unconfirmed_label)).assertDoesNotExist()
    }

    @Test
    fun `an unverified http address warns too`() {
        show(http)
        compose.onNodeWithText(app.getString(R.string.server_home_unverified_label)).assertIsDisplayed()
    }

    @Test
    fun `a verified address doesn't warn, whatever the note`() {
        show(http.copy(homeUuid = "home-uuid"), note = "Saved. The away address isn't answering")
        assertNull(warning)
    }
}
