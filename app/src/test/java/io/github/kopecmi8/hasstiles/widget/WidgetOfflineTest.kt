package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Reachability
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the widget shows while Home Assistant can't be reached. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi", sdk = [30, 33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetOfflineTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val offline get() = app.getString(R.string.widget_offline)
    private val retry get() = app.getString(R.string.widget_offline_retry)

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        StateRepository.upsertAll(listOf(EntityState("light.kitchen", "on"), EntityState("sensor.power", "120 W")))
    }

    @After
    fun tearDown() = Reachability.reached()

    @Test
    fun `offline the title row says so and the last states stay`() {
        Reachability.lost()
        val widget = widget(title = "Kitchen")

        assertTrue(offline in widget.texts())
        assertTrue("120 W" in widget.texts())
        assertFalse(retry in widget.descriptions())
    }

    @Test
    fun `offline a widget one cell wide has a whole icon by the title that tries again, with a background or without`() {
        Reachability.lost()
        for (transparent in listOf(false, true)) {
            val widget = widget(title = "Kitchen", width = 57, transparent = transparent)

            assertFalse(offline in widget.texts())
            assertFalse(app.getString(R.string.refresh) in widget.descriptions())
            val density = app.resources.displayMetrics.density
            val icon = widget.all().single { it.contentDescription == retry }
            assertEquals((20 * density).toInt(), icon.width)
            val row = icon.parent as View
            assertTrue("the icon ends at ${icon.right} of ${row.width}", icon.right <= row.width)
            assertTrue("no room for the title", widget.all().single { it is TextView && it.text.toString() == "Kitchen" }.width > 8 * density)
        }
    }

    @Test
    fun `offline a widget without a title has a badge`() {
        Reachability.lost()
        val widget = widget(title = null)

        assertTrue(retry in widget.descriptions())
        assertTrue("120 W" in widget.texts())
    }

    @Test
    fun `a widget with a hidden name is as one without a title`() {
        Reachability.lost()
        val widget = widget(title = "Kitchen", titleHidden = true)

        assertFalse("Kitchen" in widget.texts())
        assertFalse(offline in widget.texts())
        assertTrue(retry in widget.descriptions())
    }

    @Test
    fun `online nothing says offline`() {
        Reachability.reached()
        listOf("Kitchen", null).forEach { title ->
            val widget = widget(title)
            assertFalse(offline in widget.texts())
            assertFalse(retry in widget.descriptions())
        }
    }

    @Test
    fun `an entity Home Assistant no longer has says so instead of loading`() {
        Reachability.reached()
        StateRepository.change("sensor.power") { null }
        assertTrue(app.getString(R.string.state_loading) in widget(title = null).texts())
        StateRepository.remove("sensor.power")
        val texts = widget(title = null).texts()
        assertTrue(app.getString(R.string.state_missing) in texts)
        assertFalse(app.getString(R.string.state_loading) in texts)
    }

    @Test
    fun `a missing sensor's chip shows its name`() {
        Reachability.reached()
        StateRepository.remove("sensor.power")
        val texts = widget(title = null, style = ItemStyle.CHIP).texts()
        assertTrue("sensor.power" in texts)
        assertFalse(app.getString(R.string.state_missing) in texts)
    }

    @Test
    fun `offline a light that was on loses its color`() {
        Reachability.reached()
        assertTrue(colorful(widget(title = null)))
        Reachability.lost()
        assertFalse(colorful(widget(title = null)))
    }

    /** Whether the light's icon (the left end of the first tile) has the amber of a light that is on. */
    private fun colorful(widget: View): Boolean {
        val bitmap = Bitmap.createBitmap(widget.width, widget.height, Bitmap.Config.ARGB_8888)
        widget.draw(Canvas(bitmap))
        return (0 until bitmap.width / 4).any { x ->
            (0 until bitmap.height).any { y ->
                val c = bitmap.getPixel(x, y)
                android.graphics.Color.red(c) - android.graphics.Color.blue(c) > 100
            }
        }
    }

    private fun widget(title: String?, style: ItemStyle = ItemStyle.TILE, width: Int = WIDTH, transparent: Boolean = false, titleHidden: Boolean = false): View = runBlocking {
        val items = listOf(WidgetItem("light.kitchen", style = style), WidgetItem("sensor.power", style = style))
        WidgetConfigStore.save(app, ID, WidgetConfig(title, items, transparentBackground = transparent, titleHidden = titleHidden))
        val views = HassTilesWidget().compose(app, AppWidgetId(ID), size = DpSize(width.dp, HEIGHT.dp))
        val parent = FrameLayout(app)
        parent.addView(views.apply(app, parent))
        val density = app.resources.displayMetrics.density
        val (w, h) = (width * density).toInt() to (HEIGHT * density).toInt()
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, w, h)
        parent
    }

    private fun View.all(): List<View> =
        listOf(this) + (this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } }.orEmpty()

    private fun View.texts() = all().filterIsInstance<TextView>().map { it.text.toString() }
    private fun View.descriptions() = all().mapNotNull { it.contentDescription?.toString() }

    private companion object {
        const val ID = -8
        const val WIDTH = 373
        const val HEIGHT = 110
    }
}
