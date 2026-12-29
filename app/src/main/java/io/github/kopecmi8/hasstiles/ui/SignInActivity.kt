package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContract
import androidx.browser.auth.AuthTabIntent
import androidx.core.net.toUri
import java.lang.ref.WeakReference

/**
 * Opens Home Assistant's login page in the browser and returns the address it came back with.
 *
 * Chrome hands that address over itself (Auth Tab). Other browsers open it like any link, which leads
 * to [SignInReturnActivity]. Either way this one, in the task of the screen that asked, gets it and
 * closes the browser's tab above it.
 */
class SignInActivity : ComponentActivity() {

    private var opened = false

    /** The browser has covered this activity since. */
    private var covered = false

    private val authTab = AuthTabIntent.registerActivityResultLauncher(this) { result ->
        // Closed or not supported: onResume decides, as the answer may yet come the other way.
        result.resultUri?.let { finishWith(it.toString()) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened = savedInstanceState?.getBoolean(KEY_OPENED) ?: false
        covered = opened
        waiting = WeakReference(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_OPENED, opened)
    }

    override fun onResume() {
        super.onResume()
        if (opened) {
            // Back from the browser without an answer: the user closed it. A browser in a task of its own
            // counts as closed at once, and this resumes before the browser even shows: go on waiting.
            if (covered) finish()
            return
        }
        opened = true
        val page = intent.getStringExtra(EXTRA_PAGE) ?: return finish()
        try {
            AuthTabIntent.Builder().build().launch(authTab, page.toUri(), packageName)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No browser", e)
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        covered = opened
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_RETURNED)?.let(::finishWith)
    }

    private fun finishWith(returned: String) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_RETURNED, returned))
        finish()
    }

    override fun onDestroy() {
        if (waiting?.get() === this) waiting = null
        super.onDestroy()
    }

    /** Takes the address of the login page; gives the one the browser returned to, or null when it was closed. */
    class Contract : ActivityResultContract<String, String?>() {
        override fun createIntent(context: Context, input: String): Intent =
            Intent(context, SignInActivity::class.java).putExtra(EXTRA_PAGE, input)

        override fun parseResult(resultCode: Int, intent: Intent?): String? = intent?.getStringExtra(EXTRA_RETURNED)
    }

    companion object {
        private const val TAG = "SignInActivity"
        private const val KEY_OPENED = "opened"
        private const val EXTRA_PAGE = "page"
        internal const val EXTRA_RETURNED = "returned"

        /** The one waiting for the browser, to be found from [SignInReturnActivity], which may run in another task. */
        private var waiting: WeakReference<SignInActivity>? = null

        /**
         * Closes the browser's tab above the waiting activity and gives it [returned]. False when none
         * waits. An answer to another sign-in is dropped, so that it can't end this one.
         */
        internal fun deliver(returned: String): Boolean {
            val activity = waiting?.get()?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return false
            if (stateIn(returned) != activity.intent.getStringExtra(EXTRA_PAGE)?.let(::stateIn)) return true
            activity.startActivity(
                Intent(activity, SignInActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_RETURNED, returned),
            )
            return true
        }

        private fun stateIn(address: String): String? =
            address.toUri().takeIf { it.isHierarchical }?.getQueryParameter("state")
    }
}

/**
 * Where the browser returns to after the login. Any app or page can open it, so all it does is hand the
 * address to a sign-in that waits for one; [io.github.kopecmi8.hasstiles.ha.HaSignIn.Attempt] checks it.
 */
class SignInReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val delivered = intent.dataString?.let(SignInActivity::deliver) ?: false
        // Android ended the app meanwhile, and the sign-in with it: at least don't leave the user in the browser.
        if (!delivered) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
