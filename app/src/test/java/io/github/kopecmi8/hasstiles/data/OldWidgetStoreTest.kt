package io.github.kopecmi8.hasstiles.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's own store, opened on a file an older version left: that [OldWidgetsMigration] really runs. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OldWidgetStoreTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `widgets saved by an older version are updated when the app first reads them`() = runBlocking {
        notOpenedYet()
        val job = Job()
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { app.preferencesDataStoreFile(WIDGET_STORE) }
            .edit { it[WidgetConfigStore.key(1)] = OLD }
        job.cancelAndJoin()

        val group = WidgetConfigStore.get(app, 1).items.single()

        assertEquals("hasstiles_group.a", group.entityId)
        assertEquals(GroupTile(showReadings = false, showLights = false), group.groupTile)
        assertEquals(mapOf("switch.b" to MemberSettings(groupSwitch = true)), group.memberSettings)
    }

    /** The store is opened once for a process, which another test may have done, on that test's files. */
    private fun notOpenedYet() {
        val delegate = Class.forName("io.github.kopecmi8.hasstiles.data.WidgetConfigKt")
            .getDeclaredField("widgetStore\$delegate").apply { isAccessible = true }.get(null)!!
        delegate.javaClass.getDeclaredField("INSTANCE").apply { isAccessible = true }.set(delegate, null)
    }

    private companion object {
        const val OLD = """{"items":[{"entityId":"hasstiles_room.a","members":["switch.b"],"memberSettings":{"switch.b":{"roomSwitch":true}},""" +
            """"roomTile":{"temperature":"none","humidity":"none","showLights":false}}]}"""
    }
}
