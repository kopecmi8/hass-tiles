package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController

/**
 * The press button of a button's row in a group: a double tap presses once, a press that went
 * through shows a check mark for a moment, one that failed lets the user try again at once.
 * The call is a fake that finishes when the test says so.
 */
@RunWith(AndroidJUnit4::class)
class PressButtonTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null

    private val calls = mutableListOf<(Boolean) -> Unit>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme { RowButton("Doorbell", RowActions.of(EntityState("button.doorbell", "unknown")), press = { _, onDone -> calls += onDone }) }
            }
        }
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun button(): SemanticsNodeInteraction =
        compose.onNodeWithContentDescription(app.getString(R.string.row_action_entity, app.getString(R.string.control_press), "Doorbell"))

    private fun finishCall(ok: Boolean) {
        compose.runOnIdle { calls.last()(ok) }
        compose.waitForIdle()
    }

    @Test
    fun `TalkBack reads the entity's name with the button`() {
        button().assertIsEnabled()
        assertEquals("Press Doorbell", app.getString(R.string.row_action_entity, app.getString(R.string.control_press), "Doorbell"))
    }

    @Test
    fun `a double tap presses once`() {
        button().performClick()
        button().performClick()
        compose.waitForIdle()

        assertEquals(1, calls.size)
        button().assertIsNotEnabled()
    }

    @Test
    fun `a press that went through shows a check mark for a moment, then the button is back`() {
        compose.mainClock.autoAdvance = false
        button().performClick()
        compose.mainClock.advanceTimeByFrame()
        finishCall(true)
        compose.mainClock.advanceTimeByFrame()

        button().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, app.getString(R.string.state_pressed)))
        // A tap on the check mark doesn't press again.
        button().performClick()
        assertEquals(1, calls.size)

        compose.mainClock.advanceTimeBy(PRESS_DONE_MILLIS + 100)
        button()
            .assertIsEnabled()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        button().performClick()
        assertEquals(2, calls.size)
    }

    @Test
    fun `a press that failed can be tried again at once`() {
        button().performClick()
        compose.waitForIdle()
        finishCall(false)

        button()
            .assertIsEnabled()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        button().performClick()
        assertEquals(2, calls.size)
    }
}
