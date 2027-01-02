package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ActionType
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.OldWidgets
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.Presentation
import io.github.kopecmi8.hasstiles.widget.GroupPresenter
import io.github.kopecmi8.hasstiles.widget.TapAction
import io.github.kopecmi8.hasstiles.widget.chipText
import io.github.kopecmi8.hasstiles.widget.withOwnName
import kotlinx.coroutines.launch

/**
 * A group in a sheet over the home screen, opened by tapping its tile: its summary with a switch
 * for its lights (or the members set to be in it), its chips, then the rest of its entities as rows,
 * with their own names, icons and taps. Tapping one
 * opens its own controls in the same sheet (or does its quick action, if set so); back returns to
 * the group. The pencil opens the group's editor, which comes back here when done.
 */
class GroupControlActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_GROUP)?.let(OldWidgets::groupId)
        val members = intent.getStringArrayExtra(EXTRA_MEMBERS)?.toList()
        if (id == null || members == null) {
            finish()
            return
        }
        val fromIntent = WidgetItem(id, name = intent.getStringExtra(EXTRA_NAME), icon = intent.getStringExtra(EXTRA_ICON), members = members)

        // Opening this is the user interacting with the app, so live updates may (re)start; they
        // bring the members' states. Fetch them too, for when live updates are off.
        LiveUpdateService.start(this)
        members.take(MAX_REFRESHED).forEach { entityId ->
            lifecycleScope.launch { HaCommands.refresh(applicationContext, entityId) }
        }

        // The saved group has its members' settings, and is current if the widget isn't redrawn yet.
        lifecycleScope.launch {
            val saved = WidgetConfigStore.findGroup(this@GroupControlActivity, id)
            val group = saved?.second ?: fromIntent
            // The sensors the header shows that aren't members, the entities members' taps run and what
            // the members' visibility looks at.
            (group.entityIds - members.toSet()).forEach { entityId ->
                launch { HaCommands.refresh(applicationContext, entityId) }
            }
            setContent {
                HassTilesTheme {
                    ConfirmationHost {
                        GroupSheet(
                            group,
                            onDismiss = ::finish,
                            onEdit = saved?.let { (appWidgetId, _) ->
                                {
                                    startActivity(ConfigureActivity.editGroupIntent(this@GroupControlActivity, appWidgetId, id))
                                    finish()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_GROUP = "room"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_ICON = "icon"
        private const val EXTRA_MEMBERS = "members"
        /** A group with more members than that gets the rest from the live connection only. */
        private const val MAX_REFRESHED = 20

        fun intent(context: Context, group: WidgetItem): Intent =
            Intent(context, GroupControlActivity::class.java)
                // A distinct URI per group, so the widget's tap intents don't replace one another.
                .setData("hasstiles://room/${group.entityId}".toUri())
                .putExtra(EXTRA_GROUP, group.entityId)
                .putExtra(EXTRA_NAME, group.name)
                .putExtra(EXTRA_ICON, GroupPresenter.icon(group))
                .putExtra(EXTRA_MEMBERS, group.members.toTypedArray())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

@Composable
private fun GroupSheet(group: WidgetItem, onDismiss: () -> Unit, onEdit: (() -> Unit)?) {
    val context = LocalContext.current
    val states by StateRepository.states.collectAsState()
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    // The main entity opened by the header, which shows it in the group's color, not by its row.
    var fromHeader by rememberSaveable { mutableStateOf(false) }

    TileSheet(onDismiss) {
        when (val entityId = opened) {
            null -> GroupContent(group, states, onOpen = { entityId, header ->
                opened = entityId
                fromHeader = header
            }, onEdit = onEdit)
            else -> {
                BackHandler { opened = null }
                val openHa = remember(entityId) { haMoreInfoIntent(context, entityId) }
                val member = GroupPresenter.shownMember(group.name, group.member(entityId), states[entityId])
                    .let { if (fromHeader) it.copy(color = GroupPresenter.mainColor(group)) else it }
                EntityControlContent(member, openHa, onDismiss, onBack = { opened = null })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupContent(group: WidgetItem, states: Map<String, EntityState>, onOpen: (entityId: String, header: Boolean) -> Unit, onEdit: (() -> Unit)?) {
    val context = LocalContext.current
    val switched = GroupPresenter.groupSwitched(group, states)
    val switchedOn = GroupPresenter.groupSwitchedOn(group, states)
    val confirmations = LocalConfirmations.current
    // Members whose visibility conditions don't hold now are left out; the summary still counts them.
    val home by ConnectionPlace.home.collectAsState()
    val missing by StateRepository.missing.collectAsState()
    val shown = group.members.filter { group.member(it).isShown(states, home) }
    val (chips, rows) = shown.partition { group.member(it).style == ItemStyle.CHIP }
    val main = group.tile.main
    val p = GroupPresenter.present(context, group, states, home, missing = main in missing)
    val stateText = GroupPresenter.sheetStateText(context, group, states, home, missing = main in missing)
    val switchColor = Color(GroupPresenter.litColor(group, states) ?: EntityPresenter.GRAY)

    // The name and the switch stay in place; the chips and the rows scroll under them.
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A small pencil right after the name, away from the switch so it isn't hit by mistake.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // The state is the main entity's, so tapping it opens that one, which needn't have a row.
            Row(
                Modifier.weight(1f, fill = false).let { m -> if (main != null) m.clip(RoundedCornerShape(24.dp)).clickable { onOpen(main, true) }.padding(end = 12.dp) else m },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TileIcon(p, size = 48.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(p.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (stateText.isNotEmpty()) {
                        // Not all of a main entity's long text: the header doesn't scroll, and the rows need room.
                        Text(stateText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    MdiIcon("pencil", stringResource(R.string.group_edit), size = 18.dp, tint = MaterialTheme.colorScheme.outline)
                }
            }
        }
        if (switched.isNotEmpty()) {
            // The group's lights, or those set to be in it: off when any is on, like the tile's icon.
            Switch(
                checked = switchedOn.isNotEmpty(),
                colors = SwitchDefaults.colors(
                    checkedTrackColor = switchColor,
                    checkedThumbColor = Color.White,
                    checkedBorderColor = Color.Transparent,
                ),
                onCheckedChange = { on ->
                    val targets = if (on) switched else switchedOn
                    // Asks first if a member it switches is set so.
                    confirmations.run(
                        group,
                        Trigger(
                            p.name, targets, GroupPresenter.switchDomain(targets), if (on) "turn_on" else "turn_off",
                            optimisticState = if (on) "on" else "off",
                        ),
                    )
                },
            )
        }
    }
    val list = rememberLazyListState()
    HorizontalDivider(color = if (list.canScrollBackward) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
    LazyColumn(state = list, contentPadding = PaddingValues(bottom = sheetBottomPadding())) {
        item(key = "chips") {
            if (chips.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chips.forEach { entityId ->
                        val state = states[entityId]
                        MemberChip(GroupPresenter.shownMember(group.name, group.member(entityId), state), group.member(entityId).name, state, states, entityId in missing, onOpen = { onOpen(entityId, false) })
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else {
                Spacer(Modifier.height(8.dp))
            }
        }
        items(rows, key = { "row_$it" }) { entityId ->
            val state = states[entityId]
            MemberRow(GroupPresenter.shownMember(group.name, group.member(entityId), state), state, states, entityId in missing, showButton = group.showsRowButton(entityId), onOpen = { onOpen(entityId, false) })
        }
    }
}

/** What tapping a [member] of the group, shown as [p], does; [states] has those of the entities it can run instead. */
private class MemberTaps(
    private val member: WidgetItem,
    private val p: Presentation,
    private val states: Map<String, EntityState>,
    private val confirmations: Confirmations,
    private val onOpen: () -> Unit,
) {
    val quick = p.tap as? TapAction.Service

    // Every trigger (the icon, the row, its button, a chip) goes through the sheet's
    // confirmations, which ask first if set so; a cancelled one reports onDone(false).
    fun runQuick(onDone: suspend (Boolean) -> Unit = {}) {
        quick?.let {
            confirmations.run(
                member, Trigger(p.name, listOf(member.entityId), it.domain, it.service, optimisticState = it.optimisticState), onDone,
            )
        }
    }

    /** Runs [target]'s quick action, asking first if set so; false if it can't be run now. */
    private fun runEntity(target: String): Boolean {
        val targetState = states[target]
        val action = EntityPresenter.quickActionOf(target, targetState) ?: return false
        confirmations.run(
            member,
            Trigger(targetState?.friendlyName ?: target, listOf(target), action.domain, action.service, optimisticState = action.optimisticState),
        )
        return true
    }

    /** What tapping does as [action] says, or null when it does nothing. */
    fun onTap(action: ItemAction): (() -> Unit)? = when (action.action) {
        ActionType.MORE_INFO -> onOpen
        ActionType.QUICK_ACTION -> if (quick != null) ({ runQuick() }) else onOpen
        ActionType.RUN_ENTITY -> ({ if (action.target?.let(::runEntity) != true) onOpen() })
        ActionType.NONE -> null
    }
}

/**
 * One of the group's entities as a chip at the top of its sheet, like the widget's: a sensor's
 * reading, or the name of what a tap switches or runs. Tapping it does what it is set to: by default
 * the quick action, or for a sensor and the like opens its controls and history. [ownName] is the
 * name the user gave it, if any; [member]'s can also be Home Assistant's without the group's name.
 */
@Composable
private fun MemberChip(member: WidgetItem, ownName: String?, state: EntityState?, states: Map<String, EntityState>, missing: Boolean, onOpen: () -> Unit) {
    val context = LocalContext.current
    val p = EntityPresenter.present(context, member, state, missing)
    val taps = MemberTaps(member, p, states, LocalConfirmations.current, onOpen)
    val text = groupChipText(p, member, GroupPresenter.chipReading(context, state, member.shownContent), missing, ownName)
    // A button pressed as its row's button does: once for a double tap, then a check mark.
    val press = rememberPressState()
    val presses = state?.domain in PRESS_DOMAINS && taps.quick != null && member.effectiveTapAction.action == ActionType.QUICK_ACTION
    val onClick = if (presses) ({ press.press { onDone -> taps.runQuick { onDone(it) } } }) else taps.onTap(member.effectiveTapAction)
    GroupChip(p, text, icon = !member.hidesIcon || missing, done = press.done, onClick)
}

/**
 * What a member's chip says: its [reading], else as the widget's chip, after its [ownName] if it has
 * one; its name when that is nothing, or it is [missing].
 */
internal fun groupChipText(p: Presentation, member: WidgetItem, reading: String?, missing: Boolean, ownName: String? = null): String =
    if (missing) p.name else withOwnName(reading ?: chipText(p, member), ownName).ifBlank { p.name }

/**
 * A chip that looks like the widget's: the icon of [p], unless it is to have no [icon], and [text],
 * tinted while it is on; a check mark for the icon while [done], when a press has just gone through.
 */
@Composable
private fun GroupChip(p: Presentation, text: String, icon: Boolean, done: Boolean, onClick: (() -> Unit)?) {
    val color = if (p.highlight) Color(MdiIcons.tileTint(p.color)) else MaterialTheme.colorScheme.surfaceVariant
    val shape = RoundedCornerShape(17.dp)
    val content = @Composable {
        Row(Modifier.height(34.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon || done) {
                MdiIcon(if (done) "check" else p.icon, null, size = 18.dp, tint = Color(p.color))
                Spacer(Modifier.width(6.dp))
            }
            val pressed = stringResource(R.string.state_pressed)
            // A reading doesn't say what of, nor a name whether it is on: TalkBack reads both.
            // The text has its spaces collapsed, as on the widget.
            val name = p.name.replace(Regex("\\s+"), " ")
            val label = listOf(name, if (text == name) p.stateText else text.removePrefix("$name · ")).filter { it.isNotBlank() }.joinToString(": ")
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                // The reading behind a long name stays in view.
                overflow = if (text.startsWith("$name · ")) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = label
                    if (done) stateDescription = pressed
                },
            )
        }
    }
    if (onClick != null) Surface(onClick = onClick, shape = shape, color = color, content = content)
    else Surface(shape = shape, color = color, modifier = Modifier.padding(vertical = 7.dp), content = content)
}

/**
 * One of the group's entities: its icon does the quick action, the row opens its controls, or does
 * the quick action too if the member is set so; either can run another entity instead, or the row
 * nothing ([WidgetItem.tapAction], [WidgetItem.iconAction]), whose state is in [states]. Lights
 * and the like have a switch at the end, others a button for what they would do next ([RowActions]),
 * thermostats steps of temperature ([RowThermostat]),
 * unless the member is set to have none ([showButton]).
 */
@Composable
private fun MemberRow(member: WidgetItem, state: EntityState?, states: Map<String, EntityState>, missing: Boolean, showButton: Boolean, onOpen: () -> Unit) {
    val context = LocalContext.current
    val entityId = member.entityId
    val p: Presentation = EntityPresenter.present(context, member, state, missing)
    val confirmations = LocalConfirmations.current
    val taps = MemberTaps(member, p, states, confirmations, onOpen)
    val onRow = taps.onTap(member.effectiveTapAction)
    // The icon does the quick action, or what it is set to. One with no quick action, or a lock's or robot's, opens the
    // controls, as on the widget: it leaves that to the row when the row opens them too (as before),
    // and opens them itself when the row runs another entity or does nothing.
    val onIcon = taps.onTap(member.effectiveIconAction)?.takeUnless { it === onOpen && onRow === onOpen }
    val name = p.name.replace(Regex("\\s+"), " ")
    // A button's state is when it was last pressed, which the row says nothing about: the
    // line under the name would only say "Press", as its button does, unless it is set to show something else.
    val rowAction = state?.takeIf { showButton }?.let(RowActions::of)
    val pressable = rowAction != null && state.domain in PRESS_DOMAINS
    val thermostat = state?.takeIf { showButton && it.domain == RowActions.THERMOSTAT }?.let { s ->
        rememberThermostatSteps(s) { temperature, onDone ->
            confirmations.run(member, Trigger(p.name, listOf(entityId), s.domain, "set_temperature", temperatureData(temperature))) { onDone(it) }
        }
    }
    ListItem(
        modifier = Modifier
            .let { m -> if (onRow != null) m.clickable(onClick = onRow) else m }
            .padding(horizontal = 8.dp),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Box(
                Modifier
                    .clip(CircleShape)
                    .let { m ->
                        if (onIcon == null) m else m.clickable(onClick = onIcon)
                    },
            ) { TileIcon(p) }
        },
        headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (pressable && member.shownContent == null) null else {
            {
                if (thermostat?.picking == true) {
                    Text(
                        stringResource(R.string.row_target_temperature, thermostat.withUnit),
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(p.stateText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        trailingContent = if (state != null && state.domain in SWITCH_DOMAINS && state.state in setOf("on", "off")) {
            {
                Switch(
                    checked = state.state == "on",
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Color(p.color),
                        checkedThumbColor = Color.White,
                        checkedBorderColor = Color.Transparent,
                    ),
                    onCheckedChange = { on ->
                        confirmations.run(
                            member,
                            Trigger(
                                p.name, listOf(entityId), state.domain, if (on) "turn_on" else "turn_off",
                                optimisticState = if (on) "on" else "off",
                            ),
                        )
                    },
                )
            }
        } else if (thermostat != null) {
            { RowThermostat(name, thermostat) }
        } else if (state != null && showButton && RowActions.hasButton(entityId)) {
            {
                RowButton(name, rowAction, press = { action, onDone ->
                    confirmations.run(member, Trigger(p.name, listOf(entityId), state.domain, action.service, optimisticState = action.optimisticState)) { onDone(it) }
                })
            }
        } else {
            null
        },
    )
}
