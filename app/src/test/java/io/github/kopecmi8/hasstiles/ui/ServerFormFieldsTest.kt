package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController

/** The address fields of the server form: what an empty one shows, and that typing reaches the form. */
@RunWith(AndroidJUnit4::class)
class ServerFormFieldsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var controller: ActivityController<ComponentActivity>

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val existing = ServerSettings(homeUrl = "", remoteUrl = "https://ha.example.com", token = "saved-token")
        controller.get().setContent { HassTilesTheme { ServerForm(existing, onSaved = { _, _ -> }) } }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
    }

    private fun homeField() = compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.server_url)))

    @Test
    fun `an empty home address shows the default one without a tap`() {
        homeField().assertIsNotFocused()
        compose.onNodeWithText(ServerSettings.DEFAULT_HOME_URL, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `typing an address replaces the default and asks for the token again`() {
        homeField().performTextInput("192.168.1.10")
        compose.waitForIdle()
        compose.onNodeWithText(ServerSettings.DEFAULT_HOME_URL, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.server_token_reenter), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `putting the address back takes the note about signing in again away`() {
        val note = app.getString(R.string.server_token_reenter)
        homeField().performTextInput("192.168.1.10")
        compose.onNodeWithText(note).assertExists()
        homeField().performTextClearance()
        compose.onNodeWithText(note).assertDoesNotExist()
    }

    @Test
    fun `the token's field shows only when asked for`() {
        val field = hasSetTextAction() and hasText(app.getString(R.string.server_token))
        compose.onNode(field).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.paste_token)).performClick()
        compose.onNode(field).assertExists()
    }

    private fun reopen(existing: ServerSettings) {
        controller.pause().stop().destroy()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent { HassTilesTheme { ServerForm(existing, onSaved = { _, _ -> }) } }
        compose.waitForIdle()
    }

    @Test
    fun `with nothing to save only signing in is offered until a token is to be pasted`() {
        val connect = app.getString(R.string.server_connect)
        reopen(ServerSettings("http://192.168.1.10:8123", "https://ha.example.com", "saved-token", homeUuid = "id"))
        compose.onNodeWithText(connect).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.save)).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.paste_token)).performClick()
        compose.onNodeWithText(connect).assertExists()
    }

    @Test
    fun `removing the away address can be saved without signing in`() {
        reopen(ServerSettings("http://192.168.1.10:8123", "https://ha.example.com", "saved-token", homeUuid = "id"))
        compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.server_remote_url))).performTextClearance()
        compose.onNodeWithText(app.getString(R.string.save)).assertExists()
    }

    @Test
    fun `a home address still to be tried can be saved again`() {
        reopen(ServerSettings("http://192.168.1.10:8123", "", "saved-token", homeUnconfirmed = true))
        compose.onNodeWithText(app.getString(R.string.save)).assertExists()
    }
}
