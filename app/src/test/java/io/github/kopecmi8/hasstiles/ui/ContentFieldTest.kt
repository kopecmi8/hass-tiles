package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
 * What an item shows for its state, as an entity's dialog sets it: the drop-down with the attribute
 * under it, the list the attribute is picked from, and what saving makes of it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class ContentFieldTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null

    private var choice by mutableStateOf(ContentChoice.STATE)
    private var attribute by mutableStateOf<String?>(null)
    private var pickingFor by mutableStateOf<ContentChoice?>(null)

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun show() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    ContentField(CLIMATE.entityId, choice, attribute, { c -> choice = c }, { c -> pickingFor = c })
                    pickingFor?.let { wanted ->
                        AttributePickerDialog(CLIMATE.entityId, CLIMATE, listOf("temperature", "fan_mode"), attribute, { pickingFor = null }) { a ->
                            choice = wanted
                            attribute = a
                            pickingFor = null
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `showing an attribute picks it first, from a list with the values now`() {
        show()

        compose.onNodeWithText(string(R.string.item_content_state)).performClick()
        compose.onNodeWithText(string(R.string.item_content_both)).performClick()
        assertEquals(ContentChoice.STATE, choice)
        compose.onNodeWithText("fan_mode · ${string(R.string.item_content_no_value)}").assertExists()
        compose.onNodeWithText("temperature · 21°").performClick()

        assertEquals(ContentChoice.BOTH, choice)
        assertEquals("temperature", attribute)
        compose.onNodeWithContentDescription("${string(R.string.item_content_attribute)}: ${string(R.string.attribute_target_temperature)}").assertExists()
    }

    @Test
    fun `leaving the list without picking keeps the state`() {
        show()

        compose.onNodeWithText(string(R.string.item_content_state)).performClick()
        compose.onNodeWithText(string(R.string.item_content_attribute)).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        assertEquals(ContentChoice.STATE, choice)
        assertEquals(null, attribute)
    }

    @Test
    fun `the choice is saved, and read back as it was`() {
        val item = WidgetItem("climate.x")
        ContentChoice.entries.forEach { choice ->
            val saved = item.withContent(choice, "temperature")
            assertEquals(choice, contentChoiceOf(saved))
            assertEquals(if (choice == ContentChoice.STATE) null else "temperature", attributeOf(saved))
        }
        assertEquals(listOf("temperature"), item.withContent(ContentChoice.ATTRIBUTE, "temperature").stateContent)
        assertEquals(listOf("state", "temperature"), item.withContent(ContentChoice.BOTH, "temperature").stateContent)
        assertEquals(item, item.withContent(ContentChoice.BOTH, "temperature").withContent(ContentChoice.STATE, "temperature"))
    }

    @Test
    fun `more attributes than the dialog offers are kept unless changed`() {
        val two = WidgetItem("climate.x", stateContent = listOf("temperature", "fan_mode"))
        assertEquals(two, two.withContent(contentChoiceOf(two), attributeOf(two)))
        assertEquals(listOf("fan_mode"), two.withContent(ContentChoice.ATTRIBUTE, "fan_mode").stateContent)
    }

    private fun string(id: Int) = app.getString(id)

    private companion object {
        val CLIMATE = EntityState("climate.x", "heat", HaJson.parseToJsonElement("""{"temperature": 21}""") as JsonObject)
    }
}
