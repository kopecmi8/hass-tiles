package io.github.kopecmi8.hasstiles.ui

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The icon of an item or group, as it will look, opening [IconPickerDialog] when tapped. [value] is
 * what is stored: `mdi:name`, a bare name from older versions, or blank for [defaultIcon].
 * [suggestions] are worked out when the picker opens. With [canHide], for a chip, there can also be
 * no icon ([WidgetItem.NO_ICON]); without it that shows as the default.
 */
@Composable
internal fun IconField(
    value: String,
    onValueChange: (String) -> Unit,
    defaultIcon: String,
    suggestions: () -> List<String>,
    modifier: Modifier = Modifier,
    canHide: Boolean = false,
) {
    // Saved, so the picker stays open when the screen is rotated, with what was searched and picked.
    var picking by rememberSaveable { mutableStateOf(false) }
    val hidden = canHide && value == WidgetItem.NO_ICON
    val name = if (value == WidgetItem.NO_ICON) "" else value.trim().removePrefix("mdi:")
    val valid = isIconValid(value)
    val label = stringResource(R.string.item_icon)
    val shown = when {
        hidden -> stringResource(R.string.icon_hidden)
        name.isEmpty() -> stringResource(R.string.item_icon_default)
        else -> name
    }
    val unknown = stringResource(R.string.item_icon_unknown)
    Box(modifier) {
        OutlinedTextField(
            value = shown,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            leadingIcon = if (hidden) null else ({ MdiIcon(if (name.isEmpty() || !valid) defaultIcon else name, null) }),
            trailingIcon = { MdiIcon("chevron-right", null) },
            isError = !valid,
            supportingText = if (valid) null else ({ Text(unknown) }),
            singleLine = true,
            // Only the overlay below is focused and announced, so a keyboard or TalkBack opens the picker too.
            modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics {},
        )
        // The field only shows the icon; tapping anywhere on it opens the picker.
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(4.dp))
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.icon_choose)) { picking = true }
                .semantics {
                    contentDescription = "$label: $shown"
                    // The field itself is hidden from TalkBack, its error with it: announced here.
                    if (!valid) error(unknown)
                },
        )
    }
    if (picking) {
        IconPickerDialog(
            current = if (hidden) WidgetItem.NO_ICON else name.takeIf { valid && it.isNotEmpty() },
            defaultIcon = defaultIcon,
            suggestions = remember { suggestions() },
            canHide = canHide,
            onDismiss = { picking = false },
            onPick = { picked ->
                onValueChange(if (picked == WidgetItem.NO_ICON) picked else picked?.let { "mdi:$it" }.orEmpty())
                picking = false
            },
        )
    }
}

/** Whether [value] is an icon as stored: one the font has, the default (blank) or none. */
internal fun isIconValid(value: String): Boolean =
    value.isBlank() || value == WidgetItem.NO_ICON || MdiIcons.has(value.trim().removePrefix("mdi:"))

/**
 * Picks one of all the Material Design Icons: searched by name, alias or everyday word, with
 * [suggestions] first. [onPick] gets the icon's name, null to go back to [defaultIcon], or
 * [WidgetItem.NO_ICON] for no icon, offered with [canHide].
 */
