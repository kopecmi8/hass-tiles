package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The color of an item, picked from the few there are, and back to the automatic one. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class ColorFieldTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null
    private var color by mutableStateOf<String?>(null)

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun field(value: Int) = compose.onNodeWithContentDescription("${app.getString(R.string.item_color)}: ${app.getString(value)}")

    private fun choice(value: Int) = compose.onNodeWithText(app.getString(value))

    @Test
    fun `a tap on a color picks it, and on automatic takes it back`() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent { HassTilesTheme { ColorField(color) { picked -> color = picked } } }
        }
        field(R.string.color_auto).performClick()
        choice(R.string.color_auto).assertIsSelected()
        choice(R.string.color_red).performClick()
        compose.waitForIdle()
        assertEquals("red", color)

        field(R.string.color_red).performClick()
        choice(R.string.color_red).assertIsSelected()
        choice(R.string.color_auto).performClick()
        compose.waitForIdle()
        assertNull(color)
        field(R.string.color_auto).assertExists()
    }
}
