package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import java.io.File
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** "Report a problem" opens the form on GitHub with what the app knows filled in. */
@RunWith(AndroidJUnit4::class)
class ProblemReportTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        LiveStatusHolder.haVersion = null
    }

    @Test
    fun `the link fills in the versions and the phone`() {
        assertEquals(
            "https://github.com/kopecmi8/hass-tiles/issues/new?template=bug_report.yml" +
                "&app-version=0.9.1&ha-version=2026.12.3&android-version=16&phone=Google%20Pixel%209",
            problemReportUrl("0.9.1", "2026.12.3", "16", "Google Pixel 9").toString(),
        )
    }

    @Test
    fun `what isn't known is left for the person to fill in`() {
        val url = problemReportUrl("0.9.1", null, "16", "")
        assertEquals(setOf("template", "app-version", "android-version"), url.queryParameterNames)
    }

    @Test
    fun `the form has every field the link fills in`() {
        val form = File("../.github/ISSUE_TEMPLATE/bug_report.yml").readText()
        val fields = problemReportUrl("0.9.1", "2026.12.3", "16", "Pixel").queryParameterNames - "template"
        fields.forEach { assertTrue(it, Regex("(?m)^ +id: $it$").containsMatchIn(form)) }
    }

    @Test
    fun `the maker isn't said twice`() {
        assertEquals("Samsung SM-S921B", phoneName("samsung", "SM-S921B"))
        assertEquals("HTC One", phoneName("HTC", "HTC One"))
    }

    @Test
    fun `a tap opens the form with Home Assistant's version`() {
        LiveStatusHolder.haVersion = "2026.12.3"
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent { HassTilesTheme { AboutCard() } }
        compose.onNodeWithText(app.getString(R.string.settings_report)).performClick()

        val opened = shadowOf(controller.get()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("2026.12.3", opened.data?.getQueryParameter("ha-version"))
        // Only a browser opens just any page, so the GitHub app doesn't get it.
        assertEquals("https", opened.selector?.data?.scheme)
        assertEquals(null, opened.selector?.data?.host?.ifEmpty { null })
        controller.pause().stop().destroy()
    }

    @Test
    fun `without a live connection it asks Home Assistant for its version`() = withServer(MockResponse.Builder().body("""{"version":"2026.12.4"}""").build()) {
        assertEquals("2026.12.4", reported()?.getQueryParameter("ha-version"))
    }

    @Test
    fun `without an answer the form opens all the same`() = withServer(MockResponse.Builder().code(500).build()) {
        val url = reported()
        assertEquals("bug_report.yml", url?.getQueryParameter("template"))
        assertEquals(null, url?.getQueryParameter("ha-version"))
    }

    @Test
    fun `another address forgets the version of the last one`() = withServer {
        LiveStatusHolder.haVersion = "2026.12.3"
        val saved = runBlocking { Settings.server(app) }
        runBlocking { Settings.saveServer(app, saved) }
        assertEquals("2026.12.3", LiveStatusHolder.haVersion)
        runBlocking { Settings.saveServer(app, saved.copy(remoteUrl = "https://other.example.com")) }
        assertEquals(null, LiveStatusHolder.haVersion)
    }

    private fun reported(): Uri? {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        runBlocking { reportProblem(activity, "0.9.1") }
        return shadowOf(activity).nextStartedActivity?.data
    }

    private fun withServer(answer: MockResponse = MockResponse(), test: () -> Unit) {
        FakeAndroidKeyStore.install()
        HaEndpoint.init(app)
        HaEndpoint.invalidate()
        MockWebServer().use { server ->
            // To every request: the app looks first whether the address answers at all.
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = answer
            }
            server.start()
            val url = server.url("/").toString().trimEnd('/')
            runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "", remoteUrl = url, token = "report-token")) }
            LiveStatusHolder.haVersion = null
            test()
        }
        HaEndpoint.invalidate()
    }
}
