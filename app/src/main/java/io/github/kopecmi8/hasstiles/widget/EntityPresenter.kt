package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MowerFeature
import io.github.kopecmi8.hasstiles.data.VacuumFeature
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.double
import io.github.kopecmi8.hasstiles.data.int
import io.github.kopecmi8.hasstiles.data.intList
import io.github.kopecmi8.hasstiles.data.string
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/** What a tap on a tile does. */
sealed interface TapAction {
    /**
     * Calls a Home Assistant service; [optimisticState] is shown before HA confirms. [entityIds]
     * are the entities to call it on when they aren't just the tile's own: a group's lights.
     */
    data class Service(
        val domain: String,
        val service: String,
        val optimisticState: String? = null,
        val entityIds: List<String>? = null,
    ) : TapAction
    data object OpenApp : TapAction
}

data class Presentation(
    val name: String,
    val stateText: String,
    val icon: String,
    val color: Int,
    val active: Boolean,
    val tap: TapAction,
    /** Tint the whole tile: something is switched on (a light shines) or needs attention. */
    val highlight: Boolean = false,
)

/**
 * Turns an entity into what a Mushroom-style tile shows: icon, color, name and a readable state.
 * Colors follow Home Assistant's state colors.
 */
object EntityPresenter {
    val AMBER = 0xFFFFC107.toInt()
    val ORANGE = 0xFFFF9800.toInt()
    val DEEP_ORANGE = 0xFFFF5722.toInt()
    val RED = 0xFFF44336.toInt()
    val BLUE = 0xFF2196F3.toInt()
    val LIGHT_BLUE = 0xFF03A9F4.toInt()
    val CYAN = 0xFF00BCD4.toInt()
    val TEAL = 0xFF009688.toInt()
    val GREEN = 0xFF4CAF50.toInt()
    val PURPLE = 0xFF9C27B0.toInt()
    val INDIGO = 0xFF3F51B5.toInt()
    val GRAY = 0xFF9E9E9E.toInt()

    private val TOGGLE_DOMAINS = setOf("light", "switch", "fan", "input_boolean", "automation", "humidifier", "siren")
    /** Domains with a one-tap action (see [tapAction]); the rest only open their controls. */
    private val QUICK_DOMAINS = TOGGLE_DOMAINS + setOf("cover", "valve", "media_player", "scene", "script", "button", "input_button", "lock", "vacuum", "lawn_mower")

    fun hasQuickAction(entityId: String): Boolean = entityId.substringBefore('.') in QUICK_DOMAINS

    /** Whether a tap does [entityId]'s quick action without being set to ([WidgetItem.quickByDefault]). */
    fun actsByDefault(entityId: String): Boolean = hasQuickAction(entityId) && WidgetItem.quickByDefault(entityId)

    /**
     * Domains whose state is when they were last used: "unknown" only means not yet (a button
     * never pressed), and they work as ever.
     */
    private val LAST_USED_DOMAINS = setOf("scene", "button", "input_button")

    private fun unknown(s: EntityState) = s.state == "unknown" && s.domain !in LAST_USED_DOMAINS
    /** Domains whose "on" is worth seeing at a glance; sensors stay plain or everything would glow. */
    private val HIGHLIGHT_DOMAINS = setOf(
        "light", "switch", "input_boolean", "fan", "cover", "valve", "climate", "media_player", "vacuum", "lawn_mower",
        "humidifier", "siren", "alarm_control_panel",
    )
    private val ALERT_DEVICE_CLASSES = setOf(
        "door", "window", "garage_door", "opening", "moisture", "smoke", "gas", "carbon_monoxide",
        "problem", "safety", "tamper",
    )

    private val ALWAYS_ACTIVE = setOf(
        "sensor", "weather", "sun", "number", "input_number", "counter", "select", "input_select",
        "input_text", "input_datetime", "scene", "script", "button", "input_button", "lock", "event",
    )

    /** [missing]: without a state because Home Assistant doesn't have it, not because it is still loading. */
    fun present(context: Context, item: WidgetItem, s: EntityState?, missing: Boolean = false): Presentation =
        present(item, s, context::getString, missing)

