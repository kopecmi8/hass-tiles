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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch

/** Signing in from the server form, up to the browser and from its answer on. */
@RunWith(AndroidJUnit4::class)
class SignInTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ha = FakeLogin()
    private lateinit var controller: ActivityController<FormActivity>
    private var saved: ServerSettings? = null
    private var saves = 0

    /** Shows the form again by itself when it is recreated. */
    class FormActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { if (ready) content() }
        }

        companion object {
            var content: @Composable () -> Unit = {}

            /** Off while the settings load, as in the app. */
            var ready by mutableStateOf(true)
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
        FormActivity.ready = true
        ha.close()
    }

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun shows(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** Taps the button and returns the intent that opens the login page. */
    private fun signIn(existing: ServerSettings, away: String? = null): Intent {
        FormActivity.content = {
            HassTilesTheme {
                ServerForm(existing, onSaved = { server, _ -> saved = server; saves++ }, Modifier.verticalScroll(rememberScrollState()))
            }
        }
        controller = Robolectric.buildActivity(FormActivity::class.java).setup()
        away?.let { compose.onNodeWithText(app.getString(R.string.server_remote_url)).performTextInput(it) }
        compose.onNodeWithText(app.getString(R.string.sign_in)).performScrollTo().performClick()
        // The address isn't known to be home's, so nothing opens before the answer.
        await { shows(app.getString(R.string.home_consent_title)) }
        assertNull(shadowOf(controller.get()).nextStartedActivity)
        compose.onNodeWithText(app.getString(R.string.home_consent_ok)).performClick()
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

    @Test
    fun `a form recreated while the token is being created goes on with it`() {
        val opened = signIn(home())
        ha.holdToken = CountDownLatch(1)
        opened.answer()
        await { ha.created.isNotEmpty() }
        controller.recreate()
        ha.holdToken!!.countDown()
        await { saved != null }
        assertEquals(ha.token, saved!!.token)
        assertEquals(1, ha.created.size)
        assertTrue(ha.deleted.isEmpty())
    }

    @Test
    fun `an answer that waits for the recreated form is used once`() {
        val opened = signIn(home())
        FormActivity.ready = false
        controller.recreate()
        opened.answer()
        FormActivity.ready = true
        await { saved != null }
        Thread.sleep(300)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, saves)
        assertTrue(ha.deleted.isEmpty())
    }

    @Test
    fun `a recreated form with another address doesn't get the token`() {
        val opened = signIn(home())
        ha.holdToken = CountDownLatch(1)
        opened.answer()
        await { ha.created.isNotEmpty() }
        compose.onNodeWithText(app.getString(R.string.server_remote_url)).performScrollTo().performTextInput("https://elsewhere.example")
        controller.recreate()
        ha.holdToken!!.countDown()
        await { ha.deleted.isNotEmpty() && shows(app.getString(R.string.sign_in_cancelled)) }
        assertEquals(listOf(ha.token to "token-id"), ha.deleted)
        assertNull(saved)
    }

    @Test
    fun `the question about an address stays when the form is recreated`() {
        val question = app.getString(R.string.address_doubtful_save)
        // Home works, the away address doesn't.
        signIn(home(), away = "http://127.0.0.1:1").answer()
        await { shows(question) }
        controller.recreate()
        await { shows(question) }
        assertTrue(ha.deleted.isEmpty())
        compose.onNodeWithText(question).performClick()
        await { saved != null }
        assertEquals(ha.token, saved!!.token)
        assertEquals(1, ha.created.size)
    }

    @Test
    fun `leaving the form deletes a created token that wasn't saved`() {
        signIn(home(), away = "http://127.0.0.1:1").answer()
        await { shows(app.getString(R.string.address_doubtful_save)) }
        controller.pause().stop().destroy()
        await { ha.deleted.isNotEmpty() }
        assertEquals(listOf(ha.token to "token-id"), ha.deleted)
        assertNull(saved)
        controller = Robolectric.buildActivity(FormActivity::class.java).setup()
    }

    @Test
    fun `leaving the form while the away address is tested saves nothing`() {
        // Takes the connection and never answers.
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { silent ->
            // Saved before, so nothing is asked about it.
            signIn(home().copy(remoteUrl = "http://127.0.0.1:${silent.localPort}")).answer()
            await { ha.checks.get() > 0 }
            Thread.sleep(300)
            controller.pause().stop().destroy()
            await { ha.deleted.isNotEmpty() }
        }
        // Closed by now, so the test of the away address ends, too.
        Thread.sleep(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ha.token to "token-id"), ha.deleted)
        assertEquals(0, saves)
        controller = Robolectric.buildActivity(FormActivity::class.java).setup()
    }

    private fun waitingForBrowser(state: String): ActivityController<SignInActivity> = Robolectric.buildActivity(
        SignInActivity::class.java,
        SignInActivity.Contract().createIntent(app, "https://ha.example/auth/authorize?state=$state"),
    ).setup()

    @Test
    fun `only leaving for the browser and coming back counts as closing it`() {
        controller = Robolectric.buildActivity(FormActivity::class.java).setup()
        val waiting = waitingForBrowser("mine")
        waiting.pause().resume()
        assertFalse(waiting.get().isFinishing)
        waiting.pause().stop().start().resume()
        assertTrue(waiting.get().isFinishing)
    }

    @Test
    fun `an answer with another state leaves the waiting login alone`() {
        controller = Robolectric.buildActivity(FormActivity::class.java).setup()
        val waiting = waitingForBrowser("mine")
        while (shadowOf(waiting.get()).nextStartedActivity != null) Unit
        assertTrue(SignInActivity.deliver("app://auth-callback?code=abc&state=other"))
        assertTrue(SignInActivity.deliver("app:opaque"))
        assertNull(shadowOf(waiting.get()).nextStartedActivity)
        assertTrue(SignInActivity.deliver("app://auth-callback?code=abc&state=mine"))
        assertEquals("app://auth-callback?code=abc&state=mine", shadowOf(waiting.get()).nextStartedActivity.getStringExtra("returned"))
    }
}
