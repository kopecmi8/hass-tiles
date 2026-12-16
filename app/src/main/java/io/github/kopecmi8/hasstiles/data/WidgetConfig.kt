package io.github.kopecmi8.hasstiles.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable
enum class ItemStyle { TILE, CHIP }

/** What tapping a tile (or chip) does: open the control sheet, or the quick action (toggle, run, press). */
@Serializable
enum class TapMode { CONTROLS, QUICK }

/**
 * One entity placed on a widget. [name] and [icon] override what Home Assistant reports.
 * [tap] null follows the style: a tile opens its controls (its icon does the quick action), a chip
 * does the quick action straight away.
 */
@Serializable
data class WidgetItem(
    val entityId: String,
    val style: ItemStyle = ItemStyle.TILE,
    val name: String? = null,
    val icon: String? = null,
    val tap: TapMode? = null,
) {
    val defaultTap: TapMode get() = if (style == ItemStyle.CHIP) TapMode.QUICK else TapMode.CONTROLS
    val tapMode: TapMode get() = tap ?: defaultTap
}

@Serializable
data class WidgetConfig(
    val title: String? = null,
    val items: List<WidgetItem> = emptyList(),
)

private val Context.widgetStore by preferencesDataStore(name = "widgets")

/** Each widget placed on the home screen has its own list of entities, keyed by its appWidgetId. */
object WidgetConfigStore {
    private const val PREFIX = "widget_"
    private fun key(appWidgetId: Int) = stringPreferencesKey("$PREFIX$appWidgetId")

    private fun decode(raw: String?): WidgetConfig =
        raw?.let { runCatching { HaJson.decodeFromString<WidgetConfig>(it) }.getOrNull() } ?: WidgetConfig()

    fun flow(context: Context, appWidgetId: Int): Flow<WidgetConfig> =
        context.applicationContext.widgetStore.data
            .map { decode(it[key(appWidgetId)]) }
            .distinctUntilChanged()

    suspend fun get(context: Context, appWidgetId: Int): WidgetConfig = flow(context, appWidgetId).first()

    suspend fun save(context: Context, appWidgetId: Int, config: WidgetConfig) {
        context.applicationContext.widgetStore.edit { it[key(appWidgetId)] = HaJson.encodeToString(config) }
    }

    suspend fun delete(context: Context, appWidgetIds: IntArray) {
        context.applicationContext.widgetStore.edit { prefs -> appWidgetIds.forEach { prefs.remove(key(it)) } }
    }

    /** Every entity shown on any widget that is still on the home screen. */
    fun allEntityIdsFlow(context: Context): Flow<Set<String>> {
        val app = context.applicationContext
        return app.widgetStore.data
            .map { prefs ->
                val placed = placedWidgetIds(app)
                prefs.asMap().entries
                    .filter { (k, _) -> k.name.startsWith(PREFIX) && k.name.removePrefix(PREFIX).toIntOrNull() in placed }
                    .flatMap { (_, v) -> decode(v as? String).items.map(WidgetItem::entityId) }
                    .toSet()
            }
            .distinctUntilChanged()
    }

    suspend fun allEntityIds(context: Context): Set<String> = allEntityIdsFlow(context).first()

    /** The widgets currently on the home screen with their settings, for the app's widget list. */
    fun placedConfigsFlow(context: Context): Flow<List<Pair<Int, WidgetConfig>>> {
        val app = context.applicationContext
        return app.widgetStore.data
            .map { prefs -> placedWidgetIds(app).sorted().map { id -> id to decode(prefs[key(id)]) } }
            .distinctUntilChanged()
    }

    fun placedWidgetIds(context: Context): Set<Int> =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, HassTilesWidgetReceiver::class.java))
            .toSet()
}
