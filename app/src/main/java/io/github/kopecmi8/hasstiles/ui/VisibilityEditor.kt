package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConnectionCondition
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateCondition
import io.github.kopecmi8.hasstiles.data.UnknownCondition
import io.github.kopecmi8.hasstiles.data.VisibilityCondition
import io.github.kopecmi8.hasstiles.data.allMet
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

/**
 * When an item shows: its conditions, each to edit or remove, and a button to add one. [entities]
 * are Home Assistant's, to pick a condition's entity from (also by its area, from [registry]) and to name it by; those of [sameDevice],
 * the item's own device, are offered first. Its heading is the section's around it. Inside a lazy
 * list, which drops what scrolls away, its condition's dialog goes outside it: [editing] hoisted,
 * [withDialog] off, and [VisibilityDialog] next to the list. A condition on an entity Home Assistant
 * doesn't have ([isMissing]) says so: it holds whatever it asks for.
 */
@Composable
internal fun VisibilitySection(
    conditions: List<VisibilityCondition>,
    onChange: (List<VisibilityCondition>) -> Unit,
    entities: Collection<EntityState>,
    registry: Registry = Registry(emptyMap()),
    sameDevice: List<String> = emptyList(),
    // -1 adds a new condition; saved, so the dialog stays open when the screen is rotated.
    editingState: MutableState<Int?> = rememberSaveable { mutableStateOf(null) },
    withDialog: Boolean = true,
    isMissing: (String) -> Boolean = { false },
) {
    val context = LocalContext.current
    val byId = remember(entities) { entities.associateBy { it.entityId } }
    var editing by editingState

    // As the dialog's other sections: fields, 12dp apart, each condition one, the first "Show when",
    // the next ones "and also", since all have to hold.
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (conditions.isEmpty()) {
            Text(
                stringResource(R.string.visibility_always),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        conditions.forEachIndexed { index, condition ->
            ConditionField(
                label = stringResource(if (index == 0) R.string.visibility_when else R.string.visibility_and),
                text = conditionText(context, condition, byId),
                onClick = if (condition is UnknownCondition) null else ({ editing = index }),
                onRemove = { onChange(conditions.filterIndexed { i, _ -> i != index }) },
                missing = listOf(condition).usesAny(isMissing),
            )
        }
        OutlinedButton(onClick = { editing = -1 }) {
            MdiIcon("plus", null, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.visibility_add))
        }
        if (conditions.isNotEmpty()) {
            Text(
                stringResource(R.string.visibility_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (withDialog) VisibilityDialog(editingState, conditions, onChange, entities, registry, sameDevice)
}

/** The dialog of the condition [editingState] says (-1 a new one), for [VisibilitySection]. */
@Composable
internal fun VisibilityDialog(
    editingState: MutableState<Int?>,
    conditions: List<VisibilityCondition>,
    onChange: (List<VisibilityCondition>) -> Unit,
    entities: Collection<EntityState>,
    registry: Registry = Registry(emptyMap()),
    sameDevice: List<String> = emptyList(),
) {
    val context = LocalContext.current
    var editing by editingState
    val byId = remember(entities) { entities.associateBy { it.entityId } }
    val server by remember { Settings.serverFlow(context) }.collectAsState(null)
    editing?.let { index ->
        val initial = conditions.getOrNull(index)
        ConditionDialog(
            initial = initial,
            entities = byId,
            registry = registry,
            sameDevice = sameDevice,
            connectionOffered = server?.let(::offersConnection) == true || initial is ConnectionCondition,
            onDismiss = { editing = null },
            onDone = { condition ->
                onChange(if (initial == null) conditions + condition else conditions.mapIndexed { i, c -> if (i == index) condition else c })
                editing = null
            },
        )
    }
}

/**
 * One condition, in words, as a field like the dialog's others: tapped, it opens for editing
 * ([onClick], none for one this version doesn't know); its cross removes it ([onRemove]).
 */
@Composable
private fun ConditionField(label: String, text: String, onClick: (() -> Unit)?, onRemove: () -> Unit, missing: Boolean) {
    Box {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            readOnly = true,
            maxLines = 3,
            label = { Text(label) },
            isError = missing,
            supportingText = if (missing) ({ Text(stringResource(R.string.condition_missing)) }) else null,
            trailingIcon = {
                IconButton(onClick = onRemove) { MdiIcon("close", stringResource(R.string.visibility_remove)) }
            },
            modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false },
        )
        if (onClick != null) {
            // Over all of it but its cross, so a keyboard or TalkBack opens it too.
            Box(
                Modifier
                    .matchParentSize()
                    .padding(top = 8.dp, end = 48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
            )
        }
    }
}

/**
 * Whether showing by home or away means anything: both addresses are set and differ, so the app
 * can be reaching either. With one address it is always the same one.
 */
internal fun offersConnection(server: ServerSettings): Boolean = server.tellsHomeFromAway

/** One condition in words: "Michal is Home or Work", "connected at home". */
internal fun conditionText(context: Context, condition: VisibilityCondition, states: Map<String, EntityState>): String =
    when (condition) {
        is StateCondition -> {
            val name = states[condition.entity]?.friendlyName ?: condition.entity
            val subject = condition.attribute?.let { "$name · $it" } ?: name
            val or = context.getString(R.string.condition_or)
            if (condition.state.isNotEmpty()) {
                context.getString(R.string.condition_summary_is, subject, condition.state.joinToString(or) { valueLabel(context, states[condition.entity], condition.attribute, it) })
            } else {
                context.getString(R.string.condition_summary_is_not, subject, condition.stateNot.joinToString(or) { valueLabel(context, states[condition.entity], condition.attribute, it) })
            }
        }
        is ConnectionCondition -> context.getString(if (condition.home) R.string.condition_summary_home else R.string.condition_summary_away)
        is UnknownCondition -> context.getString(R.string.condition_unknown)
    }

/**
 * Adds or changes one condition: first the entity it looks at (or the connection, if
 * [connectionOffered]), then whether it is or isn't which values, of its state or an attribute.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionDialog(
    initial: VisibilityCondition?,
    entities: Map<String, EntityState>,
    registry: Registry,
    sameDevice: List<String>,
    connectionOffered: Boolean,
    onDismiss: () -> Unit,
    onDone: (VisibilityCondition) -> Unit,
) {
    val context = LocalContext.current
    val initialState = initial as? StateCondition
    // Saved, so what was picked here stays when the screen is rotated.
    var connection by rememberSaveable { mutableStateOf(initial is ConnectionCondition) }
    var home by rememberSaveable { mutableStateOf((initial as? ConnectionCondition)?.home ?: true) }
    var entityId by rememberSaveable { mutableStateOf(initialState?.entity) }
    var picking by rememberSaveable { mutableStateOf(initial == null) }
    var attribute by rememberSaveable { mutableStateOf(initialState?.attribute) }
    var negate by rememberSaveable { mutableStateOf(initialState != null && initialState.state.isEmpty() && initialState.stateNot.isNotEmpty()) }
    val values = rememberSaveable(saver = StringListSaver) {
        mutableStateListOf(*(initialState?.let { it.state + it.stateNot }.orEmpty()).toTypedArray())
    }
    var query by rememberSaveable { mutableStateOf("") }
    var other by rememberSaveable { mutableStateOf("") }
    var attributesOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.condition_title)) },
        text = {
            // Picking, the entity list scrolls by itself under the search field, which stays in view.
            val scroll = if (picking) Modifier else Modifier.verticalScroll(rememberScrollState())
            Column(scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (picking) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.condition_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Every match, not just the first few: a list that ends early looks like all there is.
                    val candidates = remember(entities, registry, query) { conditionCandidates(entities.values, query, registry) }
                    // The item's own device first: it is most often shown by another entity of it.
                    val (near, rest) = remember(candidates, sameDevice) {
                        val own = sameDevice.toSet()
                        candidates.partition { it.entityId in own }
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                        if (connectionOffered && query.isBlank()) {
                            item(key = "connection") {
                                PickRow(stringResource(R.string.condition_connection), stringResource(R.string.condition_connection_pick_help)) {
                                    connection = true
                                    entityId = null
                                    picking = false
                                }
                            }
                        }
                        if (near.isNotEmpty()) {
                            item(key = "same_device") { PickHeader(stringResource(R.string.condition_same_device)) }
                        }
                        items(near, key = { it.entityId }) { entity ->
                            PickRow(entity.friendlyName, entity.entityId) {
                                if (entity.entityId != entityId) {
                                    attribute = null
                                    values.clear()
                                }
                                connection = false
                                entityId = entity.entityId
                                picking = false
                            }
                        }
                        if (near.isNotEmpty() && rest.isNotEmpty()) {
                            item(key = "other_entities") { PickHeader(stringResource(R.string.condition_other_entities)) }
                        }
                        items(rest, key = { it.entityId }) { entity ->
                            PickRow(entity.friendlyName, entity.entityId) {
                                if (entity.entityId != entityId) {
                                    attribute = null
                                    values.clear()
                                }
                                connection = false
                                entityId = entity.entityId
                                picking = false
                            }
                        }
                    }
                } else {
                    val id = entityId
                    val entity = id?.let { entities[it] }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (connection) stringResource(R.string.condition_connection) else entity?.friendlyName ?: id.orEmpty(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (!connection && id != null) {
                                Text(id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        TextButton(onClick = { picking = true }) { Text(stringResource(R.string.condition_change)) }
                    }
                    if (connection) {
                        Column(Modifier.selectableGroup()) {
                            listOf(true to R.string.condition_home, false to R.string.condition_away).forEach { (value, label) ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .selectable(selected = home == value, role = Role.RadioButton) { home = value },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = home == value, onClick = null)
                                    Spacer(Modifier.width(12.dp))
                                    Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                        Text(
                            stringResource(R.string.condition_connection_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (id != null) {
                        val attributes = remember(entity) { attributeChoices(entity) }
                        if (attributes.isNotEmpty() || attribute != null) {
                            Box {
                                TextButton(onClick = { attributesOpen = true }) {
                                    Text(attribute?.let { stringResource(R.string.condition_attribute, it) } ?: stringResource(R.string.condition_state))
                                    MdiIcon("menu-down", null, size = 18.dp)
                                }
                                DropdownMenu(expanded = attributesOpen, onDismissRequest = { attributesOpen = false }) {
                                    (listOf<String?>(null) + attributes).forEach { choice ->
                                        DropdownMenuItem(
                                            text = { Text(choice?.let { stringResource(R.string.condition_attribute, it) } ?: stringResource(R.string.condition_state)) },
                                            onClick = {
                                                if (choice != attribute) values.clear()
                                                attribute = choice
                                                attributesOpen = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !negate, onClick = { negate = false }, label = { Text(stringResource(R.string.condition_is)) })
                            FilterChip(selected = negate, onClick = { negate = true }, label = { Text(stringResource(R.string.condition_is_not)) })
                        }
                        Text(
                            stringResource(R.string.condition_values_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val choices = remember(entity, attribute, entities) {
                            attribute?.let { attributeValueChoices(entity, it) } ?: stateChoices(entity, id, entities.values)
                        }
                        val shown = (choices + values).distinct()
                        val labels = remember(shown, entity, attribute) { valueLabels(shown) { valueLabel(context, entity, attribute, it) } }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            shown.forEach { value ->
                                val selected = value in values
                                FilterChip(
                                    selected = selected,
                                    onClick = { if (selected) values.remove(value) else values.add(value) },
                                    label = { Text(labels.getValue(value), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = other,
                                onValueChange = { other = it },
                                label = { Text(stringResource(R.string.condition_other_value)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                enabled = other.isNotBlank(),
                                onClick = {
                                    // Typed as the app shows it ("Idle", a door's "Open"), it is the value it stands for.
                                    val value = typedValue(other, shown) { valueLabel(context, entity, attribute, it) }
                                    if (values.none { it.equals(value, ignoreCase = true) }) values.add(value)
                                    other = ""
                                },
                            ) { Text(stringResource(R.string.condition_add_value)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val id = entityId
            TextButton(
                enabled = !picking && (connection || (id != null && values.isNotEmpty())),
                onClick = {
                    val condition = if (connection || id == null) {
                        ConnectionCondition(home)
                    } else {
                        val list = values.toList()
                        StateCondition(id, attribute, state = if (negate) emptyList() else list, stateNot = if (negate) list else emptyList())
                    }
                    onDone(condition)
                },
            ) { Text(stringResource(R.string.condition_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * [value] as the widget shows it: a binary sensor's by its kind ("Open", "Detected"), others' in
 * words where the app has them ("Idle"), an attribute's as it is but for known states.
 */
internal fun valueLabel(context: Context, entity: EntityState?, attribute: String?, value: String): String =
    if (attribute == null && entity?.domain == "binary_sensor" && value in BINARY_STATES) {
        EntityPresenter.binarySensorText(entity.copy(state = value), context::getString)
    } else {
        EntityPresenter.translate(context, value)
    }

private val BINARY_STATES = setOf("on", "off")

/** Each of [values] by [label], with the value itself after the ones that would read the same ("Off (standby)"). */
internal fun valueLabels(values: List<String>, label: (String) -> String): Map<String, String> {
    val labels = values.associateWith(label)
    val repeated = labels.values.groupingBy { it.lowercase() }.eachCount().filterValues { it > 1 }.keys
    return labels.mapValues { (value, text) -> if (text.lowercase() in repeated && !text.equals(value, ignoreCase = true)) "$text ($value)" else text }
}

/**
 * What a value typed in stands for: one of [offered] it is (any case), else the one shown as it
 * ([label]), else as typed.
 */
internal fun typedValue(typed: String, offered: List<String>, label: (String) -> String): String {
    val text = typed.trim()
    return offered.firstOrNull { it.equals(text, ignoreCase = true) }
        ?: offered.firstOrNull { label(it).equals(text, ignoreCase = true) }
        ?: text
}

/** A heading in the entity list. */
@Composable
private fun PickHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

/** A choice in the entity list: [title] with [subtitle] under it. */
@Composable
private fun PickRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Keeps an item's conditions, as edited in a dialog, when the screen is rotated. */
internal val VisibilitySaver = Saver<List<VisibilityCondition>, String>(
    save = { HaJson.encodeToString(it) },
    restore = { runCatching { HaJson.decodeFromString<List<VisibilityCondition>>(it) }.getOrNull() },
)

/** Keeps the values picked in the condition's dialog when the screen is rotated. */
// Not listSaver: it saves an empty list as nothing, and values cleared would come back on rotation.
internal val StringListSaver = Saver<SnapshotStateList<String>, ArrayList<String>>(
    save = { ArrayList(it) },
    restore = { mutableStateListOf(*it.toTypedArray()) },
)

/** Whether any of these conditions looks at an entity Home Assistant doesn't have. */
internal fun List<VisibilityCondition>.usesAny(isMissing: (String) -> Boolean): Boolean = any { it.entityIds.any(isMissing) }

/** What the eye in an item's row says: whether the item shows now, and whether a condition [isBroken]. */
internal data class VisibilityMark(val shownNow: Boolean, val isBroken: Boolean)

/**
 * The eye for an item with these conditions, decided as the widget does ([allMet]); null when it
 * always shows. A condition on an entity Home Assistant doesn't have is ignored, and marked.
 */
internal fun List<VisibilityCondition>.mark(states: Map<String, EntityState>, home: Boolean?, isMissing: (String) -> Boolean): VisibilityMark? =
    if (isEmpty()) null else VisibilityMark(shownNow = allMet(states, home), isBroken = usesAny(isMissing))

/**
 * An item's row in a list: its state, after a small eye when it shows only sometimes ([visibility]),
 * crossed out while it is hidden. Its dialog says when; the row keeps to one line, as without
 * conditions. An entity Home Assistant doesn't have ([missing]) has its state in the error color.
 * The eye is in it when a condition looks at such an entity; one used elsewhere ([usesMissing]: in
 * an action, a group) has an alert.
 */
@Composable
internal fun StateAndVisibility(state: String, visibility: VisibilityMark?, missing: Boolean = false, usesMissing: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (visibility != null) {
            val shown = visibility.shownNow
            MdiIcon(
                if (shown) "eye-outline" else "eye-off-outline",
                stringResource(
                    when {
                        visibility.isBroken -> if (shown) R.string.visibility_missing_shown else R.string.visibility_missing_hidden
                        else -> if (shown) R.string.visibility_shown_now else R.string.visibility_hidden_now
                    }
                ),
                size = 16.dp,
                tint = when {
                    visibility.isBroken -> MaterialTheme.colorScheme.error
                    shown -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(6.dp))
        }
        if (usesMissing) {
            MdiIcon("alert-circle-outline", stringResource(R.string.uses_missing), size = 16.dp, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(6.dp))
        }
        if (state.isNotEmpty()) {
            Text(
                state, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (missing) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        }
    }
}