@Composable
internal fun IconPickerDialog(
    current: String?,
    defaultIcon: String,
    suggestions: List<String>,
    canHide: Boolean = false,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    val context = LocalContext.current
    // Built beforehand off the main thread; here only if the picker opens before that's done.
    val icons = remember { IconCatalog.shared(context) }
    // The icon picked before comes first, so it shows selected without searching for it.
    val suggested = remember(suggestions) { (listOfNotNull(current) + suggestions).distinct().filter(icons::has) }
    var query by rememberSaveable { mutableStateOf("") }
    // Null is the default icon.
    var selected by rememberSaveable { mutableStateOf(current) }
    // Searched off the main thread, so typing stays smooth; the results are for [query] once found.
    var found by remember { mutableStateOf("" to emptyList<String>()) }
    LaunchedEffect(query) {
        if (query.isNotBlank() && found.first != query) found = query to withContext(Dispatchers.Default) { icons.search(query) }
    }
    val searched = found.first == query
    val results = if (searched) found.second else emptyList()
    val searching = query.isNotBlank()
    val gridState = rememberLazyGridState()
    // Back to the top for a new search, but not when the screen is rotated: the grid stays where it was.
    var scrolledFor by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query != scrolledFor) {
            scrolledFor = query
            gridState.scrollToItem(0)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        // Full screen, drawn behind the system bars like the rest of the app.
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // The dialog's own window draws the bars: dark icons on a light surface, light on dark.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val lightBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = lightBars
                    isAppearanceLightNavigationBars = lightBars
                }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            // The sides too: turned sideways, the phone has the camera and maybe the navigation bar there.
            val safe = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            Column(Modifier.fillMaxSize().windowInsetsPadding(safe).imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { MdiIcon("arrow-left", stringResource(R.string.back)) }
                    Text(stringResource(R.string.icon_choose), style = MaterialTheme.typography.titleLarge)
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.icon_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { MdiIcon("magnify", null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { MdiIcon("close", stringResource(R.string.cancel)) } }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(56.dp),
                    state = gridState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    if (searching) {
                        // Nothing until found, so "no icon matches" isn't shown while still looking.
                        if (searched) {
                            header("results_header") {
                                GridHeader(stringResource(if (results.isEmpty()) R.string.icon_none else R.string.icon_results))
                            }
                        }
                        iconCells("r", results, selected) { selected = it }
                    } else {
                        header("default") {
                            FlowRow {
                                FilterChip(
                                    selected = selected == null,
                                    onClick = { selected = null },
                                    label = { Text(stringResource(R.string.icon_use_default)) },
                                    leadingIcon = { MdiIcon(defaultIcon, null, size = 18.dp) },
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                if (canHide) {
                                    FilterChip(
                                        selected = selected == WidgetItem.NO_ICON,
                                        onClick = { selected = WidgetItem.NO_ICON },
                                        label = { Text(stringResource(R.string.icon_hidden)) },
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                }
                            }
                        }
                        if (suggested.isNotEmpty()) {
                            header("suggested_header") { GridHeader(stringResource(R.string.icon_suggested)) }
                            iconCells("s", suggested, selected) { selected = it }
                        }
                        header("all_header") { GridHeader(stringResource(R.string.icon_all)) }
                        iconCells("a", icons.names, selected) { selected = it }
                    }
                }
                PickerBar(selected ?: defaultIcon, selected, onSelect = { onPick(selected) })
            }
        }
    }
}

private fun LazyGridScope.header(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.iconCells(prefix: String, names: List<String>, selected: String?, onSelect: (String) -> Unit) =
    items(names, key = { "$prefix:$it" }, contentType = { "icon" }) { name ->
        IconCell(name, selected == name) { onSelect(name) }
    }

@Composable
private fun GridHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 4.dp),
    )
}

/**
 * One icon of the grid, drawn straight from the font: thousands of them would churn the bitmap
 * cache [MdiIcon] uses.
 */
@Composable
private fun IconCell(name: String, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val glyph = remember(name) { MdiIcons.glyph(name).orEmpty() }
    val color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = MdiIcons.typeface(context); textAlign = Paint.Align.CENTER } }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .drawBehind {
                paint.color = color.toArgb()
                paint.textSize = 26.dp.toPx()
                val metrics = paint.fontMetrics
                val baseline = center.y - (metrics.ascent + metrics.descent) / 2f
                drawIntoCanvas { it.nativeCanvas.drawText(glyph, center.x, baseline, paint) }
            },
    )
}

/** The picked icon as it will look, its name, and the button that takes it. */
@Composable
private fun PickerBar(icon: String, selected: String?, onSelect: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val hidden = selected == WidgetItem.NO_ICON
            if (!hidden) Box(
                Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                MdiIcon(icon, null, size = 28.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (hidden) stringResource(R.string.icon_hidden) else selected ?: stringResource(R.string.icon_use_default),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (hidden) stringResource(R.string.icon_hidden_help) else if (selected == null) icon else "mdi:$selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(onClick = onSelect) { Text(stringResource(R.string.icon_select)) }
        }
    }
}
