package io.github.kopecmi8.hasstiles.fakeha.home

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** What service calls do to states, roughly as Home Assistant does it. An unknown service changes nothing. */
internal object Transitions {
    private val ON_OFF_DOMAINS = setOf("light", "switch", "fan", "input_boolean", "automation", "siren", "humidifier", "remote", "script")

    /** Home Assistant's vacuum `status` attribute for each state. */
    val VACUUM_STATUS = mapOf(
        "cleaning" to "Cleaning", "paused" to "Paused", "idle" to "Idle",
        "returning" to "Returning to dock", "docked" to "Charging",
    )

    /** Applies [service] to [s]; returns the new state, or null when it changes nothing. */
    fun apply(home: FakeHome, s: EntityState, service: String, data: JsonObject): EntityState? {
        val id = s.entityId
        val current = s.state
        fun set(state: String? = null, vararg attributes: Pair<String, JsonElement?>) =
            home.setState(id, state, attributes.associate { (k, v) -> k to (v ?: JsonNull) })

        return when (val domain = s.domain) {
            in ON_OFF_DOMAINS if service in setOf("toggle", "turn_on", "turn_off") -> {
                val on = when (service) {
                    "turn_on" -> true
                    "turn_off" -> false
                    else -> current != "on"
                }
                val attributes = mutableListOf<Pair<String, JsonElement?>>()
                if (domain == "light" && on && current != "on") {
                    // Back to the brightness and colour it had before it was switched off.
                    home.offLight.remove(id)?.forEach { (k, v) -> attributes += k to v }
                }
                if (domain == "light" && on) {
                    when {
                        "brightness" in data -> attributes += "brightness" to data["brightness"]
                        "brightness_pct" in data ->
                            attributes += "brightness" to JsonPrimitive(((data.number("brightness_pct") ?: 100.0) * 2.55).roundToInt())
                        dimmable(s) && s.attributes.number("brightness") == null && attributes.none { it.first == "brightness" } ->
                            attributes += "brightness" to JsonPrimitive(255)
                    }
                    for (key in listOf("rgb_color", "hs_color", "color_temp_kelvin", "color_temp")) {
                        if (key in data) attributes += key to data[key]
                    }
                }
                // Home Assistant reports an off light's brightness and colour as null; it keeps them to turn on with.
                if (domain == "light" && !on && current == "on") {
                    val levels = LIGHT_LEVELS.mapNotNull { k -> s.attributes[k]?.takeIf { it !is JsonNull }?.let { k to it } }
                    home.offLight[id] = levels.toMap()
                    levels.forEach { (k, _) -> attributes += k to JsonNull }
                }
                if (domain == "humidifier") attributes += humidifying(s, if (on) "on" else "off", s.attributes.number("humidity"))
                // A fan turns on at a speed and off at 0 %.
                if (domain == "fan" && "percentage" in s.attributes) {
                    val asked = data.number("percentage")
                    when {
                        !on -> attributes += "percentage" to JsonPrimitive(0)
                        asked != null && asked > 0 -> attributes += "percentage" to data["percentage"]
                        (s.attributes.number("percentage") ?: 0.0) <= 0.0 -> attributes += "percentage" to JsonPrimitive(100)
                    }
                }
                val result = set(if (on) "on" else "off", *attributes.toTypedArray())
                if (domain == "script" && on) home.later(id, "on", "off")
                result
            }
            "fan" if service == "set_percentage" -> {
                val percentage = data.number("percentage") ?: 0.0
                set(if (percentage > 0) "on" else "off", "percentage" to data["percentage"])
            }
            "cover" -> move(home, s, service.replace("_cover", ""), data.number("position"))
            "valve" -> move(home, s, service.replace("_valve", ""), data.number("position"))
            "lock" -> {
                val (moving, target) = when (service) {
                    "lock" -> "locking" to "locked"
                    "unlock" -> "unlocking" to "unlocked"
                    "open" -> "opening" to "open"
                    else -> return null
                }
                set(moving).also { home.later(id, moving, target) }
            }
            in setOf("button", "input_button") if service == "press" -> set(timestamp())
            "scene" if service == "turn_on" -> set(timestamp())
            "media_player" -> media(home, s, service, data)
            "vacuum" -> {
                val next = mapOf(
                    "start" to "cleaning", "clean_spot" to "cleaning", "clean_area" to "cleaning", "pause" to "paused",
                    "stop" to "idle", "return_to_base" to "returning", "turn_on" to "cleaning", "turn_off" to "docked",
                )
                when (service) {
                    "set_fan_speed" -> set(null, "fan_speed" to data["fan_speed"])
                    in next -> {
                        val state = next.getValue(service)
                        set(state, "status" to JsonPrimitive(VACUUM_STATUS.getValue(state))).also {
                            if (service == "return_to_base") {
                                home.later(id, "returning", "docked", mapOf("status" to JsonPrimitive(VACUUM_STATUS.getValue("docked"))))
                            }
                        }
                    }
                    else -> null
                }
            }
            "climate" -> when (service) {
                "set_temperature" -> {
                    val keys = listOf("temperature", "target_temp_low", "target_temp_high").filter { it in data }
                    val targets = keys.map { it to data[it] }
                    val mode = data.string("hvac_mode")
                    set(mode, *targets.toTypedArray(), *hvacAction(s, mode ?: current, JsonObject(s.attributes + data)).toTypedArray())
                }
                "set_hvac_mode" -> {
                    val mode = data.string("hvac_mode")
                    set(mode, *hvacAction(s, mode ?: current).toTypedArray())
                }
                "turn_on", "turn_off", "toggle" -> {
                    val on = when (service) {
                        "turn_on" -> true
                        "turn_off" -> false
                        else -> current == "off"
                    }
                    val modes = (s.attributes["hvac_modes"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.content }?.filter { it != "off" }.orEmpty()
                    val mode = if (on) modes.firstOrNull() ?: "heat" else "off"
                    set(mode, *hvacAction(s, mode).toTypedArray())
                }
                else -> null
            }
            "alarm_control_panel" -> when {
                service == "alarm_disarm" -> {
                    home.checkAlarmCode(id, data.string("code"))
                    set("disarmed")
                }
                service.startsWith("alarm_arm_") -> {
                    if (s.attributes["code_arm_required"] == JsonPrimitive(true)) home.checkAlarmCode(id, data.string("code"), arming = true)
                    set("arming").also { home.later(id, "arming", "armed_" + service.removePrefix("alarm_arm_")) }
                }
                service == "alarm_trigger" -> set("triggered")
                else -> null
            }
            "water_heater" if service == "set_temperature" -> set(null, "temperature" to data["temperature"])
            "humidifier" if service == "set_humidity" -> set(null, "humidity" to data["humidity"], *humidifying(s, current, data.number("humidity")).toTypedArray())
            "humidifier" if service == "set_mode" -> set(null, "mode" to data["mode"])
            "lawn_mower" -> {
                val state = mapOf(
                    "start_mowing" to "mowing", "pause" to "paused", "stop" to "idle", "dock" to "returning",
                )[service] ?: return null
                set(state).also { if (service == "dock") home.later(id, "returning", "docked") }
            }
            else -> null
        }
    }

    /** What a thermostat that tells it ([s]) does in [mode], with the targets in [targets]. */
    private fun hvacAction(s: EntityState, mode: String, targets: JsonObject = s.attributes): List<Pair<String, JsonElement>> {
        if ("hvac_action" !in s.attributes) return emptyList()
        val now = s.attributes.number("current_temperature")
        val target = targets.number("temperature")
        val cold = now != null && (targets.number("target_temp_low") ?: target)?.let { now < it } == true
        val hot = now != null && (targets.number("target_temp_high") ?: target)?.let { now > it } == true
        val action = when {
            mode == "off" -> "off"
            mode == "dry" -> "drying"
            mode == "fan_only" -> "fan"
            cold && mode != "cool" -> "heating"
            hot && mode != "heat" -> "cooling"
            else -> "idle"
        }
        return listOf("hvac_action" to JsonPrimitive(action))
    }

    /** What a humidifier that tells it ([s]) does when [state] with the target [humidity]. */
    private fun humidifying(s: EntityState, state: String, humidity: Double?): List<Pair<String, JsonElement>> {
        if ("action" !in s.attributes) return emptyList()
        val now = s.attributes.number("current_humidity")
        val dry = s.attributes.string("device_class") == "dehumidifier"
        val works = now != null && humidity != null && if (dry) now > humidity else now < humidity
        val action = if (state == "off") "off" else if (!works) "idle" else if (dry) "drying" else "humidifying"
        return listOf("action" to JsonPrimitive(action))
    }

    /** Covers and valves: open and close go through opening and closing; stop halts where they are. */
    private fun move(home: FakeHome, s: EntityState, action: String, position: Double?): EntityState? {
        val key = "current_position"
        val verb = if (action == "toggle") (if (s.state == "open" || s.state == "opening") "close" else "open") else action
        return when (verb) {
            // The moving state first: with --settle 0 the end state could otherwise come before it and be lost.
            "open" -> home.setState(s.entityId, "opening").also {
                home.later(s.entityId, "opening", "open", mapOf(key to JsonPrimitive(100)))
            }
            "close" -> home.setState(s.entityId, "closing").also {
                home.later(s.entityId, "closing", "closed", mapOf(key to JsonPrimitive(0)))
            }
            "stop" -> home.setState(s.entityId, if (s.attributes.number(key) == 0.0) "closed" else "open")
            "set_position" if position != null ->
                home.setState(s.entityId, if (position > 0) "open" else "closed", mapOf(key to JsonPrimitive(position.roundToInt())))
            else -> null
        }
    }

    private fun media(home: FakeHome, s: EntityState, service: String, data: JsonObject): EntityState? {
        val next = mapOf(
            "media_play" to "playing", "media_pause" to "paused", "media_stop" to "idle", "turn_off" to "off",
            "turn_on" to "idle", "media_play_pause" to if (s.state == "playing") "paused" else "playing",
        )
        val id = s.entityId
        return when (service) {
            "toggle" -> home.setState(id, if (s.state != "off") "off" else "idle")
            in next -> home.setState(id, next.getValue(service))
            "volume_set" -> home.setState(id, null, mapOf("volume_level" to (data["volume_level"] ?: JsonNull)))
            "volume_mute" -> home.setState(id, null, mapOf("is_volume_muted" to (data["is_volume_muted"] ?: JsonNull)))
            "media_next_track", "media_previous_track" -> {
                val title = s.attributes.string("media_title") ?: "Track"
                val mark = if (service == "media_next_track") " ›" else " ‹"
                home.setState(id, null, mapOf("media_title" to JsonPrimitive(title + mark)))
            }
            else -> null
        }
    }

    /** What an off light reports as null. */
    private val LIGHT_LEVELS = listOf("brightness", "color_mode", "hs_color", "rgb_color", "xy_color", "color_temp_kelvin", "color_temp")

    /** Whether a light has a brightness: any colour mode but on/off. */
    private fun dimmable(s: EntityState): Boolean {
        val modes = (s.attributes["supported_color_modes"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        return "brightness" in s.attributes || modes.any { it != "onoff" }
    }

    private fun timestamp() = isoTime(Instant.now())
}

private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxxx").withZone(ZoneOffset.UTC)

/** A time as Home Assistant writes it: 2026-12-21T10:00:00.000000+00:00. */
fun isoTime(at: Instant): String = ISO.format(at)
