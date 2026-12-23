package io.github.kopecmi8.hasstiles.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import kotlinx.coroutines.launch

/**
 * The list of the widget's or a group's editor, which ends with all entities there are: often
 * hundreds. Once it is scrolled by more than a screen, a button takes the user back to the top.
 */
@Composable
internal fun EntityList(state: LazyListState, modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    val scrolledFar by remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > state.layoutInfo.visibleItemsInfo.size }
    }
    Box(modifier) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            // Room below the last row, so the button doesn't cover its check mark.
            contentPadding = PaddingValues(top = 8.dp, bottom = 72.dp),
            content = content,
        )
        AnimatedVisibility(
            visible = scrolledFar,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) {
            SmallFloatingActionButton(onClick = { scope.launch { state.animateScrollToItem(0) } }) {
                MdiIcon("arrow-up", stringResource(R.string.scroll_to_top))
            }
        }
    }
}
