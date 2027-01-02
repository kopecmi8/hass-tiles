package io.github.kopecmi8.hasstiles

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.DemoHome
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.ha.Reachability
import io.github.kopecmi8.hasstiles.ha.TokenRejection
import io.github.kopecmi8.hasstiles.widget.WidgetDrawer
import io.github.kopecmi8.hasstiles.widget.WidgetUpdater
import io.github.kopecmi8.hasstiles.widget.boldText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class HassTilesApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The night mode, font size and [boldText] to draw the widgets with, taken one by one so the newest is always the last drawn. */
    private val drawingLooks = Channel<Triple<Int, Float, Int>>(Channel.CONFLATED)

    override fun onCreate() {
        super.onCreate()
        ConnectionPlace.init(this)
        Reachability.init(this)
        DemoHome.init(this)
        HaEndpoint.init(this)
        TokenRejection.init(this)
        StateRepository.init(this, appScope)
        appScope.launch { WidgetUpdater.redrawOnChanges(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.redrawOnTokenRejection(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.redrawOnConnectionChange(this@HassTilesApp) }
        appScope.launch { RefreshWorker.refreshOnNetworkChange(this@HassTilesApp) }
        appScope.launch { RefreshWorker.recheckHomeWhenAway(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.redrawOnReachability(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.refreshWhenBlocked(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.checkOnNetworkChange(this@HassTilesApp) }
        appScope.launch { for ((night, font, bold) in drawingLooks) redrawIfDrawnOtherwise(night, font, bold) }
        redrawOnLookChange(resources.configuration)
    }

    /**
     * Never called on a phone, only by Robolectric after each test. Without it the app of every test
     * keeps running in the next ones, and what it does there may fail one that has nothing to do with it.
     */
    override fun onTerminate() {
        appScope.cancel()
        super.onTerminate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        redrawOnLookChange(newConfig)
    }

    /**
     * Before Android 12 every widget color, the background included, is fixed when the widget is
     * drawn, so after a switch between light and dark mode the widgets keep the old mode until
     * they are redrawn. The text of a widget follows the font size and bold text by itself, but the size
     * and look of its tiles and the lines of its chips don't, on any version. Redraw the widgets when any differs from what they were last
     * drawn with. That is kept across process restarts, so a change while the app isn't running is
     * caught the next time it starts (the periodic refresh, a tap, live updates); nothing starts the
     * app just for the change, as apps can't listen for configuration changes while not running.
     */
    private fun redrawOnLookChange(config: Configuration) {
        val night = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0 else config.uiMode and Configuration.UI_MODE_NIGHT_MASK
        drawingLooks.trySend(Triple(night, config.fontScale, config.boldText))
    }

    private suspend fun redrawIfDrawnOtherwise(night: Int, font: Float, bold: Int) {
        val prefs = getSharedPreferences(WIDGET_PREFS, MODE_PRIVATE)
        if (prefs.getInt(KEY_NIGHT_MODE, -1) == night && prefs.getFloat(KEY_FONT_SCALE, 0f) == font && prefs.getInt(KEY_BOLD_TEXT, 0) == bold) return
        try {
            WidgetDrawer.drawAll(this)
            // Only once drawn, so a redraw that fails or is cut short is tried again next time.
            prefs.edit { putInt(KEY_NIGHT_MODE, night).putFloat(KEY_FONT_SCALE, font).putInt(KEY_BOLD_TEXT, bold) }
        } catch (e: Exception) {
            // Drawing cut short is no reason to stop waiting for the next change.
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Redrawing widgets after a night mode or font change failed", e)
        }
    }

    private companion object {
        const val TAG = "HassTilesApp"
        const val WIDGET_PREFS = "widget_drawing"
        const val KEY_NIGHT_MODE = "night_mode"
        const val KEY_FONT_SCALE = "font_scale"
        const val KEY_BOLD_TEXT = "bold_text"
    }
}
