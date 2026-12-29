package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.testing.FakeLogin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** Signing in from the server form, up to the browser and from its answer on. */
@RunWith(AndroidJUnit4::class)
class SignInTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ha = FakeLogin()
    private lateinit var controller: ActivityController<FormActivity>
    private var saved: ServerSettings? = null

    /** Shows the form again by itself when it is recreated. */
    class FormActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { content() }
        }

        companion object {
            var content: @Composable () -> Unit = {}
        }
    }

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ha.close()
    }

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun shows(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** Taps the button and returns the intent that opens the login page. */
    private fun signIn(existing: ServerSettings): Intent {
        FormActivity.content = {
            HassTilesTheme {
                ServerForm(existing, onSaved = { server, _ -> saved = server }, Modifier.verticalScroll(rememberScrollState()))
            }
        }
        controller = Robolectric.buildActivity(FormActivity::class.java).setup()
        compose.onNodeWithText(app.getString(R.string.sign_in)).performScrollTo().performClick()
        var opened: Intent? = null
        await {
            shadowOf(controller.get()).nextStartedActivity?.let { opened = it }
            opened != null
        }
        return opened!!
    }

    private fun Intent.page(): Uri = Uri.parse(getStringExtra("page"))

    private fun Intent.answer(state: String? = page().getQueryParameter("state")) {
        val returned = "${page().getQueryParameter("redirect_uri")}?code=abc&state=$state"
        shadowOf(controller.get()).receiveResult(this, Activity.RESULT_OK, Intent().putExtra("returned", returned))
    }

    private fun home(token: String = "", fromSignIn: Boolean = false) =
        ServerSettings(homeUrl = ha.url, token = token, tokenFromSignIn = fromSignIn)

    @Test
    fun `signing in saves the token Home Assistant created`() {
        val opened = signIn(home())
        assertEquals(ha.url, "${opened.page().scheme}://${opened.page().authority}")
        assertTrue("no token before the login", ha.created.isEmpty())
        opened.answer()
        await { saved != null }
        assertEquals(ha.token, saved!!.token)
        assertTrue(saved!!.tokenFromSignIn)
        assertTrue(ha.deleted.isEmpty())
    }

    @Test
    fun `signing in again deletes the token of the last sign-in`() {
        // Its id inside is "old-id".
        val old = "e30.eyJpc3MiOiJvbGQtaWQifQ.x"
        signIn(home(old, fromSignIn = true)).answer()
        await { saved != null && ha.deleted.isNotEmpty() }
        assertEquals(listOf(ha.token to "old-id"), ha.deleted)
    }

    @Test
    fun `a token pasted by hand stays in Home Assistant`() {
        signIn(home("e30.eyJpc3MiOiJvbGQtaWQifQ.x")).answer()
        await { saved != null }
        Thread.sleep(300)
        assertTrue(ha.deleted.isEmpty())
    }

    @Test
    fun `a created token that doesn't work isn't left behind`() {
        val opened = signIn(home())
        ha.rejectAll = true
        opened.answer()
        await { ha.deleted.isNotEmpty() }
        assertEquals(listOf(ha.token to "token-id"), ha.deleted)
        assertNull(saved)
    }

    @Test
    fun `closing the browser says so and changes nothing`() {
        val opened = signIn(home())
        shadowOf(controller.get()).receiveResult(opened, Activity.RESULT_CANCELED, null)
        await { shows(app.getString(R.string.sign_in_cancelled)) }
        assertNull(saved)
        assertTrue(ha.created.isEmpty())
    }

    @Test
    fun `an answer to another sign-in is refused`() {
        signIn(home()).answer(state = "other")
        await { shows(app.getString(R.string.sign_in_cancelled)) }
        assertFalse(ha.forms.any { it.first == "/auth/token" })
    }

    @Test
    fun `the answer comes back to a form recreated meanwhile`() {
        val opened = signIn(home())
        // As when the phone is turned while the browser is open.
        controller.recreate()
        opened.answer()
        await { saved != null }
        assertEquals(ha.token, saved!!.token)
    }
}
