package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.glance.state.GlanceStateDefinition
import io.github.kopecmi8.hasstiles.data.ActionType
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.Reachability
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * What the widgets are drawn from, as it was at one moment. Not a data class: comparing all the
 * states would cost more than it saves, [looks] tells whether a widget would look different.
 */
class WidgetStates(
    val states: Map<String, EntityState>,
    /** Entities Home Assistant doesn't have ([StateRepository.missing]). */
    val missing: Set<String> = emptySet(),
    /** Whether Home Assistant is reached at home ([ConnectionPlace.home]). */
    val home: Boolean? = null,
    /** Home Assistant can't be reached: the states are the last known ones and shown without color. */
    val offline: Boolean = false,
) {
    /** [item] as the widget shows it: a color would claim that a light is on now, which nobody knows offline. */
    fun present(context: Context, item: WidgetItem): Presentation {
        val p = presentItem(context, item, states, home, item.stateEntityId in missing)
        return if (offline) p.copy(color = EntityPresenter.GRAY, active = false, highlight = false) else p
    }

    /**
     * Everything about a widget with [config] that depends on the states, or on whether the token is rejected: two of these that are equal
     * draw the same widget, with the same taps, in the language the phone has
     * at the time. Has to cover whatever [HassTilesWidget] reads from them.
     */
    fun looks(context: Context, config: WidgetConfig, tokenRejected: Boolean = false, time: Long = System.currentTimeMillis()): Any = listOf(
        config,
        // The place for another tile goes a day after the widget was added.
        config.isNew(time),
        // The widget says so instead of showing its items.
        tokenRejected,
        offline,
        // How much text fits a small tile depends on it, see [shrunkLayout].
        context.resources.configuration.fontScale,
        // And how many chips fit a line on this too.
        context.resources.configuration.boldText,
        config.items.filter { it.isShown(states, home) }.map { item ->
            // Taps that run another entity depend on its state too.
            val targets = listOf(item.effectiveTapAction, item.effectiveIconAction)
                .filter { it.action == ActionType.RUN_ENTITY }.mapNotNull { it.target }
            Triple(
                present(context, item),
                GroupPresenter.iconEntityName(item, states),
                targets.map { EntityPresenter.quickActionOf(it, states[it]) to states[it]?.friendlyName },
            )
        },
    )

    companion object {
        fun current() = WidgetStates(
            StateRepository.states.value, StateRepository.missing.value, ConnectionPlace.home.value, Reachability.offline.value,
        )
    }
}

/**
 * Hands the current [WidgetStates] to Glance each time a widget is told to update, so an update draws
 * it exactly once also where Glance draws it by itself ([WidgetDrawer]). Nothing is stored.
 */
object WidgetStatesDefinition : GlanceStateDefinition<WidgetStates> {
    private val store = object : DataStore<WidgetStates> {
        override val data: Flow<WidgetStates> = flow { emit(WidgetStates.current()) }
        override suspend fun updateData(transform: suspend (t: WidgetStates) -> WidgetStates) = WidgetStates.current()
    }

    override suspend fun getDataStore(context: Context, fileKey: String): DataStore<WidgetStates> = store

    /** Glance deletes this file with the widget; it never exists. */
    override fun getLocation(context: Context, fileKey: String): File = File(context.filesDir, "$fileKey.unused")
}
