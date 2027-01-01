package io.github.kopecmi8.hasstiles.ui

import androidx.annotation.StringRes
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.VacuumFeature
import io.github.kopecmi8.hasstiles.data.int

/**
 * What the button at the end of a member's row in a group's sheet does now: [service] of the
 * entity's own domain. It shows [icon], or [label] when it has none, which TalkBack reads anyway;
 * [done] is what it says once the call went through.
 */
internal data class RowAction(
    val service: String,
    val icon: String?,
    @param:StringRes val label: Int,
    @param:StringRes val done: Int = R.string.state_sent,
)

/** Bits of a media player's supported_features, as in Home Assistant's MediaPlayerEntityFeature. */
internal object MediaFeature {
    const val PAUSE = 1
    const val STOP = 4096
    const val PLAY = 16384
}

/** Bits of a cover's supported_features, as in Home Assistant's CoverEntityFeature. */
internal object CoverFeature {
    const val OPEN = 1
    const val CLOSE = 2
    const val STOP = 8
}

/**
 * The one button a member's row has for what it would most likely be asked to do next: pause what
 * plays, start the vacuum or send it home, open the closed cover or close the open one, stop what
 * moves. Only what the entity says it supports; with nothing to offer, the row has no button and
 * the row itself opens the controls, where the rest is.
 */
internal object RowActions {
    private val DOMAINS = PRESS_DOMAINS + setOf("media_player", "vacuum", "cover")

    /** Whether a member like [entityId] has a button in its row, when there is something for it to do. */
    fun hasButton(entityId: String): Boolean = entityId.substringBefore('.') in DOMAINS

    /** The button for [s] as it is now, or null for none. */
    fun of(s: EntityState): RowAction? {
        val features = s.attributes.int("supported_features") ?: 0
        fun has(bit: Int) = features and bit != 0
        return when (s.domain) {
            in PRESS_DOMAINS -> if (s.state == "unavailable") null else RowAction("press", null, R.string.control_press, R.string.state_pressed)
            "media_player" -> media(s.state, ::has)
            "vacuum" -> vacuum(s.state, ::has)
            "cover" -> cover(s.state, ::has)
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

    private fun cover(state: String, has: (Int) -> Boolean): RowAction? = when (state) {
        "opening", "closing" -> if (has(CoverFeature.STOP)) STOP.copy(service = "stop_cover") else null
        "closed" -> if (has(CoverFeature.OPEN)) RowAction("open_cover", "arrow-up", R.string.control_open) else null
        "open" -> if (has(CoverFeature.CLOSE)) RowAction("close_cover", "arrow-down", R.string.control_close) else null
        else -> null
    }

    private val STOP = RowAction("stop", "stop", R.string.control_stop)
}
