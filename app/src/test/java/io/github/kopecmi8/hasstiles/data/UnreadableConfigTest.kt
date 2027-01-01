package io.github.kopecmi8.hasstiles.data

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.ha.Area
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A widget whose saved settings this version can't read, or only in part. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UnreadableConfigTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val key = WidgetConfigStore.key(WIDGET)
    private val keptKey = stringPreferencesKey("unreadable_widget_$WIDGET")

    private fun saved(raw: String) = runBlocking { app.widgetStore.edit { it[key] = raw } }
    private fun raw() = runBlocking { app.widgetStore.data.first()[key] }
    private fun kept() = runBlocking { app.widgetStore.data.first()[keptKey] }
    private fun config() = runBlocking { WidgetConfigStore.get(app, WIDGET) }

    @After
    fun tearDown() = runBlocking { WidgetConfigStore.delete(app, intArrayOf(WIDGET)) }

    @Test
    fun `what can be read is, without the rest`() {
        saved(PARTLY)
        assertEquals(WidgetConfig(items = listOf(WidgetItem("light.a"), WidgetItem("light.c")), titleHidden = true), config())
    }

    @Test
    fun `saving over what can't be read keeps a copy of it`() {
        listOf(PARTLY, "{").forEach { broken ->
            saved(broken)
            val base = config()
            runBlocking { WidgetConfigStore.saveEdits(app, WIDGET, base, base.copy(title = "Hall")) }
            assertEquals(base.copy(title = "Hall"), config())
            assertEquals(broken, kept())
        }
        // One that reads well isn't copied over it.
        runBlocking { WidgetConfigStore.saveEdits(app, WIDGET, config(), config().copy(title = "Room")) }
        assertEquals("{", kept())

        runBlocking { WidgetConfigStore.delete(app, intArrayOf(WIDGET)) }
        assertEquals(null, kept())
    }

    @Test
    fun `an item's edits leave a widget without that item as it is`() {
        saved("{")
        val group = WidgetItem.group("Kitchen", null, listOf("light.a"))
        runBlocking { WidgetConfigStore.saveItemEdits(app, WIDGET, group, group.copy(name = "Hall")) }
        assertEquals("{", raw())
    }

    @Test
    fun `new area icons don't rewrite a widget that can't be read whole`() {
        val group = WidgetItem.group("Kitchen", "mdi:fridge", listOf("light.a")).copy(areaId = "kitchen", areaIcon = "mdi:fridge", iconFromArea = true)
        val whole = WidgetConfigStore.encode(WidgetConfig(items = listOf(group)))
        val areas = listOf(Area("kitchen", "Kitchen", "mdi:stove"))
        val broken = whole.replace("\"items\":[", "\"items\":[{\"entityId\":[\"light.b\"]},")
        saved(broken)
        assertEquals(false, runBlocking { WidgetConfigStore.updateAreas(app, areas) })
        assertEquals(broken, raw())
        saved(whole)
        assertEquals(true, runBlocking { WidgetConfigStore.updateAreas(app, areas) })
    }

    private companion object {
        const val WIDGET = 4712

        /** The title and the second item have another shape than this version knows. */
        const val PARTLY =
            """{"title":{"text":"A"},"items":[{"entityId":"light.a"},{"entityId":["light.b"]},{"entityId":"light.c"}],"titleHidden":true}"""
    }
}
