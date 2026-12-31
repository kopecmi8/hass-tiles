package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupIconAction
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The group editor's chips and the switch for the tile's readings, tapped as the user does; what it would save is in the draft. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2000dp")
class GroupEditorTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null
    private val states = listOf(
        state("light.a", "on", "Lamp"),
        state("sensor.t", "21", "Temperature", "temperature"),
        state("sensor.h", "48", "Humidity", "humidity"),
    )

    @Before
    fun setUp() {
        MdiIcons.ensureLoaded(app)
        StateRepository.upsertAll(states)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        states.forEach { StateRepository.remove(it.entityId) }
    }

    @Test
    fun `the readings switch turns off the tile's readings and leaves the chips as they are`() {
        val draft = GroupDraft(
            WidgetItem.group("Hall", null, listOf("sensor.t", "sensor.h"))
                .withMembers(listOf("sensor.t", "sensor.h"), mapOf("sensor.t" to MemberSettings(style = ItemStyle.CHIP))),
        )
        val before = draft.edited()
        show(draft)

        compose.onNodeWithText(app.getString(R.string.group_tile_readings)).performClick()
        compose.waitForIdle()
        assertFalse(draft.edited().tile.showReadings)
        assertEquals(listOf("sensor.t"), draft.edited().chipMembers)

        compose.onNodeWithText(app.getString(R.string.group_tile_readings)).performClick()
        compose.waitForIdle()
        assertEquals(before, draft.edited())
    }

    @Test
    fun `the list of members shows what each is set to show`() {
        val lamp = EntityState("light.a", "on", buildJsonObject { put("friendly_name", JsonPrimitive("Lamp")); put("brightness", JsonPrimitive(200)) })
        StateRepository.upsertAll(listOf(lamp))
        show(GroupDraft(WidgetItem.group("Hall", null, listOf("light.a")).withMembers(listOf("light.a"), mapOf("light.a" to MemberSettings(stateContent = listOf("brightness"))))))

        compose.onNodeWithText("78 %").assertExists()
    }

    @Test
    fun `the Chip button makes a member a chip, and a row again`() {
        val draft = GroupDraft(WidgetItem.group("Hall", null, listOf("sensor.t")))
        show(draft)
        val chip = compose.onNodeWithText(app.getString(R.string.configure_chip))

        chip.assertIsNotSelected().performClick()
        chip.assertIsSelected()
        assertEquals(listOf("sensor.t"), draft.edited().chipMembers)

        chip.performClick()
        chip.assertIsNotSelected()
        assertFalse(draft.hasEdits)
    }

    @Test
    fun `filling in from an area makes its temperature and humidity sensors chips, first in the group`() {
        val draft = GroupDraft(null)
        show(
            draft,
            Registry(
                states.associate { it.entityId to RegistryInfo(category = null, hidden = false, areaId = "hall") },
                listOf(Area("hall", "Hall", temperatureSensor = "sensor.t", humiditySensor = "sensor.h")),
            ),
        )

        compose.onNodeWithText("Hall").performClick()
        compose.waitForIdle()

        assertEquals(listOf("sensor.t", "sensor.h", "light.a"), draft.members.toList())
        assertEquals(listOf("sensor.t", "sensor.h"), draft.edited().chipMembers)
        assertTrue(draft.edited().tile.showReadings)
    }

    @Test
    fun `removing the entity the icon runs keeps it asking first, and adding it back takes that along`() {
        val asks = mapOf("light.a" to MemberSettings(confirm = ConfirmMode.DIALOG))
        val draft = GroupDraft(
            WidgetItem.group("Hall", null, emptyList()).withMembers(listOf("light.a"), asks).copy(groupTile = GroupTile().withMain("light.a")),
        )
        val before = draft.edited()
        show(draft)

        compose.onNodeWithContentDescription(app.getString(R.string.remove)).performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), draft.edited().members)
        assertEquals(mapOf("light.a" to ConfirmMode.DIALOG), draft.edited().tile.confirm)

        draft.addMember("light.a")
        assertEquals(before, draft.edited())

        // Turned off while it wasn't a member, it stays off.
        draft.removeMember("light.a")
        draft.tile = draft.tile.withConfirm("light.a", ConfirmMode.NONE)
        draft.addMember("light.a")
        assertEquals(emptyMap<String, MemberSettings>(), draft.edited().memberSettings)
    }

    @Test
    fun `asking first is under the icon, for an entity it runs that can ask and isn't a member`() {
        val draft = GroupDraft(WidgetItem.group("Hall", null, listOf("light.a")).copy(groupTile = GroupTile().withMain("cover.hall_door")))
        show(draft)
        val ask = compose.onNodeWithText(app.getString(R.string.item_confirm))
        fun top(text: Int) = compose.onNodeWithText(app.getString(text)).getUnclippedBoundsInRoot().top
        assertTrue(top(R.string.item_icon_tap) < top(R.string.item_confirm) && top(R.string.item_confirm) < top(R.string.item_tap_tile))
        ask.performClick()
        compose.waitForIdle()
        assertEquals(mapOf("cover.hall_door" to ConfirmMode.DIALOG), draft.edited().tile.confirm)

        // Only the icon asks, so there is nothing to set while it doesn't run it; the setting is kept.
        draft.tile = draft.tile.copy(iconAction = GroupIconAction.LIGHTS)
        compose.waitForIdle()
        ask.assertDoesNotExist()
        draft.tile = draft.tile.copy(iconAction = GroupIconAction.MAIN)
        compose.waitForIdle()
        ask.assertExists()
        draft.addMember("cover.hall_door")
        assertEquals(ConfirmMode.DIALOG, draft.edited().memberSettings["cover.hall_door"]?.confirm)
        draft.removeMember("cover.hall_door")
        assertEquals(mapOf("cover.hall_door" to ConfirmMode.DIALOG), draft.edited().tile.confirm)

        // A lock doesn't act on a tap by default, so the icon doesn't run it.
        draft.tile = GroupTile().withMain("lock.door")
        compose.waitForIdle()
        ask.assertDoesNotExist()
        draft.tile = draft.tile.withIconEntity("lock.door")
        compose.waitForIdle()
        ask.assertExists()
        draft.tile = GroupTile().withMain("light.b")
        compose.waitForIdle()
        ask.assertDoesNotExist()
        draft.tile = GroupTile().withMain("cover.hall_door")
        draft.addMember("cover.hall_door")
        compose.waitForIdle()
        ask.assertDoesNotExist()
    }

    @Test
    fun `what tapping the tile does is picked in a dialog, while the icon does something`() {
        val draft = GroupDraft(WidgetItem.group("Hall", null, listOf("light.a")))
        show(draft)
        compose.onNodeWithText(app.getString(R.string.group_tap_open)).assertExists()

        compose.onNodeWithText(app.getString(R.string.item_tap_tile)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.group_tap_quick)).assertIsNotSelected().performClick()
        compose.waitForIdle()
        assertEquals(TapMode.QUICK, draft.edited().tapMode)
        // The dialog is closed and the row says what was picked.
        compose.onNodeWithText(app.getString(R.string.group_tap_open)).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.group_tap_quick)).assertExists()

        draft.tile = draft.tile.copy(iconAction = GroupIconAction.NONE)
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.item_tap_tile)).assertDoesNotExist()
    }

    @Test
    fun `filling in from an area drops a main entity from elsewhere and keeps one of its own`() {
        val registry = Registry(
            states.associate { it.entityId to RegistryInfo(category = null, hidden = false, areaId = "hall") },
            listOf(Area("hall", "Hall")),
        )
        val garage = GroupTile().withMain("cover.garage").withConfirm("cover.garage", ConfirmMode.DIALOG)
        val draft = GroupDraft(WidgetItem.group("Garage", null, listOf("cover.garage")).copy(groupTile = garage))
        show(draft, registry)
        compose.onNodeWithText("Hall").performClick()
        compose.waitForIdle()
        assertEquals(null, draft.edited().groupTile)

        val own = GroupDraft(null)
        own.tile = GroupTile().withMain("light.a").withConfirm("light.a", ConfirmMode.DIALOG)
        own.replaceMembers(listOf("light.a", "sensor.t"), chips = setOf("sensor.t"))
        assertEquals(GroupTile().withMain("light.a"), own.edited().tile)
        assertEquals(ConfirmMode.DIALOG, own.edited().memberSettings["light.a"]?.confirm)
        assertEquals(listOf("sensor.t"), own.edited().chipMembers)
    }

    @Test
    fun `filters show once the search is tapped, are kept for the next search when an entity is added, and Back closes them before leaving`() {
        val registry = Registry(
            states.associate { it.entityId to RegistryInfo(null, false, areaId = if (it.entityId == "sensor.h") null else "hall") },
            listOf(Area("hall", "Hall")),
        )
        val draft = GroupDraft(null)
        show(draft, registry)
        val nameField = compose.onNodeWithText(app.getString(R.string.item_name))

        val sensors = compose.onNodeWithText(app.getString(R.string.type_sensors))

        sensors.assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        compose.waitForIdle()
        nameField.assertExists()
        sensors.performClick().assertIsSelected()
        compose.onNodeWithText("Lamp").assertDoesNotExist()
        nameField.assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.filter_area)).performClick()
        compose.onNodeWithText("Hall").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Humidity").assertDoesNotExist()
        compose.onNodeWithText("Temperature").performClick()
        compose.waitForIdle()
        assertEquals(listOf("sensor.t"), draft.members.toList())
        nameField.assertExists()
        sensors.assertDoesNotExist()

        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        compose.waitForIdle()
        sensors.assertIsSelected()
        nameField.assertDoesNotExist()

        controller!!.get().let { a -> a.runOnUiThread { a.onBackPressedDispatcher.onBackPressed() } }
        compose.waitForIdle()
        nameField.assertExists()
        compose.onNodeWithText(app.getString(R.string.leave_title)).assertDoesNotExist()
        sensors.assertDoesNotExist()
    }

    @Test
    fun `Done without a name leads from the filtered list to the name that is missing`() {
        val draft = GroupDraft(null)
        show(draft)
        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        compose.onNodeWithText(app.getString(R.string.type_lights)).performClick()
        compose.onNodeWithText("Lamp").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.done)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.group_name_required)).assertExists()
        compose.onNodeWithText(app.getString(R.string.type_lights)).assertDoesNotExist()
        assertEquals(listOf("light.a"), draft.members.toList())
    }

    @Test
    fun `a filter waits for the entities, as after a rotation, and hides nothing until then`() {
        var all by mutableStateOf<List<EntityState>?>(states)
        show(GroupDraft(null)) { all }
        val nameField = compose.onNodeWithText(app.getString(R.string.item_name))
        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        compose.onNodeWithText(app.getString(R.string.type_lights)).performClick()
        compose.waitForIdle()
        nameField.assertDoesNotExist()
        all = null
        compose.waitForIdle()
        nameField.assertExists()
        all = states
        compose.waitForIdle()
        nameField.assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.type_lights)).assertIsSelected()
    }

    @Test
    fun `filters stay when the focus moves to them from the search`() {
        show(GroupDraft(null))
        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        val lights = compose.onNodeWithText(app.getString(R.string.type_lights))
        lights.requestFocus()
        compose.waitForIdle()
        lights.assertExists().assertIsFocused()
    }

    @Test
    fun `the cross closes the search with its text, and keeps the filter for the next one`() {
        show(GroupDraft(null))
        val search = compose.onNodeWithText(app.getString(R.string.group_search))
        val lights = compose.onNodeWithText(app.getString(R.string.type_lights))
        val cross = compose.onNode(hasContentDescription(app.getString(R.string.cancel)) and hasClickAction())
        cross.assertDoesNotExist()
        search.performClick()
        lights.performClick()
        search.performTextInput("la")
        compose.waitForIdle()
        cross.performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.item_name)).assertExists()
        compose.onNodeWithText("la").assertDoesNotExist()
        lights.assertDoesNotExist()
        cross.assertDoesNotExist()

        search.performClick()
        compose.waitForIdle()
        lights.assertIsSelected()
    }

    @Test
    fun `a keyboard's focus passing the search leaves the kept filter off, typing puts it on`() {
        show(GroupDraft(null))
        val search = compose.onNodeWithText(app.getString(R.string.group_search))
        val nameField = compose.onNodeWithText(app.getString(R.string.item_name))
        search.performClick()
        compose.onNodeWithText(app.getString(R.string.type_lights)).performClick()
        compose.onNodeWithText("Lamp").performClick()
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        try {
            search.requestFocus()
            compose.waitForIdle()
            search.assertIsFocused()
            nameField.assertExists()
            compose.onNodeWithText(app.getString(R.string.type_lights)).assertIsNotSelected()

            search.performTextInput("e")
            compose.waitForIdle()
            compose.onNodeWithText(app.getString(R.string.type_lights)).assertIsSelected()
            compose.onNodeWithText("Temperature").assertDoesNotExist()
        } finally {
            InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        }
    }

    @Test
    fun `filters go away with the last one taken off`() {
        show(GroupDraft(null))
        val sensors = compose.onNodeWithText(app.getString(R.string.type_sensors))
        compose.onNodeWithText(app.getString(R.string.group_search)).performClick()
        sensors.performClick()
        compose.waitForIdle()
        sensors.performClick()
        compose.waitForIdle()
        sensors.assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.item_name)).assertExists()
    }

    private fun show(draft: GroupDraft, registry: Registry = Registry(emptyMap()), all: () -> List<EntityState>? = { states }) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    GroupEditor(draft, all = all(), registry = registry, onCancel = {}, onSave = {}, savesNow = false)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun state(entityId: String, state: String, name: String, deviceClass: String? = null) = EntityState(
        entityId, state,
        buildJsonObject {
            put("friendly_name", JsonPrimitive(name))
            deviceClass?.let { put("device_class", JsonPrimitive(it)) }
        },
    )
}
