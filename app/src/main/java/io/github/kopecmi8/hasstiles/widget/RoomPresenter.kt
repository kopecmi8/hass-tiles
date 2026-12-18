package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.double

/**
 * Sums a room up for its tile: how many of its lights are on, then its temperature and humidity,
 * like Home Assistant's area card. The tile takes the color of a light that is on, or of a sensor
 * in the room that wants attention (an open window, a leak).
 *
 * Its icon switches the room's lights: off when any is on, otherwise all on.
 */
object RoomPresenter {
    const val DEFAULT_ICON = "sofa-outline"

    /** Lights, and binary sensors, which an entity tile highlights only when they want attention. */
    private val TINTING_DOMAINS = setOf("light", "binary_sensor")

    fun present(context: Context, item: WidgetItem, states: Map<String, EntityState>): Presentation =
        present(item, states, context::getString) { id, n -> context.resources.getQuantityString(id, n, n) }

    /** [present] with strings looked up by [str] and plurals by [plural], so it can be unit tested. */
    internal fun present(
        item: WidgetItem,
        states: Map<String, EntityState>,
        str: (Int) -> String,
        plural: (Int, Int) -> String,
    ): Presentation {
        val members = item.members.map { id -> id to states[id] }
        val shown = members.map { (id, s) -> EntityPresenter.present(WidgetItem(id), s, str) }
        val lights = members.filter { (id, _) -> id.substringBefore('.') == "light" }
        val lightsOn = lights.filter { (_, s) -> s?.state == "on" }

        // A light that is on gives the room its color, or else a sensor that wants attention (an open
        // window, a leak). Not everything an entity tile lights up for: a room with its blinds open
        // or a plug on would glow all day.
        val highlighted = item.members.zip(shown).filter { (id, p) -> p.highlight && id.substringBefore('.') in TINTING_DOMAINS }
        val attention = (highlighted.firstOrNull { (id, _) -> id.startsWith("light.") } ?: highlighted.firstOrNull())?.second

        val summary = listOfNotNull(
            when {
                lights.isEmpty() -> null
                lightsOn.isEmpty() -> str(R.string.room_lights_off)
                else -> plural(R.plurals.room_lights_on, lightsOn.size)
            },
            reading(members, "temperature", str) ?: climateTemperature(members),
            reading(members, "humidity", str),
        ).joinToString(" · ")

        return Presentation(
            name = item.name?.takeIf { it.isNotBlank() } ?: str(R.string.room),
            stateText = summary.ifEmpty { plural(R.plurals.settings_widget_entities, item.members.size) },
            icon = item.icon?.takeIf { it.isNotBlank() }?.removePrefix("mdi:") ?: DEFAULT_ICON,
            color = attention?.color ?: EntityPresenter.GRAY,
            active = attention != null,
            tap = lightsAction(lights.map { it.first }, lightsOn.map { it.first }),
            highlight = attention != null,
        )
    }

    /** Whether the room's icon does something: it has lights to switch. */
    fun hasQuickAction(item: WidgetItem): Boolean = item.members.any { it.startsWith("light.") }

    private fun lightsAction(lights: List<String>, on: List<String>): TapAction = when {
        lights.isEmpty() -> TapAction.OpenApp
        on.isNotEmpty() -> TapAction.Service("light", "turn_off", optimisticState = "off", entityIds = on)
        else -> TapAction.Service("light", "turn_on", optimisticState = "on", entityIds = lights)
    }

    /** The first member sensor of [deviceClass] with a number, as its tile shows it. */
    private fun reading(members: List<Pair<String, EntityState?>>, deviceClass: String, str: (Int) -> String): String? =
        members.firstNotNullOfOrNull { (_, s) ->
            s?.takeIf { it.domain == "sensor" && it.deviceClass == deviceClass && it.state.toDoubleOrNull() != null }
        }?.let { EntityPresenter.stateText(it, str) }

    /** Without a temperature sensor, the one a thermostat in the room measures. */
    private fun climateTemperature(members: List<Pair<String, EntityState?>>): String? =
        members.firstNotNullOfOrNull { (_, s) -> s?.takeIf { it.domain == "climate" }?.attributes?.double("current_temperature") }
            ?.let { "${EntityPresenter.formatNumber(it)}°" }
}

/** What a widget item shows: a room's summary, or its entity. */
fun presentItem(context: Context, item: WidgetItem, states: Map<String, EntityState>): Presentation =
    if (item.isRoom) RoomPresenter.present(context, item, states) else EntityPresenter.present(context, item, states[item.entityId])

/** Whether tapping the item's icon (or the item itself, if set so) does something besides open it. */
fun hasQuickAction(item: WidgetItem): Boolean =
    if (item.isRoom) RoomPresenter.hasQuickAction(item) else EntityPresenter.hasQuickAction(item.entityId)
