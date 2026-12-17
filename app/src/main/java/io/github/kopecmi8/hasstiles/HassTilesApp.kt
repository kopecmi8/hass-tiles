package io.github.kopecmi8.hasstiles

import android.app.Application
import android.content.res.Configuration
import android.os.Build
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

    private var nightMode = 0

    override fun onCreate() {
        super.onCreate()
        nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        HaEndpoint.init(this)
        StateRepository.init(this, appScope)
        appScope.launch { WidgetUpdater.redrawOnChanges(this@HassTilesApp) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (night == nightMode) return
        nightMode = night
        // Before Android 12 a widget's text and tint colors are fixed when it is drawn, while the
        // launcher swaps the background itself: after a switch to dark mode the text would stay
        // dark on a dark background until the next redraw. So redraw now.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            appScope.launch { HassTilesWidget().updateAll(this@HassTilesApp) }
        }
    }
}
