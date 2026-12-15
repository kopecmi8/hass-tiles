package io.github.kopecmi8.hasstiles.ha

import kotlinx.coroutines.flow.MutableStateFlow

enum class LiveStatus { OFF, CONNECTING, CONNECTED, PAUSED, RECONNECTING, AUTH_FAILED }

/** What the live connection is doing right now; shown in the app's settings screen. */
object LiveStatusHolder {
    val status = MutableStateFlow(LiveStatus.OFF)
}
