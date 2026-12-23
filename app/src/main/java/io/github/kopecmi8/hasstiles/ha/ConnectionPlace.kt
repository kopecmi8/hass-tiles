package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import io.github.kopecmi8.hasstiles.data.ServerSettings
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app last reached Home Assistant at its home address or at the away one, for items
 * shown only at home or only away ([io.github.kopecmi8.hasstiles.data.ConnectionCondition]).
 *
 * It is the last address that answered, kept across process restarts, not where the phone is: on
 * mobile data the away address goes first, so a VPN home usually counts as away. After a network change it stays as it was until
 * an address answers on the new network. Null before the first connection, and with one address.
 */
object ConnectionPlace {
    private const val PREFS = "connection_place"
    private const val KEY_HOME = "home"

    private var app: Context? = null
    private val _home = MutableStateFlow<Boolean?>(null)

    /**
     * true at home, false away; null before the app first reached Home Assistant, and while it has
     * just one address to reach it at, so home and away can't be told apart.
     */
    val home: StateFlow<Boolean?> = _home.asStateFlow()

    fun init(context: Context) {
        val appContext = context.applicationContext
        app = appContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_HOME)) _home.value = prefs.getBoolean(KEY_HOME, false)
    }

    /** Home Assistant answered at an address of [kind]; null when [ServerSettings.tellsHomeFromAway] doesn't hold. */
    fun record(kind: HaEndpoint.Kind?) {
        val home = kind?.let { it == HaEndpoint.Kind.HOME }
        if (_home.value == home) return
        _home.value = home
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit {
            if (home == null) remove(KEY_HOME) else putBoolean(KEY_HOME, home)
        }
    }
}
