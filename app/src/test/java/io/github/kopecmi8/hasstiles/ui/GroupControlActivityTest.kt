package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * A group's sheet as the user sees it: what each member's row has at its end. No server is set up,
 * so the states are the ones put in [StateRepository] here.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class GroupControlActivityTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<GroupControlActivity>? = null

    @Before
    fun setUp() {
        StateRepository.upsertAll(
            listOf(
                state("light.lamp", "on", "Lamp"),
                state("input_button.doorbell", "unknown", "Doorbell"),
                state("button.restart", "2026-12-01T10:00:00+00:00", "Restart router"),
                state("input_button.gone", "unavailable", "Gone"),
            )
        )
        val group = WidgetItem(
            "${WidgetItem.GROUP_PREFIX}hall", name = "Hall",
            members = listOf("light.lamp", "input_button.doorbell", "button.restart", "input_button.gone"),
        )
        controller = Robolectric.buildActivity(GroupControlActivity::class.java, GroupControlActivity.intent(app, group)).setup()
        // The sheet slides in, and the rows come with it; the last one is there when all are.
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("Gone").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithContentDescription(pressOf("Restart router")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        listOf("light.lamp", "input_button.doorbell", "button.restart", "input_button.gone").forEach(StateRepository::remove)
    }

    private fun state(entityId: String, state: String, name: String) =
        EntityState(entityId, state, buildJsonObject { put("friendly_name", JsonPrimitive(name)) })

    private fun pressOf(name: String) = app.getString(R.string.row_action_entity, app.getString(R.string.control_press), name)

    @Test
    fun `input_button and button rows have a press button named for TalkBack`() {
        compose.onNodeWithContentDescription(pressOf("Doorbell")).assertIsEnabled()
        compose.onNodeWithContentDescription(pressOf("Restart router")).assertIsEnabled()
    }

    @Test
    fun `a button's row doesn't repeat Press or say Unknown under its name`() {
        // The press buttons have an icon, and TalkBack reads what they do.
        compose.onAllNodesWithText(app.getString(R.string.control_press), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText(app.getString(R.string.state_unknown)).assertCountEquals(0)
    }

    @Test
    fun `an unavailable button has no press button and says so`() {
        compose.onAllNodesWithContentDescription(pressOf("Gone")).assertCountEquals(0)
        compose.onNodeWithText(app.getString(R.string.state_unavailable)).assertExists()
    }

    @Test
    fun `a light keeps its switch`() {
        // The group's own switch in its header, and the lamp's.
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertCountEquals(2)
        compose.onNodeWithText("Lamp").assertExists()
        compose.onAllNodes(hasText(app.getString(R.string.state_on), substring = true)).assertCountEquals(1)
    }

    @Test
    fun `a tile's intent keeps the address and extras that widgets placed before an update have`() {
        val group = WidgetItem("${WidgetItem.GROUP_PREFIX}hall", name = "Hall", members = listOf("light.lamp"))
        val intent = GroupControlActivity.intent(app, group)
        assertEquals("hasstiles://room/hasstiles_group.hall", intent.dataString)
        assertEquals("hasstiles_group.hall", intent.getStringExtra("room"))
        assertEquals("Hall", intent.getStringExtra("name"))
        assertArrayEquals(arrayOf("light.lamp"), intent.getStringArrayExtra("members"))
        assertEquals("hasstiles_group.hall", ConfigureActivity.editGroupIntent(app, 7, group.entityId).getStringExtra("edit_room"))
    }

    @Test
    fun `a widget drawn before its group was renamed still opens it with its settings`() {
        val lamp = MemberSettings(name = "Strop")
        val group = WidgetItem(
            "${WidgetItem.GROUP_PREFIX}attic", name = "Attic", members = listOf("light.lamp"), memberSettings = mapOf("light.lamp" to lamp),
        )
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(WIDGET, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, WIDGET, WidgetConfig(items = listOf(group))) }
        controller?.pause()?.stop()?.destroy()

        val old = GroupControlActivity.intent(app, group.copy(entityId = "hasstiles_room.attic"))
        controller = Robolectric.buildActivity(GroupControlActivity::class.java, old).setup()

        compose.waitUntil(timeoutMillis = 5_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("Strop").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(app.getString(R.string.group_edit)).assertExists()
        runBlocking { WidgetConfigStore.delete(app, intArrayOf(WIDGET)) }
    }

    @Test
    fun `the sheet's name up to 0_4 still opens it, for widgets not drawn again since the update`() {
        // A widget's tap intents name the activity they were drawn with: .ui.RoomControlActivity
        // up to 0.4.0. The manifest keeps that name as an alias of this one.
        val old = ComponentName(app, "io.github.kopecmi8.hasstiles.ui.RoomControlActivity")
        assertEquals(GroupControlActivity::class.java.name, app.packageManager.getActivityInfo(old, 0).targetActivity)
        val resolved = app.packageManager.resolveActivity(Intent().setComponent(old), 0)
        assertEquals(GroupControlActivity::class.java.name, resolved?.activityInfo?.targetActivity)
    }

    private companion object {
        const val WIDGET = 4811
    }
}
