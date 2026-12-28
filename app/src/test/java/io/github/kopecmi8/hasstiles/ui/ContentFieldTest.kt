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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.WidgetItem
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * What an item shows for its state, as an entity's dialog sets it: the field, the list to tick
 * the state and attributes in, and what saving makes of it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class ContentFieldTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null

    private var content by mutableStateOf(emptyList<String>())
    private var picking by mutableStateOf(false)

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun show() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    ContentField(CLIMATE.entityId, content) { picking = true }
                    if (picking) {
                        ContentPickerDialog(CLIMATE.entityId, CLIMATE, listOf("temperature", "fan_mode"), content, { picking = false }) {
                            content = it
                            picking = false
                        }
                    }
                }
            }
        }
    }

    private fun field(value: String) = compose.onNodeWithContentDescription("${string(R.string.item_content)}: $value")

    private fun default() = string(R.string.item_content_default)

    @Test
    fun `the state and attributes are ticked in the order they show`() {
        show()
        field(default()).performClick()

        compose.onNodeWithText("fan_mode · ${string(R.string.item_content_no_value)}").assertExists()
        compose.onNodeWithText(string(R.string.item_content_state)).performClick()
        compose.onNodeWithText("temperature · 21°").performClick()
        // How it will look.
        compose.onNodeWithText("${string(R.string.state_heat)} · 21°").assertExists()
        compose.onNodeWithText("fan_mode", substring = true).performClick()
        compose.onNodeWithText(string(R.string.done)).performClick()

        assertEquals(listOf("state", "temperature", "fan_mode"), content)
        field(listOf(R.string.item_content_state, R.string.attribute_target_temperature, R.string.attribute_fan_mode).joinToString(" · ", transform = ::string)).assertExists()
    }

    @Test
    fun `the default is instead of anything else, and there when nothing is`() {
        show()
        field(default()).performClick()
        compose.onNodeWithText(default()).assertIsOn()
        compose.onNodeWithText("temperature", substring = true).performClick()
        compose.onNodeWithText(default()).assertIsOff()
        compose.onNodeWithText("temperature", substring = true).performClick()
        compose.onNodeWithText(default()).assertIsOn()

        compose.onNodeWithText("temperature", substring = true).performClick()
        compose.onNodeWithText(default()).performClick()
        compose.onNodeWithText("temperature", substring = true).assertIsOff()
        compose.onNodeWithText(string(R.string.done)).performClick()
        assertEquals(emptyList<String>(), content)
    }

    @Test
    fun `leaving the list changes nothing`() {
        show()
        field(default()).performClick()
        compose.onNodeWithText("temperature", substring = true).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        assertEquals(emptyList<String>(), content)
    }

    @Test
    fun `what is ticked is saved, the default as nothing set`() {
        val item = WidgetItem("climate.x")
        val both = item.withContent(listOf("state", "temperature", "fan_mode"))
        assertEquals(listOf("state", "temperature", "fan_mode"), both.stateContent)
        assertEquals(both.stateContent, contentOf(both))
        assertEquals(emptyList<String>(), contentOf(item))
        assertEquals(item, both.withContent(emptyList()))
        // Just the mode, without what it does and the temperature.
        assertEquals(listOf("state"), item.withContent(listOf("state")).stateContent)

        // A sensor's default is its state, so there is no other choice for it.
        val sensor = WidgetItem("sensor.x")
        assertEquals(listOf("state"), contentOf(sensor))
        assertEquals(sensor, sensor.withContent(listOf("state", "battery")).withContent(listOf("state")))
    }

    private fun string(id: Int) = app.getString(id)

    private companion object {
        val CLIMATE = EntityState("climate.x", "heat", HaJson.parseToJsonElement("""{"temperature": 21}""") as JsonObject)
    }
}
