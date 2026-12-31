package io.github.kopecmi8.hasstiles.widget

import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * An entity's attributes in words: which can be shown instead of its state, what they are called
 * and their value with its unit. Home Assistant sends attributes without units; its own frontend
 * has them in a table, of which this is the part worth showing. Any other unit or rounding is a
 * template sensor's job.
 */
object AttributeText {

    private val PERCENT = setOf(
        "humidity", "current_humidity", "target_humidity_low", "target_humidity_high", "percentage",
        "current_position", "current_tilt_position", "battery_level", "battery", "cloud_coverage",
    )
    /** In the unit Home Assistant is set to, a plain degree sign where it isn't known ([EntityPresenter.temperature]). */
    private val TEMPERATURES = setOf(
        "temperature", "current_temperature", "target_temp_high", "target_temp_low", "apparent_temperature", "dew_point",
    )
    /** A weather entity's attributes, and the one that has each one's unit. */
    private val WEATHER_UNITS = mapOf(
        "temperature" to "temperature_unit",
        "apparent_temperature" to "temperature_unit",
        "dew_point" to "temperature_unit",
        "pressure" to "pressure_unit",
        "wind_speed" to "wind_speed_unit",
        "wind_gust_speed" to "wind_speed_unit",
        "visibility" to "visibility_unit",
    )
    private val DEGREES = setOf("wind_bearing", "azimuth", "elevation")

    /**
     * [s]'s [attribute] as shown, e.g. "65 %", "21.5 °C" or "Heating"; null when it has none now
     * (a light's brightness while it is off), or it isn't one value.
     */
    internal fun text(s: EntityState, attribute: String, str: (Int) -> String): String? {
        val value = s.attributes[attribute] as? JsonPrimitive ?: return null
        if (value is JsonNull) return null
        // Switched off from here, a light still has what it had while on until Home Assistant answers.
        if (s.domain == "humidifier" && attribute == "action" && EntityPresenter.humidifierAction(s) == null) return null
        if (s.domain == "light" && s.state != "on" && attribute in setOf("brightness", "color_temp_kelvin", "effect")) return null
        if (!value.isString) {
            value.booleanOrNull?.let { return str(if (it) R.string.value_yes else R.string.value_no) }
            return value.doubleOrNull?.let { number(s, attribute, it) } ?: value.content
        }
        val content = value.content.trim().ifEmpty { return null }
        // Some integrations send a battery or a position as text.
        if (attribute in PERCENT) content.toDoubleOrNull()?.let { return number(s, attribute, it) }
        // What is playing is a title, not a state: a song called "home" stays so.
        if (s.domain == "media_player") return content
        if (s.domain == "humidifier" && attribute in HUMIDIFIER_NAMES) return EntityPresenter.humidifierWord(content, str)
        return dateTime(content) ?: EntityPresenter.translate(content, str)
    }

    private fun number(s: EntityState, attribute: String, value: Double): String {
        val number = EntityPresenter.formatNumber(value)
        return when {
            s.domain == "light" && attribute == "brightness" -> "${brightnessPercent(value)} %"
            attribute == "volume_level" -> "${(value * 100).roundToInt()} %"
            attribute in PERCENT -> "$number %"
            attribute.endsWith("_kelvin") -> "$number K"
            s.domain == "weather" && attribute in WEATHER_UNITS ->
                "$number ${s.attributes.string(WEATHER_UNITS.getValue(attribute)).orEmpty()}".trim()
            attribute in TEMPERATURES -> EntityPresenter.temperature(value, s)
            attribute in DEGREES -> "$number°"
            else -> number
        }
    }

    /** A light's brightness (0 to 255) in percent; a dim light isn't rounded down to 0 %, as in Home Assistant. */
    internal fun brightnessPercent(brightness: Double): Int =
        if (brightness <= 0) 0 else max((brightness / 2.55).roundToInt(), 1)

