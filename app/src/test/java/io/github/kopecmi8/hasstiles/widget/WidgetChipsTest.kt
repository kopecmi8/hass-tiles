package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widget as the launcher inflates it: every chip is in it, whatever the widget's size. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetChipsTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        StateRepository.upsertAll((CHIPS + TILES).mapIndexed { i, id -> EntityState(id, "${1001 + i} W") })
    }

    @Test
    fun `chips that leave no room for tiles scroll together with them`() {
        val widget = widget(CHIPS.take(12), TILES, HEIGHT_4X2)

        assertNotNull(widget.list())
        assertEquals(READINGS.take(12), widget.chips())
        assertEquals(TILES.size, widget.tiles())
    }

    @Test
    fun `chips that leave room for tiles stay above them`() {
        val widget = widget(CHIPS.take(3), TILES.take(2), HEIGHT_4X2)

        assertNull(widget.list())
        assertEquals(READINGS.take(3), widget.chips())
        assertEquals(2, widget.tiles())
    }

    @Test
    fun `a tall widget keeps more than three lines of chips in place`() {
        val widget = widget(CHIPS, TILES, height = 560)

        assertNull(widget.list())
        assertEquals(READINGS, widget.chips())
        assertEquals(TILES.size, widget.tiles())
    }

    @Test
    fun `chips alone in a low widget scroll`() {
        val widget = widget(CHIPS.take(12), emptyList(), height = 100)

        assertNotNull(widget.list())
        assertEquals(READINGS.take(12), widget.chips())
    }

    private fun widget(chips: List<String>, tiles: List<String>, height: Int): View = runBlocking {
        val items = chips.map { WidgetItem(it, style = ItemStyle.CHIP) } + tiles.map { WidgetItem(it) }
        WidgetConfigStore.save(app, ID, WidgetConfig(items = items))
        val views = HassTilesWidget().compose(app, AppWidgetId(ID), size = DpSize(WIDTH.dp, height.dp))
        // Android fills a widget's list only inside the launcher's host view.
        val parent = AppWidgetHostView(app)
        val density = app.resources.displayMetrics.density
        parent.addView(views.apply(app, parent))
        val (w, h) = (WIDTH * density).toInt() to (height * density).toInt()
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, w, h)
        parent
    }

    private fun View.children(): List<View> = (this as? ViewGroup)?.let { g -> List(g.childCount) { g.getChildAt(it) } }.orEmpty()

    private fun View.list(): ListView? = this as? ListView ?: children().firstNotNullOfOrNull { it.list() }

    /** All texts in the order they are shown, a list's from all its rows, on screen or not. */
    private fun View.texts(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ListView -> (0 until adapter.count).flatMap { adapter.getView(it, null, this).texts() }
        else -> children().flatMap { it.texts() }
    }

    /** A sensor's chip shows just its reading, a tile its name (here the entity's id) and the reading. */
    private fun View.chips() = texts().takeWhile { !it.startsWith("sensor.") }
    private fun View.tiles() = texts().count { it.startsWith("sensor.") }

    private companion object {
        // Below -1: an id of no widget on the home screen, which Glance composes without a launcher.
        const val ID = -7

        // 4x2 on a 411dp phone, where two rows of tiles or three lines of chips and a row fit.
        const val WIDTH = 373
        const val HEIGHT_4X2 = 200

        val CHIPS = List(20) { "sensor.chip_$it" }
        val TILES = List(4) { "sensor.tile_$it" }
        val READINGS = List(20) { "${1001 + it} W" }
    }
}
