package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBarPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The sheet over the home screen with an entity's or a group's controls. Its [content] scrolls and
 * ends with [sheetBottomPadding], so that it passes under the navigation bar instead of being cut
 * off above it.
 *
 * The sheet stays below the status bar. By default a tall one goes under it, with a gap for the bar
 * at its top that shrinks as the sheet is dragged down. The sheet's height then depends on where it
 * is, and where it rests on its height: one about as tall as the screen jumped under the finger.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TileSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Measures the sheet's own window; WindowInsets read here would be the activity's.
        // In a window of its own (a tablet's desktop mode) there is its title bar instead of the status bar.
        modifier = Modifier.statusBarsPadding().captionBarPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Bottom)
                .exclude(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        },
        content = content,
    )
}

/** The space under the last of a [TileSheet]'s content: the navigation bar's and a bit more. */
@Composable
internal fun sheetBottomPadding(): Dp = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
