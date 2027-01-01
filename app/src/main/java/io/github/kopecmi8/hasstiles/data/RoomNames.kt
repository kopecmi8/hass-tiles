package io.github.kopecmi8.hasstiles.data

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Groups were called rooms up to 0.4.0, and widgets were saved with those names up to 0.9.3. They are
 * renamed once, when an updated app first reads its widgets ([RoomNamesMigration]), so that nothing
 * else has to know them, backups included.
 */
internal object RoomNames {
    private const val OLD_PREFIX = "hasstiles_room."

    /** A group's id as it is now. Widgets not drawn again since the update have the old one in their taps. */
    fun groupId(id: String): String =
        if (id.startsWith(OLD_PREFIX)) WidgetItem.GROUP_PREFIX + id.removePrefix(OLD_PREFIX) else id

    /**
     * The JSON [saved], a widget or an editor's draft of one, with the names of now wherever it has an
     * item. All else stays as it is, what this version doesn't know included.
     */
    fun renamed(saved: String): String {
        if ("room" !in saved) return saved
        val json = runCatching { HaJson.parseToJsonElement(saved) }.getOrNull() ?: return saved
        return renamed(json).let { if (it == json) saved else it.toString() }
    }

    private fun renamed(json: JsonElement): JsonElement = when (json) {
        is JsonArray -> JsonArray(json.map(::renamed))
        // The order of the fields stays. None of these names is an entity's id, which a member's settings are under.
        is JsonObject -> JsonObject(json.entries.associate { (name, value) ->
            when (name) {
                "entityId" -> name to if (value is JsonPrimitive && value.isString) JsonPrimitive(groupId(value.content)) else value
                "roomTile" -> "groupTile" to renamed(value)
                "roomSwitch" -> "groupSwitch" to value
                else -> name to renamed(value)
            }
        })
        else -> json
    }
}

/** Gives every saved widget, and every copy of one kept aside, the names of now ([RoomNames]). */
internal object RoomNamesMigration : DataMigration<Preferences> {
    private fun changes(saved: Preferences): Map<String, String> = saved.asMap().entries.mapNotNull { (key, value) ->
        (value as? String)?.let(RoomNames::renamed)?.takeIf { it != value }?.let { key.name to it }
    }.toMap()

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = changes(currentData).isNotEmpty()

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        changes(currentData).forEach { (key, value) -> this[stringPreferencesKey(key)] = value }
    }

    override suspend fun cleanUp() = Unit
}
