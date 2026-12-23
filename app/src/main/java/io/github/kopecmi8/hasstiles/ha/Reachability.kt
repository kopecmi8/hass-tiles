package io.github.kopecmi8.hasstiles.ha

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether Home Assistant can be reached, for the widgets: offline they show the last known states
 * greyed out. Kept while nothing is being tried (screen off), until the next try says otherwise.
 */
object Reachability {
    private val _offline = MutableStateFlow<Boolean?>(null)

    /** Null until the first try since the process started. */
    val offline: StateFlow<Boolean?> = _offline.asStateFlow()

    /** Home Assistant answered. */
    fun reached() {
        _offline.value = false
    }

    /** There is no way to Home Assistant from here, or it didn't answer. */
    fun lost() {
        _offline.value = true
    }
}
