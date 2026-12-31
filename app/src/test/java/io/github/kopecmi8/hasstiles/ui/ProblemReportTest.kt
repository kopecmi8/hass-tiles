package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import java.io.File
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
        controller.pause().stop().destroy()
    }
}
