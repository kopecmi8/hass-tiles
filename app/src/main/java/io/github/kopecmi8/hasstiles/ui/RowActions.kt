package io.github.kopecmi8.hasstiles.ui

import androidx.annotation.StringRes
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MowerFeature
import io.github.kopecmi8.hasstiles.data.VacuumFeature
import io.github.kopecmi8.hasstiles.data.int
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

/**
 * What the button at the end of a member's row in a group's sheet does now: [service] of the
 * entity's own domain. It shows [icon], and TalkBack reads [label];
 * [done] is what it says once the call went through. [optimisticState] is shown before Home Assistant
 * confirms.
 */
internal data class RowAction(
    val service: String,
    val icon: String,
    @param:StringRes val label: Int,
    @param:StringRes val done: Int = R.string.state_sent,
    val optimisticState: String? = null,
) {
    /** Whether it stops what is moving or running, which must not wait. */
    val stops: Boolean get() = label == R.string.control_stop
}

/** Bits of a media player's supported_features, as in Home Assistant's MediaPlayerEntityFeature. */
internal object MediaFeature {
    const val PAUSE = 1
    const val STOP = 4096
    const val PLAY = 16384
}

/** Bits of a cover's and a valve's supported_features, the same in Home Assistant's CoverEntityFeature and ValveEntityFeature. */
internal object OpenFeature {
    const val OPEN = 1
    const val CLOSE = 2
    const val STOP = 8
}

/**
 * The one button a member's row has for what it would most likely be asked to do next: pause what
 * plays, start the robot or send it home, open the closed cover or valve or close the open one, stop what
 * moves, lock or unlock the door, run the script. Only what the entity says it supports; with nothing to offer, the row has no button and
 * the row itself opens the controls, where the rest is.
 */
internal object RowActions {
    /** Has − and + for its temperature in place of a button, see [RowThermostat]. */
    const val THERMOSTAT = "climate"

    private val DOMAINS = PRESS_DOMAINS + setOf("media_player", "vacuum", "lawn_mower", "cover", "valve", "lock", "scene", "script") + THERMOSTAT

    /** Whether a member like [entityId] has a button in its row, when there is something for it to do. */
    fun hasButton(entityId: String): Boolean = entityId.substringBefore('.') in DOMAINS

    /** The button for [s] as it is now, or null for none. */
    fun of(s: EntityState): RowAction? {
        val features = s.attributes.int("supported_features") ?: 0
        fun has(bit: Int) = features and bit != 0
        return when (s.domain) {
            in PRESS_DOMAINS -> if (s.state == "unavailable") null else RowAction("press", "gesture-tap", R.string.control_press, R.string.state_pressed)
            "media_player" -> media(s.state, ::has)
            "vacuum" -> vacuum(s.state, ::has)
            "lawn_mower" -> mower(s.state, ::has)
            "cover" -> open(s.state, "cover", "arrow-up", "arrow-down", ::has)
            "valve" -> open(s.state, "valve", "valve-open", "valve-closed", ::has)
            "lock" -> lock(s)
            // Its state is when it was last activated, "unknown" if never.
            "scene" -> if (s.state == "unavailable") null else RowAction("turn_on", "power", R.string.control_activate)
            "script" -> when (s.state) {
                "on" -> STOP.copy(service = "turn_off")
                "off" -> RowAction("turn_on", "play", R.string.control_run)
                else -> null
            }
            else -> null
        }
    }

    private fun media(state: String, has: (Int) -> Boolean): RowAction? = when (state) {
        "playing", "buffering" -> when {
            has(MediaFeature.PAUSE) -> RowAction("media_pause", "pause", R.string.control_pause)
            // A radio stream, say, that can't pause.
            has(MediaFeature.STOP) -> STOP.copy(service = "media_stop")
            else -> null
        }
        "paused", "idle", "on" -> if (has(MediaFeature.PLAY)) RowAction("media_play", "play", R.string.control_play) else null
        // Off or in standby: turning a TV on is for its controls.
        else -> null
    }

    private fun vacuum(state: String, has: (Int) -> Boolean): RowAction? {
        // Old vacuums without START or STATE only know start_pause, as in the vacuum's controls.
        val legacy = !has(VacuumFeature.STATE) && !has(VacuumFeature.START)
        val startPause = if (legacy && has(VacuumFeature.PAUSE)) RowAction("start_pause", "play-pause", R.string.control_start_pause) else null
        fun start(label: Int) = if (has(VacuumFeature.START)) RowAction("start", "play", label) else startPause
        return when (state) {
            "cleaning", "on" -> when {
                has(VacuumFeature.RETURN_HOME) -> RowAction("return_to_base", "home-import-outline", R.string.control_return_home)
                has(VacuumFeature.STOP) -> STOP
                legacy -> startPause
                has(VacuumFeature.PAUSE) -> RowAction("pause", "pause", R.string.control_pause)
                else -> null
            }
            "paused" -> start(R.string.control_resume)
            "docked", "idle", "error", "off" -> start(R.string.control_start)
            "returning" -> if (has(VacuumFeature.STOP)) STOP else null
            else -> null
        }
    }

    /** As the vacuum's. */
    private fun mower(state: String, has: (Int) -> Boolean): RowAction? {
        fun start(label: Int) = if (has(MowerFeature.START_MOWING)) RowAction("start_mowing", "play", label) else null
        return when (state) {
            "mowing" -> when {
                has(MowerFeature.DOCK) -> RowAction("dock", "home-import-outline", R.string.control_return_home)
                has(MowerFeature.STOP) -> STOP
                has(MowerFeature.PAUSE) -> RowAction("pause", "pause", R.string.control_pause)
                else -> null
            }
            "paused" -> start(R.string.control_resume)
            "docked", "idle", "error" -> start(R.string.control_start)
            "returning" -> if (has(MowerFeature.STOP)) STOP else null
            else -> null
        }
    }

    /** A cover's or a valve's, with the services and icons of its [domain]. */
    private fun open(state: String, domain: String, openIcon: String, closeIcon: String, has: (Int) -> Boolean): RowAction? = when (state) {
        "opening", "closing" -> if (has(OpenFeature.STOP)) STOP.copy(service = "stop_$domain") else null
        "closed" -> if (has(OpenFeature.OPEN)) RowAction("open_$domain", openIcon, R.string.control_open) else null
        "open" -> if (has(OpenFeature.CLOSE)) RowAction("close_$domain", closeIcon, R.string.control_close) else null
        else -> null
    }

    /** What the lock's own tap does, when set to ([EntityPresenter.tapAction]): nothing while it is changing or unknown. */
    private fun lock(s: EntityState): RowAction? {
        val quick = EntityPresenter.quickActionOf(s.entityId, s) ?: return null
        val unlocks = quick.service == "unlock"
        return RowAction(
            quick.service, if (unlocks) "lock-open-variant" else "lock",
            if (unlocks) R.string.control_unlock else R.string.control_lock, optimisticState = quick.optimisticState,
        )
    }

    private val STOP = RowAction("stop", "stop", R.string.control_stop)
}
