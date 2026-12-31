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
 * Sums a group up for its tile: how many of its lights are on, then the readings of its chips, then
 * its temperature and humidity, like Home Assistant's area card. The tile is lit, in the color of a
 * light, only while one of its lights is on.
 *
 * Its icon switches the group's lights (or the members set to be in the group's switch instead):
 * off when any is on, otherwise all on. The group's [GroupTile]
 * can hide the temperature, humidity or lights, or have the icon run another entity
 * or do nothing.
 *
 * A group with a main entity ([GroupTile.main]) shows that one's state instead of the summary, before
 * the readings of its chips, with its color and, without an icon of the group's own, its icon.
 */
object GroupPresenter {
    const val DEFAULT_ICON = "sofa-outline"

    /**
     * [home] is whether Home Assistant is reached at home, for the chips' visibility conditions, and
     * [missing] whether it doesn't have the group's main entity.
     */
    fun present(context: Context, item: WidgetItem, states: Map<String, EntityState>, home: Boolean?, missing: Boolean = false): Presentation =
        present(item, states, home, context::getString, missing) { id, n -> context.resources.getQuantityString(id, n, n) }

    /** [present] with strings looked up by [str] and plurals by [plural], so it can be unit tested. */
    internal fun present(
        item: WidgetItem,
        states: Map<String, EntityState>,
        home: Boolean?,
        str: (Int) -> String,
        missing: Boolean = false,
        plural: (Int, Int) -> String,
    ): Presentation {
        val tile = item.tile
        val name = item.name?.takeIf { it.isNotBlank() } ?: str(R.string.group)
        val chips = if (!tile.showReadings) emptyList()
        else shownChips(item, states, home).filter { it.entityId != tile.main }.mapNotNull { chipReading(it, item.member(it.entityId).shownContent, str) }
        val tap = tapAction(item, states)
        tile.main?.let { main ->
            val p = EntityPresenter.present(WidgetItem(main), states[main], str, missing)
            return p.copy(
                name = name,
                stateText = (listOf(p.stateText).filter { it.isNotEmpty() } + chips).joinToString(" · "),
                icon = ownIcon(item)?.takeUnless { missing } ?: p.icon,
                // As on its own tile, so not while its state is unknown.
                tap = if (tile.iconAction == GroupIconAction.MAIN && tile.iconEntity != null) (p.tap as? TapAction.Service)?.copy(entityIds = listOf(main)) ?: TapAction.OpenApp else tap,
            )
        }

        val lit = litColor(item, states)
        val summary = (
            listOfNotNull(lightsSummary(item, states, str, plural)) +
                // What the user chose to see comes first, in the group's order.
                chips +
                readings(item, states, home, str)
            ).joinToString(" · ")

        return Presentation(
            name = name,
            // With nothing to sum up, how many entities it has; nothing at all if the user turned
            // the summary off.
            stateText = summary.ifEmpty { if (tile.hidesSome) "" else plural(R.plurals.settings_widget_entities, item.members.size) },
            icon = icon(item),
            color = lit ?: EntityPresenter.GRAY,
            active = lit != null,
            tap = tap,
            highlight = lit != null,
        )
    }

    /** What tapping the group's icon does now, as set; opens the group when there is nothing to run. */
    private fun tapAction(item: WidgetItem, states: Map<String, EntityState>): TapAction = when (item.tile.iconAction) {
        GroupIconAction.LIGHTS -> lightsAction(groupSwitched(item, states), groupSwitchedOn(item, states))
        GroupIconAction.SCENE -> sceneAction(item.tile.scene)
        GroupIconAction.MAIN, GroupIconAction.ENTITY ->
            item.tile.iconEntity?.let { EntityPresenter.quickActionOf(it, states[it]) } ?: TapAction.OpenApp
        GroupIconAction.NONE -> TapAction.OpenApp
    }

    /**
     * The color of the first of the group's lights that is on, for its tile and its switch; null while
     * none is. Only a light lights the group up, not everything an entity tile lights up for: with a
     * window open, the blinds up or a plug on, the group would look lit while it is dark.
     */
    fun litColor(item: WidgetItem, states: Map<String, EntityState>): Int? =
        item.members.filter { it.startsWith("light.") }.firstNotNullOfOrNull { id ->
            EntityPresenter.present(WidgetItem(id), states[id], str = { "" }).takeIf { it.highlight }?.color
        }

