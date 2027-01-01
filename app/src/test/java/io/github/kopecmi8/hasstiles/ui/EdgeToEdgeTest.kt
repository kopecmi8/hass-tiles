package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The screens keep clear of the system bars, the camera's cutout and the keyboard, which Android 15
 * and later draw over them. Robolectric has none of those, so the tests say how much each takes, as
 * Android would. A density-independent pixel is one pixel here.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = PORTRAIT)
class EdgeToEdgeTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<out Activity>? = null

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        MdiIcons.ensureLoaded(app)
        // The settings outlive a test: without this, one could find the server another one saved.
        runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "", token = "")) }
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        (1..20).forEach { StateRepository.remove("light.lamp_$it") }
    }

    @Test
    fun `the app's server form can be scrolled to its end above the keyboard`() {
        start(Intent(app, MainActivity::class.java), MainActivity::class.java)
        shown { compose.onNodeWithText(string(R.string.paste_token)) }

        cover(content(), KEYBOARD_UP)

        val last = compose.onNodeWithText(string(R.string.settings_source))
        last.performScrollTo()
        assertAboveKeyboard(last)
    }

    @Test
    fun `a widget's server form can be scrolled to its end above the keyboard`() {
        start(configure(), ConfigureActivity::class.java)
        shown { compose.onNodeWithText(string(R.string.paste_token)) }

        cover(content(), KEYBOARD_UP)

        val last = compose.onNodeWithText(string(R.string.paste_token))
        last.performScrollTo()
        assertAboveKeyboard(last)
    }

    @Test
    fun `a widget's list ends right at the keyboard, with no gap for the navigation bar under it`() {
        runBlocking {
            Settings.saveServer(app, ServerSettings(homeUrl = "http://127.0.0.1:9", token = "test-token"))
            WidgetConfigStore.save(app, WIDGET, WidgetConfig(items = listOf(WidgetItem("light.lamp", name = "Lamp"))))
        }
        start(configure(), ConfigureActivity::class.java)
        shown { compose.onNode(hasSetTextAction() and hasText(string(R.string.configure_widget_title))) }

        cover(content(), KEYBOARD_UP)

        assertEquals(HEIGHT - KEYBOARD, compose.onNode(hasScrollToIndexAction()).bounds().bottom, 1f)
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun `the icon picker keeps clear of the camera and the navigation bar at the sides`() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme { IconPickerDialog(null, "lamp", emptyList(), onDismiss = {}, onPick = {}) }
            }
        }
        shown { compose.onNodeWithContentDescription(string(R.string.back)) }

        cover(
            ShadowDialog.getLatestDialog().window!!.decorView.findViewById(android.R.id.content),
            mapOf(
                WindowInsets.Type.statusBars() to Insets.of(0, STATUS_BAR, 0, 0),
                WindowInsets.Type.displayCutout() to Insets.of(CAMERA, 0, 0, 0),
                WindowInsets.Type.navigationBars() to Insets.of(0, 0, NAVIGATION_BAR, 0),
            ),
        )

        assertTrue(compose.onNodeWithContentDescription(string(R.string.back)).bounds().left >= CAMERA)
        assertTrue(compose.onNodeWithText(string(R.string.icon_select)).bounds().right <= 914 - NAVIGATION_BAR)
    }

    @Test
    fun `an entity's sheet ends above the navigation bar`() {
        start(EntityControlActivity.intent(app, WidgetItem("light.lamp", name = "Lamp")), EntityControlActivity::class.java)
        shown { compose.onNodeWithText("Lamp") }
        val before = compose.onNodeWithText("Lamp").bounds().top

        cover(
            ShadowDialog.getLatestDialog().window!!.decorView.findViewById(android.R.id.content),
            mapOf(WindowInsets.Type.navigationBars() to Insets.of(0, 0, 0, NAVIGATION_BAR)),
        )

        // The sheet grows by the bar, so all in it moves up by as much.
        assertEquals(before - NAVIGATION_BAR, compose.onNodeWithText("Lamp").bounds().top, 1f)
    }

    @Test
    fun `a group's sheet follows the finger at any height, also when about as tall as the screen`() {
        (5..12).forEach { rows ->
            openGroup(rows)
            val name = compose.onNodeWithText("Hall")
            val top = name.bounds().top

            name.performTouchInput {
                down(center)
                moveBy(Offset(0f, viewConfiguration.touchSlop + 1))
            }
            // Down by more than the status bar's height, and back up.
            val down = List(TALL_STATUS_BAR / 4 + 2) { 4f }
            var expected = name.bounds().top
            (down + down.drop(1).map { -it }).forEach { step ->
                name.performTouchInput { moveBy(Offset(0f, step)) }
                expected += step
                assertEquals("with $rows rows", expected, name.bounds().top, 1.5f)
            }
            name.performTouchInput { up() }
            compose.waitForIdle()

            assertEquals("with $rows rows", top, name.bounds().top, 1.5f)
            controller?.pause()?.stop()?.destroy()
            controller = null
        }
    }

    @Test
    fun `a long group scrolls under its name to the last row, which ends above the navigation bar`() {
        openGroup(rows = 20)
        val top = compose.onNodeWithText("Hall").bounds().top
        assertTrue("the name is at $top", top >= TALL_STATUS_BAR)

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Lamp 20"))
        compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()

        assertEquals(top, compose.onNodeWithText("Hall").bounds().top, 1f)
        // The list goes on under the bar, its last row doesn't.
        assertEquals(HEIGHT, compose.onNode(hasScrollToIndexAction()).bounds().bottom, 1f)
        val last = compose.onNodeWithText("Lamp 20").bounds().bottom
        assertTrue("the last row ends at $last", last <= HEIGHT - NAVIGATION_BAR)
    }

    @Test
    fun `a long group in a window of its own stays below the window's title bar`() {
        openGroup(rows = 20, top = WindowInsets.Type.captionBar())
        val top = compose.onNodeWithText("Hall").bounds().top
        assertTrue("the name is at $top", top >= TALL_STATUS_BAR)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Letters as wide as on a phone.
    fun `a main entity's long text leaves room for the rows, also in a large font`() {
        StateRepository.upsertAll(listOf(EntityState("input_text.note", "A long note. ".repeat(20).take(255), buildJsonObject {})))
        RuntimeEnvironment.setFontScale(2f)
        try {
            openGroup(rows = 20, tile = GroupTile(main = "input_text.note"))
            val list = compose.onNode(hasScrollToIndexAction()).bounds()
            assertTrue("the rows start at ${list.top}", list.top < HEIGHT / 2)
        } finally {
            StateRepository.remove("input_text.note")
        }
    }

    /** Opens a group with that many [rows] under a phone's tall status bar, or what else is at the [top]. */
    private fun openGroup(rows: Int, top: Int = WindowInsets.Type.statusBars(), tile: GroupTile? = null) {
        val members = (1..rows).map { "light.lamp_$it" }
        StateRepository.upsertAll(
            members.mapIndexed { i, id -> EntityState(id, "on", buildJsonObject { put("friendly_name", JsonPrimitive("Lamp ${i + 1}")) }) },
        )
        val group = WidgetItem("${WidgetItem.GROUP_PREFIX}hall", name = "Hall", members = members, groupTile = tile)
        // On the home screen: the sheet takes the group's settings from there.
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(WIDGET, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, WIDGET, WidgetConfig(items = listOf(group))) }
        start(GroupControlActivity.intent(app, group), GroupControlActivity::class.java)
        shown { compose.onNodeWithText("Lamp 1") }
        cover(
            ShadowDialog.getLatestDialog().window!!.decorView.findViewById(android.R.id.content),
            mapOf(
                top to Insets.of(0, TALL_STATUS_BAR, 0, 0),
                WindowInsets.Type.navigationBars() to Insets.of(0, 0, 0, NAVIGATION_BAR),
            ),
        )
    }

    private fun configure() = Intent(app, ConfigureActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, WIDGET)

    private fun <T : Activity> start(intent: Intent, activity: Class<T>) {
        controller = Robolectric.buildActivity(activity, intent).setup()
    }

    private fun content(): View = controller!!.get().findViewById(android.R.id.content)

    private fun shown(node: () -> SemanticsNodeInteraction) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        runCatching { node().fetchSemanticsNode() }.isSuccess
    }

    /** Tells the window of [view] what the system draws over it. */
    private fun cover(view: View, covered: Map<Int, Insets>) {
        compose.runOnIdle {
            val insets = WindowInsets.Builder()
            covered.forEach { (type, size) -> insets.setInsets(type, size).setVisible(type, true) }
            view.dispatchApplyWindowInsets(insets.build())
        }
        compose.waitForIdle()
    }

    private fun assertAboveKeyboard(node: SemanticsNodeInteraction) {
        val bottom = node.bounds().bottom
        assertTrue("ends at $bottom, the keyboard starts at ${HEIGHT - KEYBOARD}", bottom <= HEIGHT - KEYBOARD)
    }

    /** Where the node is, also under what covers it: not cut to what is in view. */
    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().let { node ->
        Rect(node.positionInRoot, Size(node.size.width.toFloat(), node.size.height.toFloat()))
    }

    private fun string(id: Int) = app.getString(id)

    private companion object {
        const val WIDGET = 101
        const val STATUS_BAR = 24
        const val NAVIGATION_BAR = 48

        /** Of a phone with a camera in it; taller than a row, so some number of rows is just too much. */
        const val TALL_STATUS_BAR = 76
        const val CAMERA = 40
        const val KEYBOARD = 330
        const val HEIGHT = 740f

        /** The keyboard's height counts from the window's bottom edge, the navigation bar included. */
        val KEYBOARD_UP = mapOf(
            WindowInsets.Type.statusBars() to Insets.of(0, STATUS_BAR, 0, 0),
            WindowInsets.Type.navigationBars() to Insets.of(0, 0, 0, NAVIGATION_BAR),
            WindowInsets.Type.ime() to Insets.of(0, 0, 0, KEYBOARD),
        )
    }
}

private const val PORTRAIT = "w360dp-h740dp"
