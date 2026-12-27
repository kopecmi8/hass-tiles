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
    private val manager = shadowOf(AppWidgetManager.getInstance(app))

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        // Jobs are only enqueued here, as when Android doesn't let them run.
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        lights(on = 3)
        manager.addBoundWidget(
            ID,
            AppWidgetProviderInfo().apply {
                provider = ComponentName(app, HassTilesWidgetReceiver::class.java)
                initialLayout = androidx.glance.appwidget.R.layout.glance_default_loading_layout
            },
        )
        runBlocking { WidgetConfigStore.save(app, ID, WidgetConfig(items = listOf(WidgetItem.group("Lights", null, LIGHTS)))) }
    }

    @After
    fun tearDown() = WidgetUpdater.forget(ID)

    @Test
    fun `a light switched off in a group shows on its tile with no job to draw it`() {
        WidgetDrawer.drawSoon(app, ID)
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
        WidgetDrawer.drawSoon(app, ID)
        waitForText(on(3))

        runBlocking { WidgetConfigStore.save(app, ID, WidgetConfig("Home", LIGHTS.map(::WidgetItem))) }
        WidgetDrawer.drawSoon(app, ID)
        waitForText("Home")
        assertTrue("${texts()}", "Lights" !in texts())

        runBlocking { WidgetConfigStore.save(app, ID, WidgetConfig(items = listOf(WidgetItem.group("Lights", null, LIGHTS)))) }
        WidgetDrawer.drawSoon(app, ID)
        waitForText(on(3))
        assertTrue("${texts()}", "Home" !in texts())
    }

    @Test
    fun `whoever asked for a drawing may go, and it is still drawn`() {
        val asking = CoroutineScope(Dispatchers.Default).launch { WidgetDrawer.draw(app, ID) }
        while (!asking.isActive) Thread.sleep(1)
        Thread.sleep(50)
        asking.cancel()
        waitForText(on(3))
    }

    @Test
    fun `one drawn meanwhile isn't drawn again`() {
        val drawing = CoroutineScope(Dispatchers.Default).launch { WidgetDrawer.draw(app, ID) { false } }
        while (drawing.isActive) Thread.sleep(5)
        assertEquals(emptyList<String>(), texts())
    }

    private fun on(count: Int) = app.resources.getQuantityString(R.plurals.group_lights_on, count, count)

    private fun lights(on: Int) =
        StateRepository.upsertAll(LIGHTS.mapIndexed { i, light -> EntityState(light, if (i < on) "on" else "off") })

    /** The drawing runs on the main thread, so that one has to be free meanwhile. */
    private fun waitForText(text: String) {
        val until = System.nanoTime() + 10_000_000_000
        while (text !in texts() && System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
        assertTrue("$text not in ${texts()}", text in texts())
    }

    private fun texts() = (manager.getViewFor(ID) as View?)?.all().orEmpty().filterIsInstance<TextView>().map { it.text.toString() }

    private fun View.all(): List<View> =
        listOf(this) + (this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } }.orEmpty()

    private companion object {
        const val ID = 43
        val LIGHTS = listOf("light.a", "light.b", "light.c")
    }
}