    /** A date or a time, as Home Assistant writes them, in the phone's time zone and format; null for any other text. */
    private fun dateTime(text: String): String? {
        if (!DATE.containsMatchIn(text)) return null
        val locale = Locale.getDefault(Locale.Category.FORMAT)
        val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale)
        return parsed { OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.systemDefault()).format(time) }
            ?: parsed { LocalDateTime.parse(text).format(time) }
            ?: parsed { LocalDate.parse(text).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)) }
    }

    private val DATE = Regex("""^\d{4}-\d{2}-\d{2}""")

    private fun parsed(format: () -> String): String? = try {
        format()
    } catch (_: DateTimeException) {
        null
    }

    // ---- which there are to pick from ----

    /** The attributes most worth showing of each kind of entity, the likeliest first. */
    private val COMMON = mapOf(
        "light" to listOf("brightness", "color_temp_kelvin", "effect"),
        "climate" to listOf(
            "temperature", "current_temperature", "target_temp_low", "target_temp_high", "current_humidity", "humidity",
            "hvac_action", "preset_mode", "fan_mode",
        ),
        "water_heater" to listOf("temperature", "current_temperature"),
        "humidifier" to listOf("humidity", "current_humidity", "mode", "action"),
        "fan" to listOf("percentage", "preset_mode"),
        "cover" to listOf("current_position", "current_tilt_position"),
        "valve" to listOf("current_position"),
        "media_player" to listOf("media_title", "media_artist", "media_album_name", "volume_level", "source"),
        "vacuum" to listOf("battery_level", "status", "fan_speed"),
        "weather" to listOf("temperature", "apparent_temperature", "humidity", "pressure", "wind_speed"),
        "sun" to listOf("next_rising", "next_setting", "elevation"),
    )

    /**
     * What the entity is or can do, how it looks in Home Assistant, or what is of no use on a widget;
     * and one called "state", which in [WidgetItem.stateContent] is the state itself.
     */
    private val HIDDEN = setOf(
        "access_token", "token", "assumed_state", "attribution", "code_arm_required", "code_format", "color_mode", "device_class",
        "editable", "entity_id", WidgetItem.STATE, "entity_picture", "entity_picture_local", "friendly_name", "frontend_stream_type",
        "gps_accuracy", "has_date", "has_time", "icon", "battery_icon", "id", "last_reset", "latitude", "longitude",
        "media_content_id", "media_content_type", "media_duration", "media_position", "media_position_updated_at",
        "mode", "reports_position", "restored", "state_class", "supported_features", "unit_of_measurement", "user_id",
    )

    /**
     * The attributes of [entityId] to pick from: the common ones of its kind it has, then its
     * others by name. Not lists (a thermostat's modes) or limits and steps, which don't change.
     * While it can't be told what it has (its state isn't known, it is unavailable, or a player is
     * off and keeps none), all the common ones are.
     */
    fun choices(entityId: String, s: EntityState?): List<String> {
        val domain = entityId.substringBefore('.')
        val attributes = s?.attributes ?: JsonObject(emptyMap())
        val missing = s == null || s.state == "unavailable" ||
            (domain == "media_player" && s.state in setOf("off", "standby", "idle", "unknown"))
        val common = COMMON[domain].orEmpty().filter { missing || it in attributes }
        val others = attributes.filter { (key, value) ->
            key !in HIDDEN && key !in common && value !is JsonArray && value !is JsonObject &&
                !key.startsWith("min_") && !key.startsWith("max_") && !key.endsWith("_step") && !key.endsWith("_unit")
        }.keys.sorted()
        return common + others
    }

    private val NAMES = mapOf(
        "brightness" to R.string.attribute_brightness,
        "color_temp_kelvin" to R.string.attribute_color_temp,
        "effect" to R.string.attribute_effect,
        "temperature" to R.string.attribute_temperature,
        "current_temperature" to R.string.attribute_current_temperature,
        "apparent_temperature" to R.string.attribute_apparent_temperature,
        "target_temp_low" to R.string.attribute_target_temp_low,
        "target_temp_high" to R.string.attribute_target_temp_high,
        "humidity" to R.string.attribute_humidity,
        "current_humidity" to R.string.attribute_current_humidity,
        "hvac_action" to R.string.attribute_hvac_action,
        "preset_mode" to R.string.attribute_preset_mode,
        "fan_mode" to R.string.attribute_fan_mode,
        "percentage" to R.string.attribute_percentage,
        "current_position" to R.string.attribute_position,
        "current_tilt_position" to R.string.attribute_tilt,
        "media_title" to R.string.attribute_media_title,
        "media_artist" to R.string.attribute_media_artist,
        "media_album_name" to R.string.attribute_media_album,
        "volume_level" to R.string.attribute_volume,
        "source" to R.string.attribute_source,
        "battery_level" to R.string.attribute_battery,
        "battery" to R.string.attribute_battery,
        "status" to R.string.attribute_status,
        "fan_speed" to R.string.attribute_fan_speed,
        "pressure" to R.string.attribute_pressure,
        "wind_speed" to R.string.attribute_wind_speed,
        "next_rising" to R.string.attribute_next_rising,
        "next_setting" to R.string.attribute_next_setting,
        "elevation" to R.string.attribute_elevation,
    )

    /** What the thermostat or humidifier is set to is called so, next to what it measures. */
    private val TARGETS = mapOf(
        "temperature" to R.string.attribute_target_temperature,
        "humidity" to R.string.attribute_target_humidity,
    )

    /** A humidifier's own; under these keys other entities have something else. */
    private val HUMIDIFIER_NAMES = mapOf(
        "mode" to R.string.attribute_mode,
        "action" to R.string.attribute_hvac_action,
    )

    /** What [entityId]'s [attribute] is called: in words if it is a known one, otherwise from its key ("linkquality" → "Linkquality"). */
    internal fun name(entityId: String, attribute: String, str: (Int) -> String): String {
        val domain = entityId.substringBefore('.')
        val target = TARGETS[attribute]?.takeIf { domain in setOf("climate", "water_heater", "humidifier") }
        val own = HUMIDIFIER_NAMES[attribute]?.takeIf { domain == "humidifier" }
        return (target ?: own ?: NAMES[attribute])?.let(str)
            ?: attribute.replace('_', ' ').trim().replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
}
