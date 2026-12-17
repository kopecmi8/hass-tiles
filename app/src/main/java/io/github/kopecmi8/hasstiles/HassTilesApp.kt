package io.github.kopecmi8.hasstiles

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.widget.HassTilesWidget
import io.github.kopecmi8.hasstiles.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HassTilesApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        HaEndpoint.init(this)
        StateRepository.init(this, appScope)
        appScope.launch { WidgetUpdater.redrawOnChanges(this@HassTilesApp) }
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
     * in, kept across process restarts: the switch may happen while the app isn't running.
     */
    private fun redrawOnNightModeChange(config: Configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        val night = config.uiMode and Configuration.UI_MODE_NIGHT_MASK
        appScope.launch {
            val prefs = getSharedPreferences(WIDGET_PREFS, MODE_PRIVATE)
            if (prefs.getInt(KEY_NIGHT_MODE, -1) == night) return@launch
            prefs.edit { putInt(KEY_NIGHT_MODE, night) }
            HassTilesWidget().updateAll(this@HassTilesApp)
        }
    }

    private companion object {
        const val WIDGET_PREFS = "widget_drawing"
        const val KEY_NIGHT_MODE = "night_mode"
    }
}
