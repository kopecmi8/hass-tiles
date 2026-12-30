package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TileContent
import io.github.kopecmi8.hasstiles.data.Transparency
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A widget with a transparent background, drawn: nothing between the tiles, and nothing of the wallpaper
 * through them. Before and from Android 12, where the fills are made differently ([roundedBackground]).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-mdpi", sdk = [30, 35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTransparentTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        StateRepository.upsertAll(listOf(EntityState("light.on", "on"), EntityState("light.off", "off"), EntityState("sensor.t", "21")))
    }

    @Test
    fun `tiles that are on and off are opaque, and there is nothing between them`() {
        val widget = draw(WidgetConfig(items = TILES, transparentBackground = true))

        assertEquals(0, widget.alphaAt(WIDTH / 2, 4))
        assertEquals(0, widget.alphaAt(WIDTH / 2, HEIGHT / 2))
        // Beside the text, near the bottom of each tile.
        assertEquals(255, widget.alphaAt(WIDTH / 4, HEIGHT - 16))
        assertEquals(255, widget.alphaAt(WIDTH * 3 / 4, HEIGHT - 16))
    }

    @Test
    fun `chips and the title are opaque`() {
        val chips = TILES.map { it.copy(style = ItemStyle.CHIP) }
        val widget = draw(WidgetConfig("Home", chips, transparentBackground = true))

        assertEquals(255, widget.alphaAt(WIDTH / 2, 14))
        // The first chip, that is on, left of its icon.
        assertEquals(255, widget.alphaAt(16, 10 + 30 + 17))
        assertEquals(0, widget.alphaAt(WIDTH / 2, HEIGHT - 16))
    }

    @Test
    fun `the wallpaper shows through glass tiles, chips and the title, but not through the icons' circles`() {
        val tiles = draw(WidgetConfig(items = TILES, transparentBackground = true, transparentTiles = true))
        assertEquals(0, tiles.alphaAt(WIDTH / 2, HEIGHT / 2))
        assertEquals(Glass.ALPHA_ON, tiles.alphaAt(WIDTH / 4, HEIGHT - 16))
        assertEquals(Glass.ALPHA, tiles.alphaAt(WIDTH * 3 / 4, HEIGHT - 16))
        // Left of the icon, in its 42dp circle: the light that is on, then the one that is off.
        assertEquals(255, tiles.alphaAt(10 + 12 + 5, HEIGHT / 2))
        assertEquals(255, tiles.alphaAt(WIDTH / 2 + 4 + 12 + 5, HEIGHT / 2))

        val chips = TILES.map { it.copy(style = ItemStyle.CHIP) }
        val widget = draw(WidgetConfig("Home", chips, transparentBackground = true, transparentTiles = true))
        assertEquals(Glass.ALPHA, widget.alphaAt(WIDTH / 2, 14))
        // Before the first chip's circle.
        assertEquals(Glass.ALPHA_ON, widget.alphaAt(13, 10 + 30 + 17))
    }

    @Test
    fun `the circle of just an icon is opaque`() {
        val widget = draw(WidgetConfig(items = TILES, tileContent = TileContent.ICON, transparentBackground = true))

        // 64dp circles in the middle of each half; a point in the circle beside the icon.
        assertEquals(255, widget.alphaAt(WIDTH / 4 - 25, HEIGHT / 2))
        assertEquals(255, widget.alphaAt(WIDTH * 3 / 4 + 25, HEIGHT / 2))
        assertEquals(0, widget.alphaAt(WIDTH / 4 - 45, HEIGHT / 2))
    }

    @Test
    fun `a tile like an app is the icon with the name on the wallpaper, a sensor's with its reading`() {
        val one = config("light.on", TileContent.APP)
        val widget = render(one, 85, 95)

        assertEquals(listOf("light.on"), widget.texts())
        val drawn = widget.drawn()
        // In the circle beside the icon, then beside the circle, where a tile would be filled.
        assertEquals(255, drawn.alphaAt(85 / 2 - 24, 34))
        assertEquals(0, drawn.alphaAt(7, 48))
        // With see-through tiles too there is no glass around it.
        assertEquals(0, render(one.withTransparency(Transparency.TILES), 85, 95).drawn().alphaAt(7, 48))
        assertEquals(listOf("21", "sensor.t"), render(config("sensor.t", TileContent.APP), 85, 95).texts())
        assertEquals(2, render(config("light.on", TileContent.STATE), 85, 95).texts().size)
        // A space at the end would push the name off the middle.
        val spaced = one.copy(items = listOf(WidgetItem("light.on", name = "Kitchen ")))
        assertEquals(listOf("Kitchen"), render(spaced, 85, 95).texts())
    }

    @Test
    fun `on a widget with a background too, icons like apps have no tiles`() {
        val widget = draw(WidgetConfig(items = TILES, tileContent = TileContent.APP))

        assertEquals(widget.getPixel(WIDTH / 2, 4), widget.getPixel(20, HEIGHT / 2))
        assertEquals(widget.getPixel(WIDTH / 2, 4), widget.getPixel(WIDTH - 20, HEIGHT / 2))
    }

    @Test
    fun `lines divide icons without tiles on a widget with a background`() {
        // The line is a pixel wide, in the middle of the gap or beside it.
        fun View.middle() = drawn().let { bitmap -> (-2..2).map { bitmap.getPixel(WIDTH / 2 + it, HEIGHT / 2) }.toSet() }
        fun lined(config: WidgetConfig) = render(config, WIDTH, HEIGHT).middle().size > 1
        for (content in listOf(TileContent.APP, TileContent.ICON)) {
            val icons = WidgetConfig(items = TILES, tileContent = content)
            assertTrue("$content", lined(icons))
            // It is a part of the background.
            assertFalse("$content", lined(icons.withTransparency(Transparency.WIDGET)))
            // A single one has nothing to be divided from.
            val single = draw(icons.copy(items = TILES.take(1)))
            for (x in listOf(12, WIDTH - 12)) assertEquals("$content at $x", single.getPixel(WIDTH / 2, 4), single.getPixel(x, HEIGHT / 2))
        }
        assertFalse(lined(WidgetConfig(items = TILES, tileContent = TileContent.NAME)))
        // Three in two rows: the line goes on beside the empty place.
        val three = render(WidgetConfig(items = TILES + WidgetItem("sensor.t"), tileContent = TileContent.ICON), WIDTH, 300).drawn()
        for (y in listOf(75, 225)) assertTrue("at $y", (-2..2).map { three.getPixel(WIDTH / 2 + it, y) }.toSet().size > 1)
    }

    @Test
    fun `lines leave room for a lot of icons, as a widget can have only so many views`() {
        val lights = List(70) { WidgetItem(if (it % 2 == 0) "light.on" else "light.off") }
        val sensors = List(24) { WidgetItem("sensor.t") }
        for (content in listOf(TileContent.APP, TileContent.ICON)) for (items in listOf(lights, sensors)) {
            val drawn = runCatching { render(WidgetConfig(items = items, tileContent = content), 373, 410) }
            assertEquals("$content, ${items.size} of ${items.first().entityId}", null, drawn.exceptionOrNull())
        }
    }

    @Test
    fun `the launcher leaves its corners alone, which would cut into the names`() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // Launchers skip a widget with a single view marked as its background that clips to its own outline.
        val background = render(config("light.on", TileContent.APP), 85, 95).withId(android.R.id.background).single()
        assertTrue(background.clipToOutline)
        val outline = Outline().also { background.outlineProvider.getOutline(background, it) }
        assertEquals(0f, outline.radius)
        assertEquals(85 to 95, background.width to background.height)
    }

    @Test
    fun `without the setting, or with just a message to show, the widget has its background`() {
        assertEquals(255, draw(WidgetConfig(items = TILES)).alphaAt(WIDTH / 2, 4))
        assertEquals(255, draw(WidgetConfig(transparentBackground = true)).alphaAt(WIDTH / 2, 4))
    }

    private fun Bitmap.alphaAt(x: Int, y: Int) = Color.alpha(getPixel(x, y))

    private fun config(id: String, content: TileContent) =
        WidgetConfig(items = listOf(WidgetItem(id)), tileContent = content, transparentBackground = true)

    private fun draw(config: WidgetConfig): Bitmap = render(config, WIDTH, HEIGHT).drawn()

    private fun render(config: WidgetConfig, width: Int, height: Int): View = runBlocking {
        WidgetConfigStore.save(app, ID, config)
        val views = HassTilesWidget().compose(app, AppWidgetId(ID), size = DpSize(width.dp, height.dp))
        val parent = AppWidgetHostView(app)
        parent.addView(views.apply(app, parent))
        parent.setPadding(0, 0, 0, 0)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, width, height)
        parent
    }

    private fun View.drawn(): Bitmap = createBitmap(width, height).also { draw(Canvas(it)) }

    /** Before Android 12 Glance gives a view its size by an invisible text without any. */
    private fun View.texts(): List<String> = when {
        visibility != View.VISIBLE -> emptyList()
        this is TextView -> listOf(text.toString())
        this is ViewGroup -> List(childCount) { getChildAt(it) }.flatMap { it.texts() }
        else -> emptyList()
    }

    private fun View.withId(id: Int): List<View> =
        listOf(this).filter { it.id == id } + if (this is ViewGroup) List(childCount) { getChildAt(it) }.flatMap { it.withId(id) } else emptyList()

    private companion object {
        // Below -1: an id of no widget on the home screen, which Glance composes without a launcher.
        const val ID = -7
        const val WIDTH = 300
        const val HEIGHT = 100
        val TILES = listOf(WidgetItem("light.on"), WidgetItem("light.off"))
    }
}
