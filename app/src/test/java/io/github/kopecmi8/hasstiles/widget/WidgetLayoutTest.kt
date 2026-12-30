package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.res.Configuration
import android.graphics.Outline
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ListView
import android.widget.RemoteViews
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
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TileContent
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlin.math.sqrt
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser

/**
 * The widget drawn at the sizes launchers give it, with every choice of what its tiles show, looking like
 * app icons (transparent, with names) and with larger text, on the oldest Android, which has no rounded views, and a newer one: no text may be cut
 * off (shortened with "…" is fine), and no tile may be missing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetLayoutTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val density = app.resources.displayMetrics.density

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        StateRepository.upsertAll(ITEMS.map { (id, state) -> EntityState(id, state) })
    }

    @Test
    fun `no text is cut off at the usual font size`() = assertNothingCutOff(fontScale = 1f)

    @Test
    fun `no text is cut off at a larger font size`() = assertNothingCutOff(fontScale = 1.3f)

    @Test
    fun `no text is cut off at a very large font size`() = assertNothingCutOff(fontScale = 1.6f)

    /** The Pixel Launcher stopped at two rows with 50dp, though it reports 87dp for one. */
    @Test
    fun `launchers may make the widget as small as one cell`() {
        val info = app.resources.getXml(R.xml.hass_tiles_widget_info)
        while (info.next() != XmlPullParser.START_TAG) continue
        fun dp(name: String) = checkNotNull(info.getAttributeValue("http://schemas.android.com/apk/res/android", name)).removeSuffix("dip").toFloat()

        assertTrue(dp("minResizeWidth") <= 40f)
        assertTrue(dp("minResizeHeight") <= 40f)
    }

    private fun assertNothingCutOff(fontScale: Float) {
        val problems = mutableListOf<String>()
        val context = app.createConfigurationContext(Configuration(app.resources.configuration).also { it.fontScale = fontScale })
        val all = SIZES.flatMap { size -> listOf(1, 3, 4, 6, 12).flatMap { count -> TileContent.entries.map { Case(size, count, it) } + Case(size, count, TileContent.APP, transparent = true) } }
        for (some in all.chunked(60)) some.zip(compose(context, some)).forEach { (case, views) ->
            val widget = layOut(context, case, views)
            val found = mutableListOf<String>()
            check(widget, emptyList(), found)
            if (widget.list() == null) {
                // Each tile has its icon, or a sensor just its reading.
                val shown = widget.count { it is ImageView && it.contentDescription != null || it is TextView }
                if (shown < case.count) found += "only $shown of ${case.count} tiles"
            }
            problems += found.map { "$case: $it" }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    private data class Case(val size: DpSize, val count: Int, val content: TileContent, val transparent: Boolean = false)

    /** All at once: Glance waits about 0.2 s in each, which would add up to minutes. */
    private fun compose(context: Context, cases: List<Case>): List<RemoteViews> = runBlocking {
        cases.mapIndexed { i, case ->
            // A single one has the longest name, which fills the widget's width.
            val shown = if (case.count == 1) listOf(LONGEST) else (0 until case.count).toList()
            val items = shown.map { n -> WidgetItem(ITEMS[n].first, name = NAMES[n]) }
            WidgetConfigStore.save(app, FIRST_ID - i, WidgetConfig(null, items, case.content, case.transparent))
            async { HassTilesWidget().compose(context, AppWidgetId(FIRST_ID - i), size = case.size) }
        }.awaitAll()
    }

    private fun layOut(context: Context, case: Case, views: RemoteViews): View = AppWidgetHostView(context).also { host ->
        host.addView(views.apply(context, host))
        val (w, h) = (case.size.width.value * density).toInt() to (case.size.height.value * density).toInt()
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, w, h)
    }

    /** Adds to [found] the texts in [view] that are cut off by their own height, or by one of the views [around] them. */
    private fun check(view: View, around: List<View>, found: MutableList<String>) {
        if (view.visibility != View.VISIBLE) return
        if (view is TextView && view.text.isNotEmpty()) {
            val text = view.layout
            if (text.height > view.height - view.paddingTop - view.paddingBottom + 1) found += "'${view.text}' is ${text.height}px high in ${view.height}px"
            // The corners of its last line, down to the baseline, in the coordinates of each view around it.
            val last = text.lineCount - 1
            var left = view.paddingLeft + text.getLineLeft(last)
            var right = view.paddingLeft + text.getLineRight(last)
            var bottom = (view.paddingTop + text.getLineBaseline(last)).toFloat()
            var inner: View = view
            for (outer in around.asReversed()) {
                left += inner.left; right += inner.left; bottom += inner.top
                if (bottom > outer.height + 1) found += "'${view.text}' ends below the view around it"
                if (outer.cutsCorner(left, bottom) || outer.cutsCorner(outer.width - right, bottom)) found += "'${view.text}' is cut off by a rounded corner"
                inner = outer
            }
        }
        // Rows of a list may be scrolled partly out of it.
        val views = if (view is ListView) emptyList() else around + view
        if (view is ViewGroup) for (i in 0 until view.childCount) check(view.getChildAt(i), views, found)
    }

    /** Whether the rounded corner of this view covers the point [x] from its side and [y] from its top. */
    private fun View.cutsCorner(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !clipToOutline) return false
        val radius = Outline().also { outlineProvider?.getOutline(this, it) }.radius
        val up = radius - (height - y)
        val side = radius - x
        return up > 0 && side > 0 && sqrt(up * up + side * side) > radius + 1
    }

    private fun View.children(): List<View> = (this as? ViewGroup)?.let { g -> List(g.childCount) { g.getChildAt(it) } }.orEmpty()

    private fun View.list(): ListView? = this as? ListView ?: children().firstNotNullOfOrNull { it.list() }

    private fun View.count(matches: (View) -> Boolean): Int = (if (matches(this)) 1 else 0) + children().sumOf { it.count(matches) }

    private companion object {
        // Below -1: ids of no widget on the home screen, which Glance composes without a launcher.
        const val FIRST_ID = -100

        /** Of the lights, whose icons need the most room, the one with the longest name. */
        const val LONGEST = 4

        /** In dp: one cell to 4x3 upright, and the low ones of a phone on its side. */
        val SIZES = listOf(
            57 to 455, 82 to 65, 82 to 411, 127 to 51, 115 to 204, 115 to 440, 180 to 200, 266 to 45, 373 to 102, 373 to 200, 373 to 310, 560 to 110,
        ).map { (width, height) -> DpSize(width.dp, height.dp) }

        val ITEMS = listOf(
            "sensor.a" to "21.4 °C", "light.b" to "on", "lock.c" to "locked", "cover.d" to "open", "light.e" to "off", "fan.f" to "on",
            "switch.g" to "off", "sensor.h" to "1013 hPa", "light.i" to "on", "light.j" to "off", "light.k" to "on", "switch.l" to "off",
        )
        val NAMES = listOf(
            "Temperature", "Living room", "Front door", "Garage door", "Children's bedroom", "Fan",
            "Coffee maker", "Pressure", "Kitchen table light", "Hall", "Terrace", "Pump",
        )
    }
}