    /** The group's chips that show now, by their conditions. */
    private fun shownChips(item: WidgetItem, states: Map<String, EntityState>, home: Boolean?): List<EntityState> =
        item.chipMembers.filter { item.member(it).isShown(states, home) }.mapNotNull { states[it] }

    /**
     * The group's temperature and humidity, without a chip set for them: from the first member that
     * measures each, or the sensor picked for the tile, in the group or not. None for what is turned
     * off. A chip shows its reading itself, so none is taken from one, nor from another member while
     * a chip reads the same; a chip hidden by its conditions, or with nothing to read, leaves it to them.
     */
    private fun readings(item: WidgetItem, states: Map<String, EntityState>, home: Boolean?, str: (Int) -> String): List<String> {
        val rows = (item.members - item.chipMembers.toSet()).mapNotNull { states[it] }
        val chips = shownChips(item, states, home).filter { chipReading(it, item.member(it.entityId).shownContent, str) != null }
        /** Whether a chip reads what [measures] says its entity measures: by default, or as what it is set to show. */
        fun reads(chip: EntityState, climateAttribute: String, measures: (EntityState) -> Boolean): Boolean {
            val content = item.member(chip.entityId).shownContent ?: return measures(chip)
            return if (chip.domain == "climate") climateAttribute in content && AttributeText.text(chip, climateAttribute, str) != null
            else WidgetItem.STATE in content && measures(chip)
        }
        fun reading(choice: String?, onChip: (EntityState) -> Boolean, first: () -> String?): String? = when (choice) {
            null -> if (chips.any(onChip)) null else first()
            GroupTile.HIDDEN -> null
            else -> if (choice in item.chipMembers) null else chosenReading(states[choice], str)
        }
        return listOfNotNull(
            reading(item.tile.temperature, { reads(it, "current_temperature", ::readsTemperature) }) { reading(rows, "temperature", str) ?: climateTemperature(rows) },
            reading(item.tile.humidity, { chip -> reads(chip, "current_humidity") { measures(it, "humidity") } }) { reading(rows, "humidity", str) },
        )
    }

    /**
     * What a chip in the group reads, for the group's tile and the chip: a thermostat's current
     * temperature, or the state of what the widget's own chips show by its state ([chipText]). None
     * for what they show by its name (a light, a scene), nor while there is nothing to read. One set
     * to show something else ([content], its [WidgetItem.shownContent]) reads just that, or nothing
     * while the attributes it is set to have no value.
     */
    fun chipReading(context: Context, state: EntityState?, content: List<String>?): String? = chipReading(state, content, context::getString)

    internal fun chipReading(state: EntityState?, content: List<String>?, str: (Int) -> String): String? = when {
        state == null || state.state == "unavailable" -> null
        content != null -> content
            .filter { if (it == WidgetItem.STATE) state.state != "unknown" else AttributeText.text(state, it, str) != null }
            .takeIf { it.isNotEmpty() }?.let { EntityPresenter.contentText(state, it, str) }?.takeIf { it.isNotBlank() }
        state.state == "unknown" -> null
        state.domain == "climate" -> currentTemperature(state)
        state.domain in NAMED_CHIP_DOMAINS -> null
        // An empty text helper has an empty state.
        else -> EntityPresenter.stateText(state, str).takeIf { it.isNotBlank() }
    }

    /**
     * What the group's sheet writes under its name: what the tile says, but for the readings of the
     * group's chips, which are right below it; or the state of its main entity.
     */
    fun sheetStateText(context: Context, item: WidgetItem, states: Map<String, EntityState>, home: Boolean?, missing: Boolean): String =
        sheetStateText(item, states, home, context::getString, missing) { id, n -> context.resources.getQuantityString(id, n, n) }

    internal fun sheetStateText(
        item: WidgetItem,
        states: Map<String, EntityState>,
        home: Boolean?,
        str: (Int) -> String,
        missing: Boolean = false,
        plural: (Int, Int) -> String,
    ): String = item.tile.main?.let { EntityPresenter.present(WidgetItem(it), states[it], str, missing).stateText }
        ?: (listOfNotNull(lightsSummary(item, states, str, plural)) + readings(item, states, home, str)).joinToString(" · ")
            .ifEmpty { if (item.chipMembers.isNotEmpty()) "" else present(item, states, home, str, plural = plural).stateText }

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
    fun icon(item: WidgetItem): String = ownIcon(item) ?: DEFAULT_ICON

