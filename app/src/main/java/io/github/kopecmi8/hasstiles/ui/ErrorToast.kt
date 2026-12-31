package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting

/**
 * A toast that says why a tap did nothing. Android drops the toasts of an app that has no screen open
 * and isn't allowed notifications, which this one never asks for: after a tap on a widget nobody
 * would see it. So then it is shown from a see-through screen, [ErrorToastActivity].
 */
object ErrorToast {
    /** From any thread. */
    fun show(context: Context, @StringRes text: Int) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            if (isInForeground() || app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            } else {
                // Android allows this for as long as the tap's broadcast lasts, and just after a
                // screen of ours closed. Later it does nothing, as the toast alone would.
                app.startActivity(ErrorToastActivity.intent(app, text))
            }
        }
    }

    /** By the same measure as Android's when it decides about a toast: a live updates service isn't enough. */
    @VisibleForTesting
    internal var isInForeground: () -> Boolean = {
        val state = RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        state.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}

/**
 * Nothing to see: opens over the home screen, shows a toast and goes, in a fraction of a second. The
 * toast stays. Touches and keys meanwhile go to what is below.
 */
class ErrorToastActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var checks = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    override fun onPause() {
        handler.removeCallbacksAndMessages(null)
        super.onPause()
    }

    /** Once Android counts the app as in the foreground, which may be a moment after the screen opened. */
    private fun show() {
        if (!ErrorToast.isInForeground() && checks++ < MAX_CHECKS) {
            handler.postDelayed(::show, CHECK_MS)
            return
        }
        val text = intent.getIntExtra(EXTRA_TEXT, 0)
        if (text != 0) Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
        Log.d(TAG, "Shown after $checks checks")
        finish()
    }

    companion object {
        private const val TAG = "ErrorToast"
        private const val EXTRA_TEXT = "text"
        private const val CHECK_MS = 30L
        private const val MAX_CHECKS = 30

        internal fun intent(context: Context, @StringRes text: Int): Intent =
            Intent(context, ErrorToastActivity::class.java)
                .putExtra(EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
