package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * What a tap does, as an entity's dialog in the widget editor (and a group's) sets it: the
 * drop-down, and the entity it runs in the field under it.
 *
 * The field is shown on its own: under Robolectric the whole dialog can't be (see EditItemDialogTest).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class ActionFieldTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null

    private var choice by mutableStateOf(TapChoice.CONTROLS)
    private var target by mutableStateOf<String?>(null)
    private var picks = 0

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun show(initial: TapChoice, entity: String?) {
        choice = initial
        target = entity
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent {
                HassTilesTheme {
                    ActionField(
                        string(R.string.item_tap_tile),
                        listOf(
                            TapChoice.CONTROLS to string(R.string.item_tap_controls),
                            TapChoice.ENTITY to string(R.string.item_tap_entity),
                            TapChoice.NONE to string(R.string.item_tap_none),
                        ),
                        choice, TapChoice.ENTITY, target,
                        onSelect = { choice = it },
                        onPickEntity = { picks++ },
                    )
                }
            }
        }
    }

    private fun pick(label: Int) {
        compose.onNodeWithText(string(R.string.item_tap_tile)).performClick()
        compose.onNodeWithText(string(label)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun `the drop-down shows what a tap does now, and picks another`() {
        show(TapChoice.CONTROLS, null)
        compose.onNodeWithText(string(R.string.item_tap_controls)).assertExists()
        compose.onNodeWithContentDescription(string(R.string.item_pick_entity), substring = true).assertDoesNotExist()

        pick(R.string.item_tap_none)
        assertEquals(TapChoice.NONE, choice)
    }

    @Test
    fun `running another entity with none yet picks one first`() {
        show(TapChoice.CONTROLS, null)

        pick(R.string.item_tap_entity)

        assertEquals(1, picks)
        assertEquals(TapChoice.CONTROLS, choice)
        compose.onNodeWithContentDescription(string(R.string.item_pick_entity), substring = true).assertDoesNotExist()
    }

    @Test
    fun `the entity it runs shows under the drop-down, and tapped picks another`() {
        show(TapChoice.ENTITY, "Garage button")
        field().assertExists()

        field().performClick()

        assertEquals(1, picks)
    }

    @Test
    fun `back to running the entity picked before, it holds without picking again`() {
        show(TapChoice.CONTROLS, "Garage button")

        pick(R.string.item_tap_entity)

        assertEquals(0, picks)
        assertEquals(TapChoice.ENTITY, choice)
        field().assertExists()
    }

    /** The field announces itself only as "label: entity". */
    private fun field() = compose.onNodeWithContentDescription("${string(R.string.item_pick_entity)}: Garage button")

    private fun string(id: Int) = app.getString(id)
}