    private fun ownIcon(item: WidgetItem): String? =
        item.iconName ?: item.areaIcon?.takeIf { it.isNotBlank() }?.removePrefix("mdi:")

    /** Whether the group's icon does something: it has lights to switch, or an entity to run. */
    fun hasQuickAction(item: WidgetItem): Boolean = when (item.tile.iconAction) {
        GroupIconAction.LIGHTS -> item.members.any(item::inGroupSwitch)
        GroupIconAction.SCENE -> item.tile.scene != null
        GroupIconAction.MAIN, GroupIconAction.ENTITY -> item.tile.iconEntity?.let(EntityPresenter::hasQuickAction) == true
        GroupIconAction.NONE -> false
    }

    /** The name of the one entity the icon of [item]'s tile runs, for asking before it: the group's name wouldn't say what is about to move. */
    fun iconEntityName(item: WidgetItem, states: Map<String, EntityState>): String? =
        item.tile.iconEntity?.let { item.member(it).name?.ifBlank { null } ?: states[it]?.friendlyName ?: it }

    /** Runs [entityId], a scene or a script; both start with turn_on. */
    private fun sceneAction(entityId: String?): TapAction =
        entityId?.let { TapAction.Service(it.substringBefore('.'), "turn_on", entityIds = listOf(it)) } ?: TapAction.OpenApp

    private fun lightsAction(switchable: List<String>, on: List<String>): TapAction = when {
        on.isNotEmpty() -> TapAction.Service(switchDomain(on), "turn_off", optimisticState = "off", entityIds = on)
        switchable.isEmpty() -> TapAction.OpenApp
        else -> TapAction.Service(switchDomain(switchable), "turn_on", optimisticState = "on", entityIds = switchable)
    }

    private fun readsTemperature(s: EntityState): Boolean = measures(s, "temperature") || currentTemperature(s) != null

    /** Whether [s] is a sensor of [deviceClass]. */
    private fun measures(s: EntityState, deviceClass: String): Boolean = s.domain == "sensor" && s.deviceClass == deviceClass

    /** What a thermostat measures; null for anything else, or one that doesn't say. */
    private fun currentTemperature(s: EntityState): String? =
        s.takeIf { it.domain == "climate" }?.attributes?.double("current_temperature")?.let { EntityPresenter.temperature(it, s) }

    /** The first member sensor of [deviceClass] with a number, as its tile shows it. */
    private fun reading(members: List<EntityState>, deviceClass: String, str: (Int) -> String): String? =
        members.firstOrNull { measures(it, deviceClass) && it.state.toDoubleOrNull() != null }
            ?.let { EntityPresenter.stateText(it, str) }

    /**
     * The reading of the sensor the user picked, as its tile shows it, or a thermostat's current
     * temperature; nothing while it has no number (unavailable, or no state yet).
     */
    private fun chosenReading(state: EntityState?, str: (Int) -> String): String? = when {
        state == null -> null
        state.domain == "climate" -> currentTemperature(state)
        state.state.toDoubleOrNull() == null -> null
        else -> EntityPresenter.stateText(state, str)
    }

    /** Without a temperature sensor, the one a thermostat in the group measures. */
    private fun climateTemperature(members: List<EntityState>): String? = members.firstNotNullOfOrNull(::currentTemperature)
}

/** What a widget item shows: a group, or its entity; [missing] if Home Assistant doesn't have [WidgetItem.stateEntityId]. */
fun presentItem(context: Context, item: WidgetItem, states: Map<String, EntityState>, home: Boolean?, missing: Boolean): Presentation =
    if (item.isGroup) GroupPresenter.present(context, item, states, home, missing)
    else EntityPresenter.present(context, item, states[item.entityId], missing)

/** Whether tapping the item's icon (or the item itself, if set so) does something besides open it. */
fun hasQuickAction(item: WidgetItem): Boolean =
    if (item.isGroup) GroupPresenter.hasQuickAction(item) else EntityPresenter.hasQuickAction(item.entityId)
