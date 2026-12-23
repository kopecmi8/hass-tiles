package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConnectionCondition
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.StateCondition
import io.github.kopecmi8.hasstiles.data.VisibilityCondition
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The conditions in an entity's dialog: each in words, and removed with its cross. The dialog that
 * adds one is a Material AlertDialog with a text field, which never settles under Robolectric (see
 * [EditItemDialogTest]); the choices it offers are tested in [VisibilityChoicesTest].
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class VisibilitySectionTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null
    private var conditions by mutableStateOf<List<VisibilityCondition>>(emptyList())
    private val michal = EntityState("person.michal", "home", buildJsonObject { put("friendly_name", "Michal") })

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun show(initial: List<VisibilityCondition>) {
        conditions = initial
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme { VisibilitySection(conditions, { conditions = it }, listOf(michal), isMissing = { it == "person.gone" }) }
            }
        }
    }

    @Test
    fun `without conditions it shows always`() {
        show(emptyList())
        compose.onNodeWithText(app.getString(R.string.visibility_always)).assertExists()
    }

    @Test
    fun `each condition is in words, and its cross removes it`() {
        show(listOf(StateCondition("person.michal", state = listOf("home", "Work")), ConnectionCondition(home = false)))
        compose.onNodeWithText("Michal is Home or Work").assertExists()
        compose.onNodeWithText(app.getString(R.string.condition_summary_away)).assertExists()

        compose.onAllNodesWithContentDescriptionFirst(app.getString(R.string.visibility_remove)).performClick()
        assertEquals(listOf(ConnectionCondition(home = false)), conditions)
        compose.onNodeWithText("Michal is Home or Work").assertDoesNotExist()
    }

    @Test
    fun `a condition on an entity Home Assistant doesn't have says so`() {
        show(listOf(StateCondition("person.michal", state = listOf("home"))))
        compose.onNodeWithText(app.getString(R.string.condition_missing)).assertDoesNotExist()
        conditions = listOf(StateCondition("person.gone", state = listOf("home")))
        compose.onNodeWithText(app.getString(R.string.condition_missing), useUnmergedTree = true).assertExists()
    }

    private fun ComposeTestRule.onAllNodesWithContentDescriptionFirst(label: String) = onAllNodes(hasContentDescription(label))[0]
}
