package io.github.kopecmi8.hasstiles

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.ha.Reachability
import io.github.kopecmi8.hasstiles.ha.TokenRejection
import io.github.kopecmi8.hasstiles.widget.HassTilesWidget
import io.github.kopecmi8.hasstiles.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HassTilesApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        ConnectionPlace.init(this)
        Reachability.init(this)
        HaEndpoint.init(this)
        TokenRejection.init(this)
        StateRepository.init(this, appScope)
        appScope.launch { WidgetUpdater.redrawOnChanges(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.redrawOnTokenRejection(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.redrawOnConnectionChange(this@HassTilesApp) }
        appScope.launch { RefreshWorker.refreshOnNetworkChange(this@HassTilesApp) }
        appScope.launch { RefreshWorker.recheckHomeWhenAway(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.redrawOnReachability(this@HassTilesApp) }
        appScope.launch { WidgetUpdater.checkOnNetworkChange(this@HassTilesApp) }
        redrawOnNightModeChange(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        redrawOnNightModeChange(newConfig)
    }

    /**
     * Before Android 12 every widget color, the background included, is fixed when the widget is
     * drawn, so after a switch between light and dark mode the widgets keep the old mode until
     * they are redrawn. Redraw them when the night mode differs from the one they were last drawn
     * in. That mode is kept across process restarts, so a switch while the app isn't running is
     * caught the next time it starts (the periodic refresh, a tap, live updates); nothing starts the
     * app just for the switch, as apps can't listen for configuration changes while not running.
     */
    private fun redrawOnNightModeChange(config: Configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        val night = config.uiMode and Configuration.UI_MODE_NIGHT_MASK
        appScope.launch {
            val prefs = getSharedPreferences(WIDGET_PREFS, MODE_PRIVATE)
            if (prefs.getInt(KEY_NIGHT_MODE, -1) == night) return@launch
            try {
                HassTilesWidget().updateAll(this@HassTilesApp)
                // Only once drawn, so a redraw that fails or is cut short is tried again next time.
                prefs.edit { putInt(KEY_NIGHT_MODE, night) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Redrawing widgets after a night mode change failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "HassTilesApp"
        const val WIDGET_PREFS = "widget_drawing"
        const val KEY_NIGHT_MODE = "night_mode"
    }
}
