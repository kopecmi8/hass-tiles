package io.github.kopecmi8.hasstiles

import android.app.Application
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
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
    }
}
