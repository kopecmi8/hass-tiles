package io.github.kopecmi8.hasstiles.ha

import kotlinx.coroutines.flow.MutableStateFlow

enum class LiveStatus {
    OFF, CONNECTING, CONNECTED, PAUSED, RECONNECTING, AUTH_FAILED,

    /** Only a home address is set and the phone is away from home: waits for another network. */
    AWAY,

    /** Something answers, but refuses the WebSocket time after time, like a proxy that doesn't pass it on. Goes on trying. */
    BLOCKED,
}

/** What the live connection is doing right now; shown in the app's settings screen. */
object LiveStatusHolder {
    val status = MutableStateFlow(LiveStatus.OFF)

    /** Home Assistant's version, as it said when last connected to; null until then. See [io.github.kopecmi8.hasstiles.ui.reportProblem]. */
    @Volatile
    var haVersion: String? = null
}
