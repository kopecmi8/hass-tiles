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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Domains whose entities are pressed rather than switched: their rows get a [PressButton]. */
internal val PRESS_DOMAINS = setOf("button", "input_button")

/** How long the check mark stays after a call from a row's button went through. */
internal const val PRESS_DONE_MILLIS = 1_200L

/**
 * What a row's button shows: its text, or its [icon] alone, [description] for TalkBack, and
 * [doneDescription] while the check mark after a call that went through shows.
 */
internal data class RowButtonFace(val text: String?, val icon: String?, val description: String, val doneDescription: String)

/**
 * A small "Press" button for a group's row, where lights have their switch. [press] makes the call
 * and reports whether it went through.
 */
@Composable
internal fun PressButton(name: String, press: (onDone: (Boolean) -> Unit) -> Unit, modifier: Modifier = Modifier) {
    val face = RowButtonFace(
        text = stringResource(R.string.control_press),
        icon = null,
        description = stringResource(R.string.press_entity, name),
        doneDescription = stringResource(R.string.state_pressed),
    )
    RowButton(face, press, modifier)
}

/**
 * The button at the end of a group's row: [press] makes the call and reports whether it went
 * through. While it runs the button is disabled, and while the check mark shows after it a tap does
 * nothing, so a double tap calls once. Until then it keeps the [face] it was tapped with: a cover
 * told to close starts closing and its button turns to stop, which the second tap of a double tap
 * would otherwise hit. The call itself is the caller's, so it still finishes when the sheet closes
 * right after the tap.
 */
@Composable
internal fun RowButton(face: RowButtonFace, press: (onDone: (Boolean) -> Unit) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    // The face it was tapped with, until it is ready for the next tap.
    var held by remember { mutableStateOf<RowButtonFace?>(null) }
    val shown = held ?: face
    FilledTonalButton(
        onClick = {
            if (running || done) return@FilledTonalButton
            running = true
            held = face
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
                held = null
            }
        },
        // Not disabled for the check mark, which would gray it out.
        enabled = !running,
        // The height of the lights' switch, so the rows line up; the touch target stays 48dp.
        modifier = modifier
            .height(32.dp)
            .semantics {
                contentDescription = shown.description
                if (done) stateDescription = shown.doneDescription
            },
        contentPadding = PaddingValues(horizontal = if (shown.text != null) 14.dp else 12.dp),
    ) {
        // The face keeps its place under the check mark, so the button doesn't change width.
        Box(contentAlignment = Alignment.Center) {
            val hidden = Modifier.alpha(if (done) 0f else 1f)
            if (shown.text != null) Text(shown.text, modifier = hidden)
            else if (shown.icon != null) Box(hidden) { MdiIcon(shown.icon, contentDescription = null, size = 18.dp) }
            if (done) MdiIcon("check", contentDescription = null, size = 18.dp)
        }
    }
}
