package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app says when something blocks just the live connection. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "cs-w411dp-h891dp-xxhdpi")
class LiveBlockedTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        MdiIcons.ensureLoaded(app)
        runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "", remoteUrl = "https://ha.example.com", token = "blocked")) }
    }

    @After
    fun tearDown() {
        LiveStatusHolder.status.value = LiveStatus.OFF
        runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "", token = "")) }
    }

    @Test
    fun `a blocked live connection is explained until it gets through`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val notice = compose.onNodeWithText(app.getString(R.string.live_blocked))
            LiveStatusHolder.status.value = LiveStatus.RECONNECTING
            compose.waitForIdle()
            notice.assertDoesNotExist()

            LiveStatusHolder.status.value = LiveStatus.BLOCKED
            compose.waitForIdle()
            notice.performScrollTo().assertIsDisplayed()

            LiveStatusHolder.status.value = LiveStatus.CONNECTED
            compose.waitForIdle()
            notice.assertDoesNotExist()
        }
    }
}
