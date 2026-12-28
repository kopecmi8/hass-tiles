package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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

    private var content by mutableStateOf(listOf("state"))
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

    @Test
    fun `the state and attributes are ticked in the order they show`() {
        show()
        field(string(R.string.item_content_state)).performClick()

        compose.onNodeWithText("fan_mode · ${string(R.string.item_content_no_value)}").assertExists()
        compose.onNodeWithText("temperature · 21°").performClick()
        // How it will look.
        compose.onNodeWithText("${string(R.string.state_heat)} · 21°").assertExists()
        compose.onNodeWithText("fan_mode", substring = true).performClick()
        compose.onNodeWithText(string(R.string.done)).performClick()

        assertEquals(listOf("state", "temperature", "fan_mode"), content)
        field(listOf(R.string.item_content_state, R.string.attribute_target_temperature, R.string.attribute_fan_mode).joinToString(" · ", transform = ::string)).assertExists()
    }

    @Test
    fun `something has to stay ticked, and leaving the list changes nothing`() {
        show()
        field(string(R.string.item_content_state)).performClick()
        compose.onNodeWithText(string(R.string.item_content_state)).performClick()
        compose.onNodeWithText(string(R.string.done)).assertIsNotEnabled()
        compose.onNodeWithText("temperature", substring = true).performClick()
        compose.onNodeWithText(string(R.string.done)).assertIsEnabled()
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        assertEquals(listOf("state"), content)
    }

    @Test
    fun `what is ticked is saved, just the state as nothing set`() {
        val item = WidgetItem("climate.x")
        val both = item.withContent(listOf("state", "temperature", "fan_mode"))
        assertEquals(listOf("state", "temperature", "fan_mode"), both.stateContent)
        assertEquals(both.stateContent, contentOf(both))
        assertEquals(listOf("state"), contentOf(item))
        assertEquals(item, item.withContent(listOf("state")))
        assertEquals(item, both.withContent(listOf("state")))
        assertEquals(listOf("temperature"), both.withContent(listOf("temperature")).stateContent)
    }

    private fun string(id: Int) = app.getString(id)

    private companion object {
        val CLIMATE = EntityState("climate.x", "heat", HaJson.parseToJsonElement("""{"temperature": 21}""") as JsonObject)
    }
}
