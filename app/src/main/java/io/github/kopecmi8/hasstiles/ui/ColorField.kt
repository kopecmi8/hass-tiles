package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.widget.Glass
import io.github.kopecmi8.hasstiles.widget.TileColor

/** The color of an item while it is on, [value] ([TileColor.id], null for its own by its state); a tap picks another. */
@Composable
internal fun ColorField(value: String?, onValueChange: (String?) -> Unit) {
    // Saved, so the choice stays open when the screen is rotated.
    var picking by rememberSaveable { mutableStateOf(false) }
    val color = TileColor.of(value)
    PickerField(
        stringResource(R.string.item_color),
        stringResource(color?.label ?: R.string.color_auto),
        leading = color?.let { { Box(Modifier.size(24.dp).background(Color(it.argb), CircleShape)) } },
    ) { picking = true }
    if (picking) {
        ColorPickerDialog(color, onDismiss = { picking = false }) {
            onValueChange(it?.id)
            picking = false
        }
    }
}

/** Picks one of the [TileColor]s, or none for the automatic color; a tap on one is the choice. */
@Composable
private fun ColorPickerDialog(selected: TileColor?, onDismiss: () -> Unit, onPick: (TileColor?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.item_color)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FlowRow(
                    Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 4,
                ) {
                    (listOf(null) + TileColor.entries).forEach { Swatch(it, it == selected, Modifier.weight(1f)) { onPick(it) } }
                }
                Text(
                    stringResource(R.string.item_color_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Swatch(color: TileColor?, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val fill = color?.let { Color(it.argb) } ?: MaterialTheme.colorScheme.surfaceVariant
    val onFill = color?.let { Color(Glass.iconOn(it.argb)) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(44.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) MdiIcon("check", null, tint = onFill) else if (color == null) MdiIcon("auto-fix", null, tint = onFill)
        }
        Text(
            stringResource(color?.label ?: R.string.color_auto),
            // Four in a row: without the style's spacing the longest name fits a narrow phone.
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}
