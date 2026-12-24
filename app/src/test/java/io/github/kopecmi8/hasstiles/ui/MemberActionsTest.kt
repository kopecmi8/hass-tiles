package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * A group's member set to run another entity, or nothing, as the user sees it in the group's sheet:
 * a garage door's sensor whose row presses the button that opens the door. What would be sent to
 * Home Assistant is caught instead ([Triggers.send]).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class MemberActionsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<GroupControlActivity>? = null
    private val sent: MutableList<Trigger> = Collections.synchronizedList(mutableListOf())
    private val realSend = Triggers.send

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(true) } }
        StateRepository.upsertAll(
            listOf(state(DOOR, "off", "Garage door"), state(BUTTON, "2026-12-20T10:00:00+00:00", "Garage button")),
        )
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Triggers.send = realSend
        listOf(DOOR, BUTTON).forEach(StateRepository::remove)
    }

    @Test
    fun `a member's row set to run another entity runs it`() {
        open(MemberSettings(name = "Door", tapAction = ItemAction.entity(BUTTON)))

        compose.onNodeWithText("Door").performClick()

        await { sent.size == 1 }
        assertEquals(Trigger("Garage button", listOf(BUTTON), "input_button", "press"), sent.single())
    }

    @Test
    fun `running another entity asks first if set so, by that entity's name`() {
        open(MemberSettings(name = "Door", tapAction = ItemAction.entity(BUTTON).copy(confirm = ConfirmMode.DIALOG)))

        compose.onNodeWithText("Door").performClick()
        await { exists(hasText(title("Garage button"))) }
        assertEquals(emptyList<Trigger>(), sent.toList())

        compose.onNodeWithText(app.getString(R.string.confirm_trigger_ok)).performClick()
        await { sent.size == 1 }
        assertEquals(BUTTON, sent.single().entityIds.single())
    }

    @Test
    fun `a row set to do nothing does nothing, and its icon opens the controls`() {
        open(MemberSettings(name = "Door", tapAction = ItemAction.NONE))
        // The row isn't clickable: only the icon is, in the row.
        assertEquals(0, compose.onAllNodes(hasClickAction() and hasText("Door")).fetchSemanticsNodes().size)

        compose.onNode(icon()).performClick()

        await { exists(hasContentDescription(app.getString(R.string.back))) }
        assertEquals(emptyList<Trigger>(), sent.toList())
    }

    @Test
    fun `a row that runs another entity leaves its icon to open the controls`() {
        open(MemberSettings(name = "Door", tapAction = ItemAction.entity(BUTTON)))

        compose.onNode(icon()).performClick()

        await { exists(hasContentDescription(app.getString(R.string.back))) }
        assertEquals(emptyList<Trigger>(), sent.toList())
    }

    @Test
    fun `a row that opens the controls keeps its icon part of the row, as before`() {
        open(MemberSettings(name = "Door"))

        assertEquals(0, compose.onAllNodes(icon()).fetchSemanticsNodes().size)
    }

    @Test
    fun `a row shows the attribute it is set to, the controls the state`() {
        StateRepository.upsertAll(
            listOf(EntityState(DOOR, "off", buildJsonObject { put("friendly_name", JsonPrimitive("Door")); put("battery_level", JsonPrimitive(80)) })),
        )
        open(MemberSettings(stateContent = listOf("battery_level")))

        compose.onNodeWithText("80 %").assertExists()
        compose.onNodeWithText("Door").performClick()
        await { compose.onAllNodesWithText("80 %").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(app.getString(R.string.state_off)).assertExists()
    }

    /** The icon, when it has an action of its own: the one thing to tap with neither text nor a description. */
    private fun icon() = hasClickAction() and lacks(SemanticsProperties.Text) and lacks(SemanticsProperties.ContentDescription)

    private fun lacks(key: SemanticsPropertyKey<*>) = SemanticsMatcher.keyNotDefined(key)

    /** Opens the sheet of a group with the garage door's sensor in it, set as [settings] says. */
    private fun open(settings: MemberSettings) {
        val group = WidgetItem.group("Garage", null, emptyList()).withMembers(listOf(DOOR), mapOf(DOOR to settings))
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(W1, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(group))) }
        controller = Robolectric.buildActivity(GroupControlActivity::class.java, GroupControlActivity.intent(app, group)).setup()
        await { compose.onAllNodesWithText("Door").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun state(entityId: String, state: String, name: String) =
        EntityState(entityId, state, buildJsonObject { put("friendly_name", JsonPrimitive(name)) })

    private fun title(name: String) = app.getString(R.string.confirm_trigger_title, name)

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val W1 = 301
        const val DOOR = "binary_sensor.garage_door"
        const val BUTTON = "input_button.garage"
    }
}