    /** [present] with string resources looked up by [str], so it can be unit tested. */
    internal fun present(item: WidgetItem, s: EntityState?, str: (Int) -> String, missing: Boolean = false): Presentation {
        val name = item.name?.takeIf { it.isNotBlank() } ?: s?.friendlyName ?: item.entityId
        val customIcon = item.iconName
        if (s == null) {
            return Presentation(
                name,
                str(if (missing) R.string.state_missing else R.string.state_loading),
                // Not the item's own icon: a chip that shows just the name says it only by this one.
                if (missing) "alert-circle-outline" else customIcon ?: "help-circle-outline",
                GRAY, false, TapAction.OpenApp,
            )
        }
        val unavailable = s.state == "unavailable" || unknown(s)
        val active = !unavailable && isActive(s)
        val icon = customIcon
            ?: s.attributes.string("icon")?.takeIf { it.startsWith("mdi:") }?.removePrefix("mdi:")
            ?: defaultIcon(s)
        return Presentation(
            name = name,
            stateText = contentText(s, item.shownContent, str),
            icon = icon,
            color = if (active) activeColor(s, item.color) else GRAY,
            active = active,
            tap = if (unavailable) TapAction.OpenApp else tapAction(s),
            highlight = active && when (s.domain) {
                in HIGHLIGHT_DOMAINS -> true
                "binary_sensor" -> s.deviceClass in ALERT_DEVICE_CLASSES
                else -> false
            },
        )
    }

    private fun isActive(s: EntityState): Boolean = when (s.domain) {
        in ALWAYS_ACTIVE -> true
        "climate" -> s.state != "off"
        "cover" -> s.state != "closed"
        "person", "device_tracker" -> s.state == "home"
        "media_player" -> s.state in setOf("playing", "on", "paused", "buffering")
        "alarm_control_panel" -> s.state != "disarmed"
        // Paused counts too: it's out of its dock, partway through a job. So does an error: it needs help.
        "vacuum" -> s.state in setOf("cleaning", "returning", "paused", "error")
        "lawn_mower" -> s.state in setOf("mowing", "returning", "paused", "error")
        else -> s.state in setOf("on", "open", "opening", "closing", "home", "playing", "heat", "cool")
    }

    /**
     * [s]'s color while it is on: the one [chosen] for it ([WidgetItem.color]), or its own by its state.
     * A warning (an unlocked lock, a low battery) stays red whatever is chosen; a light's red is just its light.
     */
    private fun activeColor(s: EntityState, chosen: String?): Int {
        val own = stateColor(s)
        if (own == RED && s.domain != "light") return own
        return TileColor.of(chosen)?.argb ?: own
    }

    private fun stateColor(s: EntityState): Int = when (s.domain) {
        "light" -> lightColor(s) ?: AMBER
        "switch", "input_boolean" -> BLUE
        "automation" -> AMBER
        "fan" -> CYAN
        "climate" -> when (s.attributes.string("hvac_action") ?: s.state) {
            "heating", "heat" -> DEEP_ORANGE
            "cooling", "cool" -> BLUE
            "drying", "dry" -> AMBER
            "fan", "fan_only" -> CYAN
            "heat_cool", "auto" -> GREEN
            else -> ORANGE
        }
        "cover" -> PURPLE
        "valve" -> BLUE
        "lock" -> if (s.state == "locked") GREEN else RED
        "person", "device_tracker" -> GREEN
        "media_player" -> INDIGO
        "alarm_control_panel" -> when (s.state) {
            "triggered" -> RED
            "arming", "pending", "disarming" -> ORANGE
            else -> GREEN
        }
        "vacuum" -> if (s.state == "error") RED else TEAL
        "lawn_mower" -> if (s.state == "error") RED else GREEN
        "binary_sensor" -> when (s.deviceClass) {
            "smoke", "gas", "carbon_monoxide", "safety", "problem", "moisture", "tamper", "heat" -> RED
            "door", "window", "garage_door", "opening" -> ORANGE
            else -> AMBER
        }
        "sensor" -> when (s.deviceClass) {
            "temperature" -> DEEP_ORANGE
            "humidity", "moisture", "precipitation" -> LIGHT_BLUE
            "power", "energy", "current", "voltage", "illuminance" -> AMBER
            "battery" -> s.state.toDoubleOrNull()?.let { if (it <= 20) RED else if (it <= 50) ORANGE else GREEN } ?: GREEN
            "carbon_dioxide", "pm25", "pm10", "aqi" -> TEAL
            else -> BLUE
        }
        "sun" -> AMBER
        else -> BLUE
    }

