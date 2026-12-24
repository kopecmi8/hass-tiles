package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupIconAction
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.double
import java.util.Locale

/**
 * Sums a group up for its tile: how many of its lights are on, then its temperature and humidity,
 * like Home Assistant's area card, and the readings of its chips. The tile is lit, in the color of a light, only while one of its
 * lights is on.
 *
 * Its icon switches the group's lights (or the members set to be in the group's switch instead):
 * off when any is on, otherwise all on. The group's [GroupTile]
 * can hide the temperature, humidity or lights, or have the icon run a scene
 * or do nothing.
 */
object GroupPresenter {
    const val DEFAULT_ICON = "sofa-outline"

    /** [home] is whether Home Assistant is reached at home, for the chips' visibility conditions. */
    fun present(context: Context, item: WidgetItem, states: Map<String, EntityState>, home: Boolean?): Presentation =
        present(item, states, home, context::getString) { id, n -> context.resources.getQuantityString(id, n, n) }

    /** [present] with strings looked up by [str] and plurals by [plural], so it can be unit tested. */
    internal fun present(
        item: WidgetItem,
        states: Map<String, EntityState>,
        home: Boolean?,
        str: (Int) -> String,
        plural: (Int, Int) -> String,
    ): Presentation {
        val members = item.members.map { id -> id to states[id] }
        val shown = members.map { (id, s) -> EntityPresenter.present(WidgetItem(id), s, str) }

        // Only a light that is on lights the group up, in its color. Not everything an entity tile
        // lights up for: with a window open, the blinds up or a plug on, the group would look lit
        // while it is dark.
        val litBy = item.members.zip(shown).firstOrNull { (id, p) -> id.startsWith("light.") && p.highlight }?.second

        val tile = item.tile
        val summary = (
            listOfNotNull(lightsSummary(item, states, str, plural)) +
                readings(item, states, str).map { it.text } +
                item.chipMembers.filter { item.member(it).isShown(states, home) }.mapNotNull { chipReading(states[it], str) }
            ).joinToString(" · ")

        return Presentation(
            name = item.name?.takeIf { it.isNotBlank() } ?: str(R.string.group),
            // With nothing to sum up, how many entities it has; nothing at all if the user turned
            // the summary off.
            stateText = summary.ifEmpty { if (tile.hidesSome) "" else plural(R.plurals.settings_widget_entities, item.members.size) },
            icon = icon(item),
            color = litBy?.color ?: EntityPresenter.GRAY,
            active = litBy != null,
            tap = when (tile.iconAction) {
                GroupIconAction.LIGHTS -> lightsAction(groupSwitched(item, states), groupSwitchedOn(item, states))
                GroupIconAction.SCENE -> sceneAction(tile.scene)
                GroupIconAction.NONE -> TapAction.OpenApp
            },
            highlight = litBy != null,
        )
    }

    /** A temperature or humidity the group shows without a chip set for it, and the entity it is read from. */
    data class Reading(val entityId: String, val text: String)

    /**
     * The group's temperature and humidity, for its tile and as chips at the top of its sheet: the
     * first member that measures each, or the sensor picked for the tile, in the group or not. None
     * for what is hidden, or measured by one of the group's own chips, which show it themselves.
     */
    fun readings(context: Context, item: WidgetItem, states: Map<String, EntityState>): List<Reading> =
        readings(item, states, context::getString)

    internal fun readings(item: WidgetItem, states: Map<String, EntityState>, str: (Int) -> String): List<Reading> {
        val members = item.members.mapNotNull { states[it] }
        val chips = item.chipMembers.mapNotNull { states[it] }
        val tile = item.tile
        return listOfNotNull(
            if (chips.any(::readsTemperature)) null
            else when (tile.temperature) {
                null -> reading(members, "temperature", str) ?: climateTemperature(members)
                GroupTile.HIDDEN -> null
                else -> chosenReading(states[tile.temperature], str)
            },
            if (chips.any { measures(it, "humidity") }) null
            else when (tile.humidity) {
                null -> reading(members, "humidity", str)
                GroupTile.HIDDEN -> null
                else -> chosenReading(states[tile.humidity], str)
            },
        )
    }

