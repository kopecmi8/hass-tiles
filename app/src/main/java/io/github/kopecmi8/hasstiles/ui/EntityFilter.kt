package io.github.kopecmi8.hasstiles.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.ha.Registry

/** The kinds of entity the lists for adding entities can be narrowed to, in the order they are offered. */
internal enum class EntityType(@param:StringRes val label: Int, vararg val domains: String) {
    LIGHTS(R.string.type_lights, "light"),
    SWITCHES(R.string.type_switches, "switch", "input_boolean"),
    CLIMATE(R.string.type_climate, "climate", "fan", "humidifier", "water_heater"),
    COVERS(R.string.type_covers, "cover"),
    SECURITY(R.string.type_security, "lock", "alarm_control_panel", "siren", "camera"),
    MEDIA(R.string.type_media, "media_player", "remote"),
    VACUUMS(R.string.type_vacuums, "vacuum", "lawn_mower"),
    SCENES(R.string.type_scenes, "scene", "script"),
    AUTOMATIONS(R.string.type_automations, "automation"),
    BUTTONS(R.string.type_buttons, "button", "input_button"),
    SENSORS(R.string.type_sensors, "sensor", "binary_sensor", "weather"),

    /** Whatever none of the others has. */
    OTHER(R.string.type_other);

    companion object {
        private val byDomain = entries.flatMap { type -> type.domains.map { it to type } }.toMap()

        fun of(domain: String): EntityType = byDomain[domain] ?: OTHER
    }
}

/** What a list for adding entities is narrowed to: a [type], an [area] by its id ([NO_AREA] for entities in none), both or nothing. */
internal data class EntityFilter(val type: EntityType? = null, val area: String? = null) {
    val isActive: Boolean get() = type != null || area != null

    fun matches(entity: EntityState, registry: Registry): Boolean =
        (type == null || EntityType.of(entity.domain) == type) &&
            (area == null || registry.entities[entity.entityId]?.areaId.orEmpty() == area)

    /** This without an area [registry] doesn't have, as while it loads or when the area was deleted: nothing would be in it. */
    fun knownIn(registry: Registry): EntityFilter =
        if (area == null || registry.areas.any { it.id == area } || (area == NO_AREA && registry.areas.isNotEmpty())) this else copy(area = null)

    companion object {
        const val NO_AREA = ""

        /** Keeps the filter when the screen is rotated. */
        val Saver: Saver<EntityFilter, Any> = listSaver(
            save = { listOf(it.type?.name, it.area) },
            restore = { (type, area) -> EntityFilter(EntityType.entries.firstOrNull { it.name == type }, area) },
        )
    }
}

/**
 * The search field of a list for adding entities, with the filters under it only while they are of
 * use: while it has the focus or some text, or a filter is on. The rest of the time the
 * list keeps their room. The cross and Back, before it leaves the screen, end the search with
 * [onClose]. The filter picked is to be kept then, and to be [filter] again from [onOpen] on:
 * once the field is tapped or typed in. A keyboard's focus only passing through opens nothing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntitySearchBar(
    label: String,
    query: String,
    onQuery: (String) -> Unit,
    filter: EntityFilter,
    onFilter: (EntityFilter) -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    all: List<EntityState>?,
    registry: Registry,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    var areasOpen by remember { mutableStateOf(false) }
    val inputMode = LocalInputModeManager.current
    val presses = remember { MutableInteractionSource() }
    val open by rememberUpdatedState(onOpen)
    // A field that has the focus already gains none when tapped.
    LaunchedEffect(presses) { presses.interactions.collect { if (it is PressInteraction.Press) open() } }
    val idle = query.isBlank() && !filter.isActive
    // The field keeps the focus when its keyboard is closed; with nothing searched, that ends the search.
    val keyboardOpen = WindowInsets.isImeVisible
    LaunchedEffect(keyboardOpen, areasOpen) {
        if (fieldFocused && !keyboardOpen && !areasOpen && idle) onClose()
    }
    BackHandler(enabled = !idle, onBack = onClose)
    // The focus of a filter counts too: from a keyboard it moves there from the field.
    Column(
        Modifier.onFocusChanged {
            focused = it.hasFocus
            if (it.hasFocus && inputMode.inputMode == InputMode.Touch) onOpen()
        },
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                onOpen()
                onQuery(it)
            },
            interactionSource = presses,
            label = { Text(label) },
            leadingIcon = { MdiIcon("magnify", null) },
            trailingIcon = if (focused || !idle) {
                { IconButton(onClick = onClose) { MdiIcon("close", stringResource(R.string.cancel)) } }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .onFocusChanged { fieldFocused = it.isFocused },
        )
        AnimatedVisibility(visible = all != null && (focused || !idle)) {
            EntityFilterRow(
                filter,
                {
                    onFilter(it)
                    // What the filter found needs the keyboard's room; nothing found is no longer searched.
                    if (query.isBlank()) {
                        keyboard?.hide()
                        if (!it.isActive) focusManager.clearFocus()
                    }
                },
                all.orEmpty(), registry, areasOpen, { areasOpen = it },
            )
        }
    }
}

/**
 * The filters of a list for adding entities, in one line to scroll sideways: a menu of areas, if
 * Home Assistant has any, and the types there are among [all]. Tapping the picked type again, or
 * the crossed-out funnel, takes the filter off.
 */
@Composable
private fun EntityFilterRow(
    filter: EntityFilter,
    onChange: (EntityFilter) -> Unit,
    all: List<EntityState>,
    registry: Registry,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
) {
    val types = remember(all) { all.mapTo(mutableSetOf()) { EntityType.of(it.domain) }.sorted() }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (filter.isActive) {
            IconButton(onClick = { onChange(EntityFilter()) }) { MdiIcon("filter-remove-outline", stringResource(R.string.filter_clear)) }
        }
        if (registry.areas.isNotEmpty()) Box {
            FilterChip(
                selected = filter.area != null,
                onClick = { onMenu(true) },
                label = {
                    Text(
                        when (filter.area) {
                            null -> stringResource(R.string.filter_area)
                            EntityFilter.NO_AREA -> stringResource(R.string.filter_no_area)
                            else -> registry.areas.firstOrNull { it.id == filter.area }?.name.orEmpty()
                        },
                    )
                },
                trailingIcon = { MdiIcon("menu-down", null, size = 18.dp) },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenu(false) }) {
                @Composable
                fun choice(area: String?, label: String) = DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onMenu(false)
                        onChange(filter.copy(area = area))
                    },
                    trailingIcon = if (filter.area == area) ({ MdiIcon("check", null) }) else null,
                )
                choice(null, stringResource(R.string.filter_all_areas))
                registry.areas.forEach { choice(it.id, it.name) }
                choice(EntityFilter.NO_AREA, stringResource(R.string.filter_no_area))
            }
        }
        types.forEach { type ->
            FilterChip(
                selected = filter.type == type,
                onClick = { onChange(filter.copy(type = type.takeIf { it != filter.type })) },
                label = { Text(stringResource(type.label)) },
            )
        }
    }
}

/** Why a list for adding entities is empty. */
@Composable
internal fun noResults(query: String, filter: EntityFilter): String = when {
    !filter.isActive -> stringResource(R.string.configure_no_results, query.trim())
    query.isBlank() -> stringResource(R.string.filter_no_results)
    else -> stringResource(R.string.filter_no_results_for, query.trim())
}
