package io.github.kopecmi8.hasstiles.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The file with the settings of all widgets, to load one by one on another phone or after
 * reinstalling. Each widget is in it just as the app saves it, and is read back by the same code
 * ([WidgetConfigStore.decode]), so there is one format to keep readable, not two.
 *
 * A file can be years old: what a version once wrote has to be read by every later one. The files in
 * `src/test/resources/backups` guard that; add one when the saved form of a widget changes, and never
 * change those there. The token and the server's addresses are never in it.
 */
object WidgetBackup {
    private const val APP = "hass-tiles"

    /** Raise it only when older versions would read the file wrong, not just without what they don't know. */
    private const val FORMAT = 1

    sealed interface Content {
        data class Widgets(val widgets: List<WidgetConfig>) : Content

        /** Made by a newer version of the app, in a format this one doesn't know. */
        data object TooNew : Content

        /** Some other file, or a damaged one. */
        data object NotBackup : Content
    }

    /**
     * The file with [widgets], each as it is saved. Not decoded first: what this version can't read
     * is kept too. One that isn't even JSON has nothing to read and is left out.
     */
    fun write(widgets: List<String>, appVersion: String?): String = BackupJson.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("app", APP)
            put("format", FORMAT)
            put("appVersion", appVersion)
            putJsonArray("widgets") { widgets.forEach { saved -> parse(saved)?.let { add(it) } } }
        },
    )

    fun read(text: String): Content {
        // Some editors put a byte order mark at the start of a file they save.
        val file = parse(text.removePrefix("\uFEFF")) ?: return Content.NotBackup
        val format = file.int("format")
        if (file.string("app") != APP || format == null) return Content.NotBackup
        if (format > FORMAT) return Content.TooNew
        val widgets = (file["widgets"] as? List<*>).orEmpty().filterIsInstance<JsonObject>()
            .map { WidgetConfigStore.decode(it.toString()).withoutRepeats() }
        return if (widgets.isEmpty()) Content.NotBackup else Content.Widgets(widgets)
    }

    /** A file changed by hand may have an entity twice on a widget or in a group, which no list can show. */
    private fun WidgetConfig.withoutRepeats(): WidgetConfig =
        copy(items = items.distinctBy { it.entityId }.map { it.copy(members = it.members.distinct()) })

    private fun parse(text: String): JsonObject? = runCatching { HaJson.parseToJsonElement(text) }.getOrNull() as? JsonObject

    private val BackupJson = Json { prettyPrint = true }
}
