package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether Home Assistant can be reached, for the widgets: offline they show the last known states
 * greyed out. Kept while nothing is being tried (screen off, the process not running), until the
 * next try says otherwise.
 */
object Reachability {
    private const val PREFS = "reachability"
    private const val KEY_OFFLINE = "offline"

    private var prefs: SharedPreferences? = null
    private val _offline = MutableStateFlow(false)

    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    fun init(context: Context) {
        val stored = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        _offline.value = stored.getBoolean(KEY_OFFLINE, false)
    }

    /** Home Assistant answered. */
    fun reached() = set(false)

    /** There is no way to Home Assistant from here, or it didn't answer. */
    fun lost() = set(true)

    /** [lost] after a single request: an open live connection knows better than one that failed. */
    fun requestFailed() {
        if (LiveStatusHolder.status.value != LiveStatus.CONNECTED) lost()
    }

    @Synchronized
    private fun set(offline: Boolean) {
        if (_offline.value == offline) return
        prefs?.edit { putBoolean(KEY_OFFLINE, offline) }
        _offline.value = offline
    }
}
