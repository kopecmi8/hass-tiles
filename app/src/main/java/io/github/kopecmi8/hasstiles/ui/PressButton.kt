package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Domains whose entities are pressed rather than switched: their rows say so on their button ([RowActions]). */
internal val PRESS_DOMAINS = setOf("button", "input_button")

/** How long the check mark stays after a call went through. */
internal const val PRESS_DONE_MILLIS = 1_200L

/** A press being made and the check mark after it, so that a double tap presses once. */
internal class PressState(private val scope: CoroutineScope) {
    var running by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set
    val busy: Boolean get() = running || done

    /** Makes the call with [press], which reports whether it went through; nothing while one runs or has just gone through. */
    fun press(press: (onDone: (Boolean) -> Unit) -> Unit) {
        if (busy) return
        running = true
        val result = CompletableDeferred<Boolean>()
        press { result.complete(it) }
        scope.launch {
            val ok = result.await()
            running = false
            if (ok) {
                done = true
                delay(PRESS_DONE_MILLIS)
                done = false
            }
        }
    }
}

@Composable
internal fun rememberPressState(): PressState {
    val scope = rememberCoroutineScope()
    return remember { PressState(scope) }
}

/**
 * The button at the end of a group's row, for what its entity would be asked to do next
 * ([RowActions]), where lights have their switch. [action] is what it does now, null for none;
 * [press] makes the call and reports whether it went through. While it runs the button is disabled,
 * and while the check mark shows after it a tap does nothing, so a double tap calls once. Until then
 * the button stays what it was when tapped: a cover told to close starts closing and its button turns
 * to stop, which the second tap of a double tap would otherwise hit. The call itself is the
 * caller's, so it still finishes when the sheet closes right after the tap.
 */
@Composable
internal fun RowButton(name: String, action: RowAction?, press: (RowAction, onDone: (Boolean) -> Unit) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberPressState()
    var pressed by remember { mutableStateOf<RowAction?>(null) }
    val done = state.done
    val shown = (if (state.busy) pressed else action) ?: return
    val label = stringResource(shown.label)
    val description = stringResource(R.string.row_action_entity, label, name)
    val doneDescription = stringResource(shown.done)
    FilledTonalButton(
        onClick = {
            if (!state.busy) {
                pressed = shown
                state.press { onDone -> press(shown, onDone) }
            }
        },
        // Not disabled for the check mark, which would gray it out.
        enabled = !state.running,
        // The height of the lights' switch, so the rows line up; the touch target stays 48dp.
        modifier = modifier
            .height(32.dp)
            .semantics {
                contentDescription = description
                if (done) stateDescription = doneDescription
            },
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) {
        // What it shows keeps its place under the check mark, so the button doesn't change width.
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.alpha(if (done) 0f else 1f)) {
                if (shown.icon != null) MdiIcon(shown.icon, contentDescription = null, size = 18.dp) else Text(label)
            }
            if (done) MdiIcon("check", contentDescription = null, size = 18.dp)
        }
    }
}
