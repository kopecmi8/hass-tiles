package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.AttributeText

/** What an item shows for its state, as [EditItemDialog] offers it. */
internal enum class ContentChoice { STATE, ATTRIBUTE, BOTH }

/** What [item] shows for its state, as one of the dialog's choices. */
internal fun contentChoiceOf(item: WidgetItem): ContentChoice = when {
    attributeOf(item) == null -> ContentChoice.STATE
    WidgetItem.STATE in item.shownContent.orEmpty() -> ContentChoice.BOTH
    else -> ContentChoice.ATTRIBUTE
}

/** The attribute [item] shows, if any; the dialog sets one, the first if more were saved. */
internal fun attributeOf(item: WidgetItem): String? = item.shownContent?.firstOrNull { it != WidgetItem.STATE }

/**
 * This item showing for its state what the dialog's choice says. Left as it was, it is saved as it
 * was: the dialog doesn't offer everything that can be saved (two attributes, say).
 */
internal fun WidgetItem.withContent(choice: ContentChoice, attribute: String?): WidgetItem = when {
    choice == contentChoiceOf(this) && (choice == ContentChoice.STATE || attribute == attributeOf(this)) -> this
    choice == ContentChoice.STATE || attribute == null -> copy(stateContent = null)
    choice == ContentChoice.BOTH -> copy(stateContent = listOf(WidgetItem.STATE, attribute))
    else -> copy(stateContent = listOf(attribute))
}

/**
 * What the item shows for its state: the state, an attribute or both, picked from a drop-down. The
 * attribute, [attribute], shows in a field linked to it, which picks another ([onPickAttribute],
 * with the choice it is picked for). Picking a choice that needs one with none yet picks it first:
 * the choice holds once one is.
 */
@Composable
internal fun ContentField(
    entityId: String,
    selected: ContentChoice,
    attribute: String?,
    onSelect: (ContentChoice) -> Unit,
    onPickAttribute: (ContentChoice) -> Unit,
) {
    val context = LocalContext.current
    Column {
        ChoiceField(
            stringResource(R.string.item_content),
            listOf(
                ContentChoice.STATE to stringResource(R.string.item_content_state),
                ContentChoice.ATTRIBUTE to stringResource(R.string.item_content_attribute),
                ContentChoice.BOTH to stringResource(R.string.item_content_both),
            ),
            selected,
        ) { choice -> if (choice != ContentChoice.STATE && attribute == null) onPickAttribute(choice) else onSelect(choice) }
        if (selected != ContentChoice.STATE) {
            Linked {
                PickerField(
                    stringResource(R.string.item_content_attribute),
                    attribute?.let { AttributeText.name(entityId, it, context::getString) }.orEmpty(),
                ) { onPickAttribute(selected) }
            }
        }
    }
}

/** Picks one of [attributes] of [entityId], each with its key and what it shows now, in [state]. */
@Composable
internal fun AttributePickerDialog(
    entityId: String,
    state: EntityState?,
    attributes: List<String>,
    selected: String?,
    onDismiss: () -> Unit,
    onPicked: (String) -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.item_content_attribute)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(attributes, key = { it }) { attribute ->
                    val value = state?.let { AttributeText.text(it, attribute, context::getString) }
                        ?: stringResource(R.string.item_content_no_value)
                    ListItem(
                        modifier = Modifier.clickable { onPicked(attribute) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(AttributeText.name(entityId, attribute, context::getString)) },
                        supportingContent = { Text("$attribute · $value", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = picked(attribute == selected),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
