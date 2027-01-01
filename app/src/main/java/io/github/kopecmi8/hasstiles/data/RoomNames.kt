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

    /** The widget [saved] with the names of now. All else stays as it is, what this version doesn't know included. */
    fun renamed(saved: String): String {
        if ("room" !in saved) return saved
        val widget = runCatching { HaJson.parseToJsonElement(saved) }.getOrNull() as? JsonObject ?: return saved
        val items = widget["items"] as? JsonArray ?: return saved
        return JsonObject(widget + ("items" to JsonArray(items.map(::item)))).toString()
    }

    private fun item(item: JsonElement): JsonElement = item.mapFields { name, value ->
        when (name) {
            "entityId" -> name to if (value is JsonPrimitive && value.isString) JsonPrimitive(groupId(value.content)) else value
            "roomTile" -> "groupTile" to value
            "memberSettings" -> name to value.mapFields { member, settings ->
                member to settings.mapFields { setting, set -> (if (setting == "roomSwitch") "groupSwitch" else setting) to set }
            }
            else -> name to value
        }
    }

    /** This object with its fields changed by [change], in the same order; anything else as it is. */
    private fun JsonElement.mapFields(change: (String, JsonElement) -> Pair<String, JsonElement>): JsonElement =
        if (this is JsonObject) JsonObject(entries.associate { (name, value) -> change(name, value) }) else this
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
