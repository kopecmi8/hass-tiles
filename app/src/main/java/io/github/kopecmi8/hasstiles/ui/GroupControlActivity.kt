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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.Presentation
import io.github.kopecmi8.hasstiles.widget.GroupPresenter
import io.github.kopecmi8.hasstiles.widget.TapAction
import kotlinx.coroutines.launch

/**
 * A group in a sheet over the home screen, opened by tapping its tile: its summary with a switch
 * for its lights (or the members set to be in it), then each of its entities, with their own names, icons and taps. Tapping one
 * opens its own controls in the same sheet (or does its quick action, if set so); back returns to
 * the group. So do the temperature and humidity under its name, even from a sensor that isn't in it. The pencil opens the group's editor, which comes back here when done.
 */
class GroupControlActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_GROUP)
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
            // The sensors the header shows that aren't members.
            (group.tile.entityIds - members.toSet()).forEach { entityId ->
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupSheet(group: WidgetItem, onDismiss: () -> Unit, onEdit: (() -> Unit)?) {
    val context = LocalContext.current
    val states by StateRepository.states.collectAsState()
    var opened by rememberSaveable { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        when (val entityId = opened) {
            null -> GroupContent(group, states, onOpen = { opened = it }, onEdit = onEdit)
            else -> {
                BackHandler { opened = null }
                val openHa = remember(entityId) { haMoreInfoIntent(context, entityId) }
                val member = GroupPresenter.shownMember(group.name, group.member(entityId), states[entityId])
                EntityControlContent(member, openHa, onDismiss, onBack = { opened = null })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupContent(group: WidgetItem, states: Map<String, EntityState>, onOpen: (String) -> Unit, onEdit: (() -> Unit)?) {
    val context = LocalContext.current
    val p = GroupPresenter.present(context, group, states)
    val switched = GroupPresenter.groupSwitched(group, states)
    val switchedOn = GroupPresenter.groupSwitchedOn(group, states)
    val confirmations = LocalConfirmations.current
    // The temperature and humidity get buttons of their own, which open the entity they come from.
    val stateText = GroupPresenter.sheetStateText(context, group, states)
    val readings = GroupPresenter.readings(context, group, states)

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TileIcon(p, size = 48.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    // A small pencil right after the name, away from the switch so it isn't hit by mistake.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            Text(p.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (stateText.isNotEmpty()) {
                                Text(stateText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (onEdit != null) {
                            IconButton(onClick = onEdit) {
                                MdiIcon("pencil", stringResource(R.string.group_edit), size = 18.dp, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                    // Under the name, between the group's icon and switch, which stay centered beside it all.
                    if (readings.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            readings.forEach { reading -> ReadingChip(reading, onOpen = { onOpen(reading.entityId) }) }
                        }
                    }
                }
                if (switched.isNotEmpty()) {
                    // The group's lights, or those set to be in it: off when any is on, like the tile's icon.
                    Switch(
                        checked = switchedOn.isNotEmpty(),
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = Color(p.color),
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
            // The chips' touch area already leaves some room below them.
            Spacer(Modifier.height(if (readings.isEmpty()) 16.dp else 8.dp))
        }
        items(group.members, key = { it }) { entityId ->
            val state = states[entityId]
            MemberRow(GroupPresenter.shownMember(group.name, group.member(entityId), state), state, onOpen = { onOpen(entityId) })
        }
    }
}

/**
 * The group's temperature or humidity, as a button that opens the entity it is read from: a member,
 * a sensor picked from outside the group, which isn't in the list below, or a thermostat.
 */
@Composable
private fun ReadingChip(reading: GroupPresenter.Reading, onOpen: () -> Unit) {
    val (icon, label) = when (reading.kind) {
        GroupPresenter.ReadingKind.TEMPERATURE -> "thermometer" to R.string.group_tile_temperature
        GroupPresenter.ReadingKind.HUMIDITY -> "water-percent" to R.string.group_tile_humidity
    }
    val description = stringResource(R.string.group_reading, stringResource(label), reading.text)
    val openLabel = stringResource(R.string.group_reading_open)
    AssistChip(
        onClick = onOpen,
        label = { Text(reading.text) },
        leadingIcon = { MdiIcon(icon, null, size = AssistChipDefaults.IconSize) },
        modifier = Modifier.semantics {
            contentDescription = description
            onClick(label = openLabel) { onOpen(); true }
        },
    )
}

/**
 * One of the group's entities: its icon does the quick action, the row opens its controls, or does
 * the quick action too if the member is set so. Lights and the like have a switch at the end,
 * buttons a press button.
 */
@Composable
private fun MemberRow(member: WidgetItem, state: EntityState?, onOpen: () -> Unit) {
    val context = LocalContext.current
    val entityId = member.entityId
    val p: Presentation = EntityPresenter.present(context, member, state)
    val quick = p.tap as? TapAction.Service
    // Every trigger in the row (its icon, the row, the press button) goes through the sheet's
    // confirmations, which ask first if set so; a cancelled one reports onDone(false).
    val confirmations = LocalConfirmations.current
    fun runQuick(onDone: suspend (Boolean) -> Unit = {}) {
        quick?.let {
            confirmations.run(
                member, Trigger(p.name, listOf(entityId), it.domain, it.service, optimisticState = it.optimisticState), onDone,
            )
        }
    }
    val name = p.name.replace(Regex("\\s+"), " ")
    // A button's state is when it was last pressed, which the row says nothing about: "Press" is
    // on the button, so the line under the name would only repeat it (or say "Unknown" for one
    // never pressed).
    val pressable = state != null && state.domain in PRESS_DOMAINS && state.state != "unavailable" && quick != null
    ListItem(
        modifier = Modifier
            .clickable { if (member.tapMode == TapMode.QUICK && quick != null) runQuick() else onOpen() }
            .padding(horizontal = 8.dp),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Box(
                Modifier
                    .clip(CircleShape)
                    .let { m ->
                        if (quick == null) m else m.clickable { runQuick() }
                    },
            ) { TileIcon(p) }
        },
        headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (pressable) null else {
            { Text(p.stateText, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
        } else if (pressable) {
            { PressButton(name, press = { onDone -> runQuick { onDone(it) } }) }
        } else {
            null
        },
    )
}
