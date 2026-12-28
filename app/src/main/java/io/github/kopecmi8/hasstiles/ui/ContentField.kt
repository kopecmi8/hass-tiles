package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.AttributeText
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

/** What [item] shows for its state, as the dialog sets it; nothing for the default. */
internal fun contentOf(item: WidgetItem): List<String> = item.shownContent.orEmpty()

/** This item showing [content] for its state, or the default if that is empty. */
internal fun WidgetItem.withContent(content: List<String>): WidgetItem =
    if (content == contentOf(this)) this else copy(stateContent = content.takeUnless { it.isEmpty() })

/** What one of an item's [content] is called: "State", or the attribute's name. */
@Composable
private fun contentName(entityId: String, content: String): String =
    if (content == WidgetItem.STATE) stringResource(R.string.item_content_state)
    else AttributeText.name(entityId, content, LocalContext.current::getString)

/** What the item shows for its state, [content], by name; a tap picks something else ([onClick]). */
@Composable
internal fun ContentField(entityId: String, content: List<String>, onClick: () -> Unit) {
    val names = content.map { contentName(entityId, it) }
    PickerField(
        stringResource(R.string.item_content),
        names.joinToString(" · ").ifEmpty { stringResource(R.string.item_content_default) },
        onClick = onClick,
    )
}

/**
 * Picks what [entityId] shows for its state: the default, or its own choice of the state and any of
 * [attributes], each with what it says now, in [state]. They show in the order they are ticked; how
 * it looks is on top. [content] is what is set now, empty for the default.
 */
@Composable
internal fun ContentPickerDialog(
    entityId: String,
    state: EntityState?,
    attributes: List<String>,
    content: List<String>,
    onDismiss: () -> Unit,
    onPicked: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    // Saved, so what was set here stays when the screen is rotated. What is ticked stays while the
    // default is picked, too; the first time it is the state, to start from.
    var custom by rememberSaveable { mutableStateOf(content.isNotEmpty()) }
    var ticked by rememberSaveable { mutableStateOf(content.ifEmpty { listOf(WidgetItem.STATE) }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.item_content)) },
        text = {
            Column {
                if (state != null) {
                    val shown = if (custom && ticked.isEmpty()) "" else EntityPresenter.contentText(state, ticked.takeIf { custom }, context::getString)
                    Text(
                        shown,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                // All of it scrolls: on a phone on its side the list alone would have no room left.
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    item(key = "choice ") {
                        Column(Modifier.selectableGroup()) {
                            RadioRow(stringResource(R.string.item_content_default), !custom) { custom = false }
                            RadioRow(stringResource(R.string.item_content_custom), custom) { custom = true }
                        }
                    }
                    if (custom) {
                        item(key = "order ") {
                            Text(
                                stringResource(R.string.item_content_order),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items((listOf(WidgetItem.STATE) + attributes).distinct(), key = { it }) { one ->
                            val value = when {
                                state == null -> null
                                one == WidgetItem.STATE -> EntityPresenter.contentText(state, listOf(one), context::getString)
                                else -> AttributeText.text(state, one, context::getString)
                            } ?: stringResource(R.string.item_content_no_value)
                            ListItem(
                                modifier = Modifier.toggleable(value = one in ticked, role = Role.Checkbox) { on ->
                                    ticked = if (on) ticked + one else ticked - one
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                headlineContent = { Text(contentName(entityId, one)) },
                                supportingContent = {
                                    Text(if (one == WidgetItem.STATE) value else "$one · $value", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                trailingContent = { Checkbox(checked = one in ticked, onCheckedChange = null) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !custom || ticked.isNotEmpty(), onClick = { onPicked(if (custom) ticked else emptyList()) }) {
                Text(stringResource(R.string.done))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
