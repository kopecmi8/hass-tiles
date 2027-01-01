package io.github.kopecmi8.hasstiles.data

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * What widgets saved up to 0.9.3 have otherwise than now: groups with the names from 0.4.0 and older,
 * when they were rooms, and a temperature and a humidity of each group's tile instead of
 * [GroupTile.showReadings]. They are updated once, when an updated app first reads its widgets
 * ([OldWidgetsMigration]), so that nothing else has to know the old form, backups included.
 */
internal object OldWidgets {
    private const val OLD_PREFIX = "hasstiles_room."

    /** What a group's tile had instead of [GroupTile.showReadings]: null for the first such sensor in the group, [HIDDEN], or the one picked. */
    private val READINGS = setOf("temperature", "humidity")
    private const val HIDDEN = "none"

    /** One of these is in everything that has something to update. */
    private val OLD_NAMES = listOf("room") + READINGS.map { "\"$it\"" }

    /** A group's id as it is now. Widgets not drawn again since the update have the old one in their taps. */
    fun groupId(id: String): String =
        if (id.startsWith(OLD_PREFIX)) WidgetItem.GROUP_PREFIX + id.removePrefix(OLD_PREFIX) else id

    /**
     * The JSON [saved], a widget or an editor's draft of one, in the form of now wherever it has an
     * item. All else stays as it is, what this version doesn't know included.
     */
    fun updated(saved: String): String {
        if (OLD_NAMES.none { it in saved }) return saved
        val json = runCatching { HaJson.parseToJsonElement(saved) }.getOrNull() ?: return saved
        return updated(json).let { if (it == json) saved else it.toString() }
    }

    private fun updated(json: JsonElement): JsonElement = when (json) {
        is JsonArray -> JsonArray(json.map(::updated))
        // The order of the fields stays. None of these names is an entity's id, which a member's settings are under.
        is JsonObject -> withShowReadings(JsonObject(json.entries.associate { (name, value) ->
            when (name) {
                "entityId" -> name to if (value is JsonPrimitive && value.isString) JsonPrimitive(groupId(value.content)) else value
                "roomTile" -> "groupTile" to updated(value)
                "roomSwitch" -> "groupSwitch" to value
                else -> name to updated(value)
            }
        }))
        else -> json
    }

    /**
     * [group] with one setting for all its tile's readings: off when both the temperature and the
     * humidity were. A sensor picked for one, as could be done up to 0.6, is a chip first in the group,
     * which shows it in the same places. Not one from the group that has conditions: they are about its
     * row, and it stays just that.
     */
    private fun withShowReadings(group: JsonObject): JsonObject {
        val tile = group["groupTile"] as? JsonObject ?: return group
        if (READINGS.none { it in tile }) return group
        val choices = READINGS.map { (tile[it] as? JsonPrimitive)?.contentOrNull }
        val newTile = JsonObject(mapOf("showReadings" to JsonPrimitive(choices.any { it != HIDDEN })) + (tile - READINGS))

        val members = (group["members"] as? JsonArray).orEmpty()
        val settings = (group["memberSettings"] as? JsonObject).orEmpty()
        fun settingsOf(id: String) = (settings[id] as? JsonObject).orEmpty()
        val chips = choices.filterNotNull().distinct().filter { id ->
            id != HIDDEN && (JsonPrimitive(id) !in members || (settingsOf(id)["visibility"] as? JsonArray).isNullOrEmpty())
        }
        if (chips.isEmpty()) return JsonObject(group + ("groupTile" to newTile))
        return JsonObject(
            group + mapOf(
                "members" to JsonArray(chips.map(::JsonPrimitive).filter { it !in members } + members),
                "memberSettings" to JsonObject(settings + chips.associateWith { JsonObject(settingsOf(it) + ("style" to JsonPrimitive("CHIP"))) }),
                "groupTile" to newTile,
            ),
        )
    }
}

/** Gives every saved widget, and every copy of one kept aside, the form of now ([OldWidgets]). */
internal object OldWidgetsMigration : DataMigration<Preferences> {
    private fun changes(saved: Preferences): Map<String, String> = saved.asMap().entries.mapNotNull { (key, value) ->
        (value as? String)?.let(OldWidgets::updated)?.takeIf { it != value }?.let { key.name to it }
    }.toMap()

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = changes(currentData).isNotEmpty()

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        changes(currentData).forEach { (key, value) -> this[stringPreferencesKey(key)] = value }
    }

    override suspend fun cleanUp() = Unit
}
