package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.kopecmi8.hasstiles.data.StateRepository
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop

/**
 * Redraws every widget when states change. Changes that arrive together (a scene switching ten
 * lights) are merged into one redraw.
 */
object WidgetUpdater {
    @OptIn(FlowPreview::class)
    suspend fun redrawOnChanges(context: Context) {
        StateRepository.states.drop(1).debounce(250).collect {
            HassTilesWidget().updateAll(context)
        }
    }
}