    private fun lightColor(s: EntityState): Int? {
        val rgb = s.attributes.intList("rgb_color") ?: return null
        if (rgb.size != 3) return null
        // Very pale colors (white light) are invisible on a light tile; keep amber for those.
        return if (rgb.min() > 200) null else (0xFF shl 24) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]
    }

    private fun defaultIcon(s: EntityState): String {
        val on = isActive(s)
        val dc = s.deviceClass
        return when (s.domain) {
            "light" -> if (on) "lightbulb" else "lightbulb-off"
            "switch" -> when (dc) {
                "outlet" -> if (on) "power-plug" else "power-plug-off"
                else -> if (on) "toggle-switch-variant" else "toggle-switch-variant-off"
            }
            "input_boolean" -> if (on) "toggle-switch-variant" else "toggle-switch-variant-off"
            "fan" -> if (on) "fan" else "fan-off"
            "climate" -> "thermostat"
            "humidifier" -> if (on) "air-humidifier" else "air-humidifier-off"
            "cover" -> when (dc) {
                "garage" -> if (on) "garage-open" else "garage"
                "door", "gate" -> if (on) "gate-open" else "gate"
                "blind", "shade", "curtain" -> if (on) "blinds-open" else "blinds"
                else -> if (on) "window-shutter-open" else "window-shutter"
            }
            "valve" -> if (on) "valve-open" else "valve-closed"
            "lock" -> if (s.state == "locked") "lock" else "lock-open-variant"
            "person" -> if (on) "account" else "account-arrow-right"
            "device_tracker" -> if (on) "home-account" else "map-marker-radius"
            "media_player" -> when (dc) {
                "tv" -> if (on) "television" else "television-off"
                else -> if (on) "speaker" else "speaker-off"
            }
            "alarm_control_panel" -> when (s.state) {
                "disarmed" -> "shield-off"
                "triggered" -> "bell-ring"
                else -> "shield-lock"
            }
            "vacuum" -> "robot-vacuum"
            "lawn_mower" -> "robot-mower"
            "scene" -> "palette"
            "script" -> "script-text"
            "automation" -> if (on) "robot" else "robot-off"
            "button", "input_button" -> "gesture-tap-button"
            "sun" -> if (s.state == "above_horizon") "white-balance-sunny" else "weather-night"
            "weather" -> weatherIcon(s.state)
            "binary_sensor" -> when (dc) {
                "door" -> if (on) "door-open" else "door-closed"
                "garage_door" -> if (on) "garage-open" else "garage"
                "window" -> if (on) "window-open" else "window-closed"
                "motion" -> if (on) "motion-sensor" else "motion-sensor-off"
                "occupancy", "presence" -> if (on) "home" else "home-outline"
                "moisture" -> if (on) "water-alert" else "water-off"
                "smoke" -> if (on) "smoke-detector-alert" else "smoke-detector"
                "battery" -> if (on) "battery-outline" else "battery"
                "connectivity" -> if (on) "check-network-outline" else "close-network-outline"
                "plug", "power" -> if (on) "power-plug" else "power-plug-off"
                else -> if (on) "checkbox-marked-circle" else "checkbox-blank-circle-outline"
            }
            "sensor" -> when (dc) {
                "temperature" -> "thermometer"
                "humidity" -> "water-percent"
                "power" -> "flash"
                "energy" -> "lightning-bolt"
                "battery" -> "battery"
                "illuminance" -> "brightness-5"
                "pressure" -> "gauge"
                "carbon_dioxide" -> "molecule-co2"
                "pm25", "pm10" -> "air-filter"
                "voltage" -> "sine-wave"
                "current" -> "current-ac"
                "timestamp" -> "clock-outline"
                else -> "eye"
            }
            else -> "bookmark"
        }
    }

    private fun weatherIcon(condition: String) = when (condition) {
        "clear-night" -> "weather-night"
        "cloudy" -> "weather-cloudy"
        "fog" -> "weather-fog"
        "hail" -> "weather-hail"
        "lightning", "lightning-rainy" -> "weather-lightning"
        "partlycloudy" -> "weather-partly-cloudy"
        "pouring" -> "weather-pouring"
        "rainy" -> "weather-rainy"
        "snowy", "snowy-rainy" -> "weather-snowy"
        "sunny" -> "weather-sunny"
        "windy", "windy-variant" -> "weather-windy"
        else -> "weather-cloudy"
    }

    /**
     * The quick action of [entityId] run from another item's tile ([io.github.kopecmi8.hasstiles.data.ActionType.RUN_ENTITY]),
     * called on it; [s] is its state. Null when it has none, is unavailable, or isn't known (yet): an
     * entity removed from Home Assistant would fail without a word, so the tap opens the controls.
     */
    fun quickActionOf(entityId: String, s: EntityState?): TapAction.Service? {
        if (s == null || s.state == "unavailable") return null
        val service = tapAction(s) as? TapAction.Service ?: return null
        return service.copy(entityIds = listOf(entityId))
    }

    internal fun tapAction(s: EntityState): TapAction = when (s.domain) {
        in TOGGLE_DOMAINS -> TapAction.Service(
            s.domain, "toggle",
            optimisticState = when (s.state) { "on" -> "off"; "off" -> "on"; else -> null },
        )
        "cover" -> TapAction.Service("cover", "toggle")
        "valve" -> TapAction.Service(
            "valve", "toggle",
            optimisticState = when (s.state) { "open" -> "closed"; "closed" -> "open"; else -> null },
        )
        "media_player" -> TapAction.Service("media_player", "media_play_pause")
        "scene" -> TapAction.Service("scene", "turn_on")
        "script" -> TapAction.Service("script", "toggle")
        "button" -> TapAction.Service("button", "press")
        "input_button" -> TapAction.Service("input_button", "press")
        // Only when a tap is set to: by default it opens the controls ([WidgetItem.quickByDefault]).
        // Home Assistant has no toggle for locks, so which way it goes is up to the state: while that is
        // unknown or changing, a tap opens the controls. Shown as changing at once, so a second tap on
        // a slow lock, or on one that reports back late, doesn't undo the first.
        "lock" -> when (s.state) {
            "unknown", "locking", "unlocking", "opening" -> TapAction.OpenApp
            else -> lockService(s).let { TapAction.Service("lock", it, optimisticState = "${it}ing") }
        }
        // As for a lock, only when set to. Nothing is shown before the robot reports it: it takes a while to
        // set off, and a second tap meanwhile just repeats the first.
        "vacuum", "lawn_mower" -> robotService(s)?.let { TapAction.Service(s.domain, it) } ?: TapAction.OpenApp
        // Alarms and climate open their controls: one accidental tap shouldn't disarm the house.
        else -> TapAction.OpenApp
    }

    /** What locks or unlocks [s]: Home Assistant has no toggle for locks. Anything but locked (jammed, say) locks. */
    fun lockService(s: EntityState): String = if (s.state == "locked") "unlock" else "lock"

    /**
     * What a tap has the robot [s] do: start or go on when it rests or is paused, pause at work, or stop if
     * it can't pause, as many vacuums can't. Null when it can do neither, or when that isn't clear (on its way home, stuck): then the controls say more. So too for an
     * old vacuum that only knows start_pause: tapped twice, it would undo the first tap.
     */
    private fun robotService(s: EntityState): String? {
        val features = s.attributes.int("supported_features") ?: 0
        fun String.ifHas(bit: Int) = takeIf { features and bit != 0 }
        val vacuum = s.domain == "vacuum"
        return when (s.state) {
            "docked", "idle", "paused" ->
                if (vacuum) "start".ifHas(VacuumFeature.START) else "start_mowing".ifHas(MowerFeature.START_MOWING)
            "cleaning", "mowing" ->
                if (vacuum) "pause".ifHas(VacuumFeature.PAUSE) ?: "stop".ifHas(VacuumFeature.STOP)
                else "pause".ifHas(MowerFeature.PAUSE) ?: "stop".ifHas(MowerFeature.STOP)
            else -> null
        }
    }

    // ---- state text ----

    /**
     * What [s] shows for its state: [content] ([WidgetItem.stateContent]), joined as Home Assistant's
     * tile card does. An attribute it doesn't have now is left out, and with nothing left it shows
     * its state (a light that is off has no brightness: "Off"). Unavailable always shows as such,
     * even if some attributes are still there.
     */
    internal fun contentText(s: EntityState, content: List<String>?, str: (Int) -> String): String {
        if (content == null || s.state == "unavailable") return stateText(s, str)
        return content.distinct()
            .mapNotNull {
                if (it != WidgetItem.STATE) return@mapNotNull AttributeText.text(s, it, str)
                // A thermostat's or a humidifier's state and what it does can be the same words ("Off", "Dry"): once is enough.
                val action = when (s.domain) { "climate" -> "hvac_action"; "humidifier" -> "action"; else -> null }
                    ?.takeIf { key -> key in content }?.let { key -> AttributeText.text(s, key, str) }
                stateText(s, str, alone = true).takeIf { state -> state != action }
            }
            .joinToString(" · ")
            .ifEmpty { stateText(s, str) }
    }

    /**
     * [s]'s state in words, with the attributes that go with it by default (a light's
     * brightness, what a thermostat does now), or [alone]: then it says nothing that one of the attributes does.
     */
    internal fun stateText(s: EntityState, str: (Int) -> String, alone: Boolean = false): String {
        fun translate(state: String) = translate(state, str)
        val st = s.state
        if (st == "unavailable") return str(R.string.state_unavailable)
        if (unknown(s)) return str(R.string.state_unknown)
        val a = s.attributes
        return when (s.domain) {
            "light" -> {
                val brightness = a.double("brightness")
                if (st == "on" && brightness != null && !alone) "${str(R.string.state_on)} · ${AttributeText.brightnessPercent(brightness)} %"
                else translate(st)
            }
            "fan" -> {
                val pct = a.int("percentage")
                if (st == "on" && pct != null && !alone) "${str(R.string.state_on)} · $pct %" else translate(st)
            }
            "climate" -> if (alone) translate(st) else listOfNotNull(
                translate(a.string("hvac_action") ?: st),
                a.double("current_temperature")?.let { temperature(it, s) },
            ).joinToString(" · ")
            "cover", "valve" -> {
                val pos = a.int("current_position")
                if (st == "open" && !alone && pos != null && pos in 1..99) "${translate(st)} · $pos %" else translate(st)
            }
            "binary_sensor" -> binarySensorText(s, str)
            "person", "device_tracker" -> translate(st)
            "media_player" -> when (st) {
                "playing" -> a.string("media_title").takeUnless { alone } ?: str(R.string.state_playing)
                else -> translate(st)
            }
            "sensor", "number", "input_number", "counter" -> withUnit(st, a.string("unit_of_measurement"))
            "weather" -> a.double("temperature")?.takeUnless { alone }?.let { "${formatNumber(it)} ${a.string("temperature_unit").orEmpty()}".trim() }
                ?: weather(st, str)
            "scene" -> str(R.string.state_scene)
            "script" -> if (st == "on") str(R.string.state_running) else str(R.string.state_script)
            "button", "input_button" -> str(R.string.state_press)
            "alarm_control_panel" -> if (st.startsWith("armed")) str(R.string.state_armed) else translate(st)
            else -> translate(st)
        }
    }

    /** The weather in words; as Home Assistant has it when it isn't one of its conditions. */
    private fun weather(condition: String, str: (Int) -> String): String {
        val id = when (condition) {
            "clear-night" -> R.string.weather_clear_night
            "cloudy" -> R.string.weather_cloudy
            "exceptional" -> R.string.weather_exceptional
            "fog" -> R.string.weather_fog
            "hail" -> R.string.weather_hail
            "lightning" -> R.string.weather_lightning
            "lightning-rainy" -> R.string.weather_lightning_rainy
            "partlycloudy" -> R.string.weather_partly_cloudy
            "pouring" -> R.string.weather_pouring
            "rainy" -> R.string.weather_rainy
            "snowy" -> R.string.weather_snowy
            "snowy-rainy" -> R.string.weather_snowy_rainy
            "sunny" -> R.string.weather_sunny
            "windy" -> R.string.weather_windy
            "windy-variant" -> R.string.weather_windy_cloudy
            else -> return condition
        }
        return str(id)
    }

    internal fun binarySensorText(s: EntityState, str: (Int) -> String): String {
        val on = s.state == "on"
        val id = when (s.deviceClass) {
            "door", "window", "garage_door", "opening" -> if (on) R.string.state_open else R.string.state_closed
            "motion", "occupancy", "presence", "sound", "vibration" -> if (on) R.string.state_detected else R.string.state_clear
            "moisture" -> if (on) R.string.state_wet else R.string.state_dry_sensor
            "lock" -> if (on) R.string.state_unlocked else R.string.state_locked
            "connectivity" -> if (on) R.string.state_connected else R.string.state_disconnected
            "problem", "safety", "smoke", "gas", "carbon_monoxide", "tamper" ->
                if (on) R.string.state_problem else R.string.state_ok
            else -> if (on) R.string.state_on else R.string.state_off
        }
        return str(id)
    }

    fun translate(context: Context, state: String): String = translate(state, context::getString)

    /** Home Assistant's raw state in words, or as it is when there are none for it. */
    internal fun translate(state: String, str: (Int) -> String): String {
        val id = when (state) {
            "on" -> R.string.state_on
            "off" -> R.string.state_off
            "open" -> R.string.state_open
            "closed" -> R.string.state_closed
            "opening" -> R.string.state_opening
            "closing" -> R.string.state_closing
            "locked" -> R.string.state_locked
            "unlocked" -> R.string.state_unlocked
            "locking" -> R.string.state_locking
            "unlocking" -> R.string.state_unlocking
            "jammed" -> R.string.state_jammed
            "home" -> R.string.state_home
            "not_home" -> R.string.state_not_home
            "playing" -> R.string.state_playing
            "paused" -> R.string.state_paused
            "idle" -> R.string.state_idle
            "standby" -> R.string.state_off
            "heat" -> R.string.state_heat
            "cool" -> R.string.state_cool
            "auto" -> R.string.state_auto
            "heat_cool" -> R.string.state_heat_cool
            "preheating" -> R.string.state_preheating
            "defrosting" -> R.string.state_defrosting
            "dry", "drying" -> R.string.state_dry
            "fan_only", "fan" -> R.string.state_fan
            "heating" -> R.string.state_heating
            "cooling" -> R.string.state_cooling
            "cleaning" -> R.string.state_cleaning
            "mowing" -> R.string.state_mowing
            "docked" -> R.string.state_docked
            "returning" -> R.string.state_returning
            "error" -> R.string.state_error
            "disarmed" -> R.string.state_disarmed
            "armed_home" -> R.string.state_armed_home
            "armed_away" -> R.string.state_armed_away
            "armed_night" -> R.string.state_armed_night
            "armed_vacation" -> R.string.state_armed_vacation
            "armed_custom_bypass" -> R.string.state_armed_custom
            "unavailable" -> R.string.state_unavailable
            "unknown" -> R.string.state_unknown
            "triggered" -> R.string.state_triggered
            "arming" -> R.string.state_arming
            "pending" -> R.string.state_pending
            "disarming" -> R.string.state_disarming
            else -> return state
        }
        return str(id)
    }

    /**
     * What the humidifier [s] does now. Null when that contradicts its state: switched from here, it
     * still has the action from before until Home Assistant answers.
     */
    internal fun humidifierAction(s: EntityState): String? =
        s.attributes.string("action")?.takeIf { (it == "off") == (s.state == "off") }

    /**
     * A humidifier's mode or what it does, in words. Integrations have modes of their own too, as raw
     * values: "super_dry" reads "Super dry".
     */
    internal fun humidifierWord(value: String, str: (Int) -> String): String = when (value) {
        "humidifying" -> str(R.string.state_humidifying)
        "drying" -> str(R.string.state_dehumidifying)
        "away" -> str(R.string.state_not_home)
        "baby" -> str(R.string.humidifier_mode_baby)
        "boost" -> str(R.string.humidifier_mode_boost)
        "comfort" -> str(R.string.humidifier_mode_comfort)
        "eco" -> str(R.string.humidifier_mode_eco)
        "normal" -> str(R.string.humidifier_mode_normal)
        "sleep" -> str(R.string.humidifier_mode_sleep)
        else -> translate(value, str).let { word ->
            if (word == value) value.replace('_', ' ').replaceFirstChar { it.uppercase() } else word
        }
    }

    private fun withUnit(state: String, unit: String?): String {
        val value = state.toDoubleOrNull()?.let(::formatNumber) ?: state
        return if (unit.isNullOrBlank()) value else "$value $unit"
    }

    /** [value], a temperature of the thermostat [s], with Home Assistant's unit; just ° while it isn't known. */
    fun temperature(value: Double, s: EntityState): String = temperature(formatNumber(value), s)

    fun temperature(value: String, s: EntityState): String = s.temperatureUnit?.let { "$value $it" } ?: "$value°"

    /**
     * Fewer decimals for bigger numbers: 0.123 → 0.12, 21.46 → 21.5, 1234.5 → 1 235. Halves round
     * away from zero, like Home Assistant's own number formatting.
     */
    fun formatNumber(value: Double, locale: Locale = Locale.getDefault(Locale.Category.FORMAT)): String {
        val format = NumberFormat.getNumberInstance(locale)
        format.roundingMode = RoundingMode.HALF_UP
        format.maximumFractionDigits = when {
            abs(value) >= 100 -> 0
            abs(value) >= 10 -> 1
            else -> 2
        }
        return format.format(value)
    }
}
