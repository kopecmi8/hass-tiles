package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.TileColor
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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

    @Test
    fun `the controls get the picked color, each color by an intent of its own`() {
        val rain = WidgetItem("binary_sensor.rain", color = "blue")
        val intent = EntityControlActivity.intent(app, rain)
        assertEquals("blue", intent.getStringExtra("color"))
        // Two widgets with the same entity: Android would give both the extras of the one drawn last.
        assertFalse(intent.filterEquals(EntityControlActivity.intent(app, rain.copy(color = null))))
        assertFalse(intent.filterEquals(EntityControlActivity.intent(app, rain.copy(color = "red"))))
    }

    @Test
    fun `yellow has dark text on it, and a darker yellow as a text`() {
        assertNotEquals(Color.White, contentOn(Color(EntityPresenter.AMBER)))
        assertEquals(Color.White, contentOn(Color(EntityPresenter.TEAL)))
        val texts = mutableMapOf<Int, Color>()
        var surface = Color.Unspecified
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    surface = MaterialTheme.colorScheme.surface
                    TileColor.entries.forEach { color -> texts[color.argb] = Color(color.argb).asText() }
                }
            }
        }
        compose.waitForIdle()
        texts.values.forEach { assertTrue(ColorUtils.calculateContrast(it.toArgb(), surface.toArgb()) >= 2.5) }
        assertEquals(Color(EntityPresenter.TEAL), texts[EntityPresenter.TEAL])
    }

    /** The colors of the sheet's pixels, as far as the picked one and the fan's own cyan go. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a slider in the controls has the picked color instead of the entity's own`() {
        val fan = EntityState("fan.x", "on", buildJsonObject { put("percentage", JsonPrimitive(60)) })
        var picked by mutableStateOf<Color?>(null)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent { HassTilesTheme { Column { FanControl(fan, picked) { _, _, _ -> } } } }
        }
        fun has(color: Int): Boolean {
            compose.waitForIdle()
            val view = controller!!.get().window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return color in pixels
        }
        assertTrue(has(EntityPresenter.CYAN))
        picked = Color(EntityPresenter.PURPLE)
        assertTrue(has(EntityPresenter.PURPLE))
        assertFalse(has(EntityPresenter.CYAN))
    }
}
