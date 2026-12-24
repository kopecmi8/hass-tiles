package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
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

    private fun show(draft: GroupDraft, registry: Registry = Registry(emptyMap())) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    GroupEditor(draft, all = states, registry = registry, onCancel = {}, onSave = {}, savesNow = false)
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
