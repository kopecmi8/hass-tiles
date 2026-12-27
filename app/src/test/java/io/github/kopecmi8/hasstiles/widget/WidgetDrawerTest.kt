package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** Widgets are drawn without a background job, which Android stops once the app has used up its time for them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi")
class WidgetDrawerTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val id = ++lastId
    private val manager = shadowOf(AppWidgetManager.getInstance(app))

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        // Jobs are only enqueued here, as when Android doesn't let them run.
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        lights(on = 3)
        manager.addBoundWidget(
            id,
            AppWidgetProviderInfo().apply {
                provider = ComponentName(app, HassTilesWidgetReceiver::class.java)
                initialLayout = androidx.glance.appwidget.R.layout.glance_default_loading_layout
            },
        )
        runBlocking { WidgetConfigStore.save(app, id, WidgetConfig(items = listOf(WidgetItem.group("Lights", null, LIGHTS)))) }
    }

    @After
    fun tearDown() = runBlocking { WidgetDrawer.forget(id) }

    @Test
    fun `a light switched off in a group shows on its tile with no job to draw it`() {
        WidgetDrawer.drawSoon(app, id)
        waitForText(on(3))

        // As the group's sheet does: only the states change.
        lights(on = 2)
        waitForText(on(2))

        val glance = WorkManager.getInstance(app).getWorkInfos(WorkQuery.fromStates(WorkInfo.State.entries)).get()
            .filter { info -> info.tags.any { "SessionWorker" in it } }
        assertEquals(emptyList<WorkInfo>(), glance)
    }

    @Test
    fun `a widget drawn again with other items shows just those`() {
        WidgetDrawer.drawSoon(app, id)
        waitForText(on(3))

        runBlocking { WidgetConfigStore.save(app, id, WidgetConfig("Home", LIGHTS.map(::WidgetItem))) }
        WidgetDrawer.drawSoon(app, id)
        waitForText("Home")
        assertTrue("${texts()}", "Lights" !in texts())

        runBlocking { WidgetConfigStore.save(app, id, WidgetConfig(items = listOf(WidgetItem.group("Lights", null, LIGHTS)))) }
        WidgetDrawer.drawSoon(app, id)
        waitForText(on(3))
        assertTrue("${texts()}", "Home" !in texts())
    }

    @Test
    fun `whoever asked for a drawing may go, and it is still drawn`() {
        val asking = CoroutineScope(Dispatchers.Default).launch { WidgetDrawer.draw(app, id) }
        Thread.sleep(100)
        asking.cancel()
        waitForText(on(3))
    }

    @Test
    fun `a widget whose session ended is drawn again`() {
        WidgetDrawer.drawSoon(app, id)
        waitForText(on(3))
        runBlocking { WidgetDrawer.forget(id) }

        lights(on = 1)
        WidgetDrawer.drawSoon(app, id)
        waitForText(on(1))
    }

    @Test
    fun `another layout is told apart from the one on the screen`() {
        // The launcher only fills in the views it has when it gets a layout by the same ID, and the
        // background, say, stays. Glance keeps which it has used, also between sessions.
        val ids = listOf(false, true).map { transparent ->
            runBlocking {
                WidgetDrawer.forget(id)
                WidgetConfigStore.save(app, id, WidgetConfig(items = LIGHTS.map(::WidgetItem), transparentBackground = transparent))
            }
            val drawn = WidgetDrawer.drawSoon(app, id)
            waitFor("drawn") { !drawn.isActive }
            manager.getViewFor(id).sourceLayoutResId
        }
        assertNotEquals(ids[0], ids[1])
    }

    private fun on(count: Int) = app.resources.getQuantityString(R.plurals.group_lights_on, count, count)

    private fun lights(on: Int) =
        StateRepository.upsertAll(LIGHTS.mapIndexed { i, light -> EntityState(light, if (i < on) "on" else "off") })

    private fun waitForText(text: String) = waitFor("$text in the widget") { text in texts() }

    /** The drawing runs on the main thread, so that one has to be free meanwhile. */
    private fun waitFor(what: String, met: () -> Boolean) {
        val until = System.nanoTime() + 10_000_000_000
        while (!met() && System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
        assertTrue("Not $what: ${texts()}", met())
    }

    private fun texts() = (manager.getViewFor(id) as View?)?.all().orEmpty().filterIsInstance<TextView>().map { it.text.toString() }

    private fun View.all(): List<View> =
        listOf(this) + (this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } }.orEmpty()

    private companion object {

        /** Each test has its own: Glance keeps a widget's layouts in a store that doesn't outlive a test. */
        var lastId = 100
        val LIGHTS = listOf("light.a", "light.b", "light.c")
    }
}