    /**
     * What a chip in the group reads, for the group's tile and the chip: a thermostat's current
     * temperature, or the state of what the widget's own chips show by its state ([chipText]). None
     * for what they show by its name (a light, a scene), nor while there is nothing to read.
     */
    fun chipReading(context: Context, state: EntityState?): String? = chipReading(state, context::getString)

    internal fun chipReading(state: EntityState?, str: (Int) -> String): String? = when {
        state == null || state.state == "unavailable" || state.state == "unknown" -> null
        state.domain == "climate" -> currentTemperature(state)
        state.domain in NAMED_CHIP_DOMAINS -> null
        else -> EntityPresenter.stateText(state, str)
    }

    /**
     * What the group's sheet writes under its name: how many lights are on, as the readings are chips
     * there. With neither, what the tile says: how many entities it has, or nothing.
     */
    fun sheetStateText(context: Context, item: WidgetItem, states: Map<String, EntityState>, home: Boolean?): String =
        sheetStateText(item, states, home, context::getString) { id, n -> context.resources.getQuantityString(id, n, n) }

    internal fun sheetStateText(
        item: WidgetItem,
        states: Map<String, EntityState>,
        home: Boolean?,
        str: (Int) -> String,
        plural: (Int, Int) -> String,
    ): String = lightsSummary(item, states, str, plural)
        ?: if (item.chipMembers.isNotEmpty() || readings(item, states, str).isNotEmpty()) "" else present(item, states, home, str, plural).stateText

    /** How many of the group's lights are on; nothing without lights, or if the user turned it off. */
    private fun lightsSummary(item: WidgetItem, states: Map<String, EntityState>, str: (Int) -> String, plural: (Int, Int) -> String): String? {
        val lights = item.members.filter { it.substringBefore('.') == "light" }
        val on = lights.count { states[it]?.state == "on" }
        return when {
            !item.tile.showLights || lights.isEmpty() -> null
            on == 0 -> str(R.string.group_lights_off)
            else -> plural(R.plurals.group_lights_on, on)
        }
    }

    /**
     * The members the group's switch turns on ([WidgetItem.inGroupSwitch]: its lights, unless set
     * otherwise): not unavailable or unknown ones, which an entity's own tile doesn't switch either.
     * HA skips an unavailable light without a word, so its optimistic "on" would never be
     * corrected: no rollback, as the call succeeds, and no event, as nothing changed. A member
     * without a state yet stays in; nothing is shown optimistically for it.
     */
    fun groupSwitched(item: WidgetItem, states: Map<String, EntityState>): List<String> =
        item.members.filter { id ->
            item.inGroupSwitch(id) && states[id]?.state !in setOf("unavailable", "unknown")
        }

    /** The members the group's switch turns off: those of [groupSwitched] that are on. */
    fun groupSwitchedOn(item: WidgetItem, states: Map<String, EntityState>): List<String> =
        groupSwitched(item, states).filter { states[it]?.state == "on" }

    /**
     * The domain whose turn_on and turn_off switch [entityIds]: light for lights alone, as before
     * switches could be in; Home Assistant's own, which hands each its domain's, for a mix.
     */
    fun switchDomain(entityIds: List<String>): String =
        entityIds.map { it.substringBefore('.') }.distinct().singleOrNull() ?: "homeassistant"

    /**
     * [member] as the group shows it: without its own name, the one Home Assistant gives it without
     * the group's name in front, as Home Assistant's area cards do ("Kitchen ceiling light" in the
     * Kitchen shows as "Ceiling light").
     */
    fun shownMember(groupName: String?, member: WidgetItem, state: EntityState?): WidgetItem =
        if (member.name != null || state == null) member
        else withoutGroupName(state.friendlyName, groupName).takeIf { it != state.friendlyName }
            ?.let { member.copy(name = it) } ?: member

    /**
     * [name] without [groupName] in front, when a space, ": " or " - " follows it. Anything else
     * leaves the name whole: "Bedroom lamp" in "Bed", "Kitchen's lamp" or "Kitchen (main)" in
     * "Kitchen", and a name that is just the group's.
     */
    internal fun withoutGroupName(name: String, groupName: String?): String {
        val group = groupName?.trim().orEmpty()
        if (group.isEmpty() || !name.startsWith(group, ignoreCase = true)) return name
        val rest = GROUP_SEPARATOR.find(name.substring(group.length))?.groupValues?.get(1) ?: return name
        return if (rest.first().isLetterOrDigit()) rest.replaceFirstChar { it.titlecase(Locale.getDefault()) } else name
    }

