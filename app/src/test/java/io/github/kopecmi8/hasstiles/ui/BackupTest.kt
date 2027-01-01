package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetBackup
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Saving a backup of all widgets from the app's first screen. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "cs-w411dp-h891dp-xxhdpi")
class BackupTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val uri = Uri.parse("content://files/new.json")

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        MdiIcons.ensureLoaded(app)
        runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "", remoteUrl = "https://ha.example.com", token = "secret-token")) }
    }

    @After
    fun tearDown() = runBlocking {
        WidgetConfigStore.delete(app, intArrayOf(WIDGET))
        Settings.saveServer(app, ServerSettings(homeUrl = "", token = ""))
    }

    @Test
    fun `without widgets there is nothing to save, and no card for it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText(app.getString(R.string.settings_about)).assertExists()
            compose.onNodeWithText(app.getString(R.string.backup_save)).assertDoesNotExist()
        }
    }

    @Test
    fun `all widgets are saved to the picked file, without the login`() {
        val file = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, file)

        saveBackup(R.string.backup_saved)

        val text = file.toString("UTF-8")
        assertEquals(WidgetBackup.Content.Widgets(listOf(CONFIG)), WidgetBackup.read(text))
        assertFalse("secret-token" in text || "example.com" in text)
    }

    @Test
    fun `a backup that can't be written says so`() {
        shadowOf(app.contentResolver).registerOutputStreamSupplier(uri) { throw IllegalStateException(IOException("full")) }
        saveBackup(R.string.backup_not_saved)
    }

    private fun saveBackup(said: Int) {
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(WIDGET, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, WIDGET, CONFIG) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val button = compose.onNodeWithText(app.getString(R.string.backup_save))
            compose.waitUntil(10_000) { compose.onAllNodes(hasText(app.getString(R.string.backup_save))).fetchSemanticsNodes().isNotEmpty() }
            button.performScrollTo().performClick()
            compose.waitForIdle()
            scenario.onActivity {
                val asked = shadowOf(it).nextStartedActivityForResult
                assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.intent.action)
                shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
            }
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                compose.onAllNodes(hasText(app.getString(said))).fetchSemanticsNodes().isNotEmpty()
            }
            // It goes away by itself.
            compose.mainClock.advanceTimeBy(5_000)
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                compose.onAllNodes(hasText(app.getString(said))).fetchSemanticsNodes().isEmpty()
            }
        }
    }

    private companion object {
        const val WIDGET = 4801
        val CONFIG = WidgetConfig("Hall", listOf(WidgetItem("light.hall"), WidgetItem.group("Kitchen", null, listOf("light.a"))))
    }
}
