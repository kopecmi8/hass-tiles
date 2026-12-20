package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * Asking before triggering, as an entity's dialog in the widget editor (and a group's) sets it: its
 * switch, and what saving makes of it.
 *
 * The switch is shown on its own: under Robolectric a Material AlertDialog of the platform's width
 * with a text field in it never settles (its layout keeps measuring), so the whole dialog can't be
 * shown here; on a phone it is.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class EditItemDialogTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null

    /** The switch's value, as the dialog holds it. */
    private var askFirst by mutableStateOf(false)

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun showSwitch(initial: Boolean) {
        askFirst = initial
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme { SettingSwitch(R.string.item_confirm, R.string.item_confirm_help, askFirst) { askFirst = it } }
            }
        }
    }

    @Test
    fun `the switch turns asking first on and off, tapped anywhere on its row`() {
        showSwitch(initial = false)
        val row = compose.onNodeWithText(string(R.string.item_confirm))
        row.assertIsOff()

        compose.onNodeWithText(string(R.string.item_confirm_help)).performClick()
        row.assertIsOn()
        assertEquals(true, askFirst)

        row.performClick()
        row.assertIsOff()
        assertEquals(false, askFirst)
    }

    @Test
    fun `turned on, the entity is saved asking in a dialog`() {
        assertEquals(ConfirmMode.DIALOG, WidgetItem("cover.garage").withConfirm(true).confirm)
    }

    @Test
    fun `turned off, it is saved not asking`() {
        assertEquals(WidgetItem("lock.door"), WidgetItem("lock.door", confirm = ConfirmMode.DIALOG).withConfirm(false))
    }

    @Test
    fun `left on, the mode saved is kept`() {
        val asking = WidgetItem("script.leave", confirm = ConfirmMode.DIALOG)
        assertEquals(asking, asking.withConfirm(true))
    }

    @Test
    fun `an entity that triggers nothing worth asking about is never saved asking`() {
        assertEquals(WidgetItem("light.lamp"), WidgetItem("light.lamp", confirm = ConfirmMode.DIALOG).withConfirm(true))
    }

    private fun string(id: Int) = app.getString(id)
}