    /** What may stand between a group's name and the rest of an entity's: a space, ": ", " - " and the like. */
    private val GROUP_SEPARATOR = Regex("""^(?::\s+|\s+(?:[-–—:·|]\s+)?)(\S.*)$""")

    /** The group's own icon, else its Home Assistant area's, else [DEFAULT_ICON]. */
    fun icon(item: WidgetItem): String =
        (item.icon?.takeIf { it.isNotBlank() } ?: item.areaIcon?.takeIf { it.isNotBlank() })?.removePrefix("mdi:") ?: DEFAULT_ICON

    /** Whether the group's icon does something: it has lights to switch, or a scene to run. */
    fun hasQuickAction(item: WidgetItem): Boolean = when (item.tile.iconAction) {
        GroupIconAction.LIGHTS -> item.members.any(item::inGroupSwitch)
        GroupIconAction.SCENE -> item.tile.scene != null
        GroupIconAction.NONE -> false
    }

    /** Runs [entityId], a scene or a script; both start with turn_on. */
    private fun sceneAction(entityId: String?): TapAction =
        entityId?.let { TapAction.Service(it.substringBefore('.'), "turn_on", entityIds = listOf(it)) } ?: TapAction.OpenApp

    private fun lightsAction(switchable: List<String>, on: List<String>): TapAction = when {
        on.isNotEmpty() -> TapAction.Service(switchDomain(on), "turn_off", optimisticState = "off", entityIds = on)
        switchable.isEmpty() -> TapAction.OpenApp
        else -> TapAction.Service(switchDomain(switchable), "turn_on", optimisticState = "on", entityIds = switchable)
    }

    /** Whether a chip of [s] shows a temperature or humidity, as the group does by itself ([readings]). */
    fun readsTemperatureOrHumidity(s: EntityState): Boolean = readsTemperature(s) || measures(s, "humidity")

    private fun readsTemperature(s: EntityState): Boolean = measures(s, "temperature") || currentTemperature(s) != null

    /** Whether [s] is a sensor of [deviceClass]. */
    private fun measures(s: EntityState, deviceClass: String): Boolean = s.domain == "sensor" && s.deviceClass == deviceClass

    /** What a thermostat measures; null for anything else, or one that doesn't say. */
    private fun currentTemperature(s: EntityState): String? =
        s.takeIf { it.domain == "climate" }?.attributes?.double("current_temperature")?.let { "${EntityPresenter.formatNumber(it)}°" }

    /** The first member sensor of [deviceClass] with a number, as its tile shows it. */
    private fun reading(members: List<EntityState>, deviceClass: String, str: (Int) -> String): Reading? =
        members.firstOrNull { measures(it, deviceClass) && it.state.toDoubleOrNull() != null }
            ?.let { Reading(it.entityId, EntityPresenter.stateText(it, str)) }

    /**
     * The reading of the sensor the user picked, as its tile shows it, or a thermostat's current
     * temperature; nothing while it has no number (unavailable, or no state yet).
     */
    private fun chosenReading(state: EntityState?, str: (Int) -> String): Reading? = when {
        state == null -> null
        state.domain == "climate" -> currentTemperature(state)
        state.state.toDoubleOrNull() == null -> null
        else -> EntityPresenter.stateText(state, str)
    }?.let { Reading(state!!.entityId, it) }

    /** Without a temperature sensor, the one a thermostat in the group measures. */
    private fun climateTemperature(members: List<EntityState>): Reading? =
        members.firstNotNullOfOrNull { s -> currentTemperature(s)?.let { Reading(s.entityId, it) } }
}

/** What a widget item shows: a group's summary, or its entity, [missing] if Home Assistant doesn't have it. */
fun presentItem(context: Context, item: WidgetItem, states: Map<String, EntityState>, home: Boolean?, missing: Boolean): Presentation =
    if (item.isGroup) GroupPresenter.present(context, item, states, home)
    else EntityPresenter.present(context, item, states[item.entityId], missing)

/** Whether tapping the item's icon (or the item itself, if set so) does something besides open it. */
fun hasQuickAction(item: WidgetItem): Boolean =
    if (item.isGroup) GroupPresenter.hasQuickAction(item) else EntityPresenter.hasQuickAction(item.entityId)
