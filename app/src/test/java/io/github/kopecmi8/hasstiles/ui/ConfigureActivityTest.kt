package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConnectionCondition
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateCondition
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.TileContent
import io.github.kopecmi8.hasstiles.data.Transparency
import io.github.kopecmi8.hasstiles.data.WidgetBackup
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap

/**
 * The widget editor as the user sees it: what it opens on, what it shows when the widget is saved
 * elsewhere while it is open, what it keeps when rotated or after the process was gone, and what
 * it saves.
 *
 * Android's tasks (Recents, the group's sheet over the home screen) are not simulated here; that the
 * sheet comes back is checked by the activity started. The server is a fake address with a made-up
 * token, so loading entities fails and the editor shows the widget as saved.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class ConfigureActivityTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ConfigureActivity>? = null

    // The widget as saved, kept up to date off the main thread. The editor saves from the main
    // thread, and DataStore runs a save's changes in the saver's context: a test blocking the main
    // thread to read the store would wait for a save that waits for it.
    private val saved = ConcurrentHashMap<Int, WidgetConfig>()
    private val watching = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking {
            Settings.saveServer(app, SERVER)
            WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(KITCHEN, LAMP)))
        }
        watching.launch { WidgetConfigStore.flow(app, W1).collect { saved[W1] = it } }
        while (saved[W1] == null) Thread.sleep(10)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        watching.cancel()
    }

    // --- Opened from a group's sheet (the pencil) ---

    @Test
    fun `what the tiles show is picked in a dialog and saved with the widget`() {
        launch(fromLauncher())
        listShown()
        compose.onNodeWithText(string(R.string.tile_content)).performClick()
        compose.onNodeWithText(string(R.string.tile_content_icon)).performClick()

        clickSave()

        await { stored().tileContent == TileContent.ICON }
        assertEquals(listOf(KITCHEN, LAMP), stored().items)
    }

    @Test
    fun `a name can be kept off the widget, which is offered only once there is one`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("")
        await { !exists(hasText(string(R.string.configure_title_shown))) }
        titleField().performTextReplacement("Solar")
        await { exists(hasText(string(R.string.configure_title_shown))) }
        compose.onNodeWithText(string(R.string.configure_title_shown)).performClick()

        clickSave()

        await { stored().titleHidden }
        assertEquals("Solar", stored().title)
        assertEquals(null, stored().shownTitle)
    }

    @Test
    fun `see-through tiles are picked in a dialog and saved with the widget`() {
        launch(fromLauncher())
        listShown()
        compose.onNodeWithText(string(R.string.transparent_background)).performClick()
        compose.onNodeWithText(string(R.string.transparent_tiles)).performClick()

        clickSave()

        await { stored().transparency == Transparency.TILES }
        assertEquals(listOf(KITCHEN, LAMP), stored().items)
    }

    @Test
    fun `see-through tiles are offered only with tiles, and kept for when they are back`() {
        launch(fromLauncher())
        listShown()
        fun pick(setting: Int, choice: Int) {
            compose.onNodeWithText(string(setting)).performClick()
            compose.onNodeWithText(string(choice)).performClick()
        }
        pick(R.string.transparent_background, R.string.transparent_tiles)
        pick(R.string.tile_content, R.string.tile_content_app)
        assertTrue(exists(hasText(string(R.string.transparent_widget))))
        compose.onNodeWithText(string(R.string.transparent_background)).performClick()
        assertTrue(exists(hasText(string(R.string.transparent_none))))
        assertFalse(exists(hasText(string(R.string.transparent_tiles))))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        pick(R.string.tile_content, R.string.tile_content_name)
        assertTrue(exists(hasText(string(R.string.transparent_tiles))))

        clickSave()

        await { stored().transparency == Transparency.TILES }
    }

    @Test
    fun `a group's pencil opens just that group's editor, and saving it saves just the group`() {
        launch(pencil(KITCHEN))
        groupEditorShown("Kitchen")
        nameField("Kitchen").performTextReplacement("Kitchen 2")
        // Meanwhile, from another editor: a title, and the lamp renamed.
        saveElsewhere(WidgetConfig("Elsewhere", listOf(KITCHEN, LAMP.copy(name = "Lamp 2"))))

        clickSave()

        await { stored().items.first().name == "Kitchen 2" }
        assertEquals(WidgetConfig("Elsewhere", listOf(KITCHEN.copy(name = "Kitchen 2"), LAMP.copy(name = "Lamp 2"))), stored())
        // Back to the group's sheet, without the editor.
        assertEquals(GroupControlActivity::class.java.name, nextStarted().component?.className)
        await { activity().isFinishing }
    }

    @Test
    fun `an editor from before the groups were renamed opens its group, with its edits`() {
        val oldId = KITCHEN.entityId.replace("hasstiles_group.", "hasstiles_room.")
        launch(pencil(KITCHEN.copy(entityId = oldId)))
        groupEditorShown("Kitchen")

        // And one the system had put away, with a draft.
        val base = WidgetConfig(items = listOf(KITCHEN, LAMP))
        val edited = KITCHEN.copy(groupTile = GroupTile(showLights = false))
        val draft = HaJson.encodeToString(EditorDraft.Snapshot(base, base.copy(items = listOf(edited, LAMP))))
            .replace("hasstiles_group.", "hasstiles_room.").replace("groupTile", "roomTile")
        val handle = SavedStateHandle(mapOf(AppWidgetManager.EXTRA_APPWIDGET_ID to W1, "draft" to Bundle().apply { putString("draft", draft) }))
        val restored = ConfigureViewModel(app, handle)
        await { restored.editor != null }
        assertEquals(listOf(edited, LAMP), restored.editor!!.items.toList())
    }

    @Test
    fun `cancelling a group's pencil saves nothing, and goes back to the group's sheet`() {
        launch(pencil(KITCHEN))
        groupEditorShown("Kitchen")
        nameField("Kitchen").performTextReplacement("Kitchen 2")

        compose.onNodeWithText(string(R.string.cancel)).performClick()

        assertEquals(GroupControlActivity::class.java.name, nextStarted().component?.className)
        await { activity().isFinishing }
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
    }

    @Test
    fun `a pencil for a group the widget no longer has opens the list`() {
        launch(pencil(WidgetItem("${WidgetItem.GROUP_PREFIX}gone", name = "Gone", members = listOf("light.x"))))

        listShown()
    }

    // --- Entities Home Assistant doesn't have ---

    @Test
    fun `the list marks a missing entity, and a group with one`() {
        val ids = listOf(LAMP.entityId, KITCHEN.members.first())
        ids.forEach(StateRepository::remove)
        try {
            launch(fromLauncher())
            listShown()
            compose.onNodeWithText(string(R.string.state_missing), useUnmergedTree = true).assertExists()
            compose.onNodeWithContentDescription(string(R.string.uses_missing), useUnmergedTree = true).assertExists()
        } finally {
            StateRepository.loadedAll(emptySet(), setOf("sun.sun"))
        }
    }

    @Test
    fun `a condition on a missing entity has its own mark, also when it goes missing with the list open`() {
        runBlocking {
            WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(LAMP.copy(visibility = listOf(StateCondition("person.x", state = listOf("home")))))))
        }
        launch(fromLauncher())
        listShown()
        compose.onNodeWithContentDescription(string(R.string.visibility_shown_now), useUnmergedTree = true).assertExists()
        StateRepository.remove("person.x")
        try {
            await { compose.onAllNodes(hasContentDescription(string(R.string.visibility_missing_shown)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(string(R.string.uses_missing), useUnmergedTree = true).assertDoesNotExist()
        } finally {
            StateRepository.loadedAll(emptySet(), setOf("sun.sun"))
        }
    }

    // --- Conditions, as they hold now ---

    @Test
    fun `the eye of an item and of a group follows whether it shows now`() {
        val someoneHome = listOf(StateCondition("person.x", state = listOf("home")))
        runBlocking {
            WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(KITCHEN.copy(visibility = someoneHome), LAMP.copy(visibility = someoneHome))))
        }
        try {
            StateRepository.upsert(EntityState("person.x", "not_home"))
            launch(fromLauncher())
            listShown()
            await { eyes(R.string.visibility_hidden_now) == 2 }
            assertEquals(0, eyes(R.string.visibility_shown_now))

            StateRepository.upsert(EntityState("person.x", "home"))

            await { eyes(R.string.visibility_shown_now) == 2 }
            assertEquals(0, eyes(R.string.visibility_hidden_now))
        } finally {
            StateRepository.change("person.x") { null }
        }
    }

    @Test
    fun `the eye of a group's member follows whether the app is at home`() {
        val member = KITCHEN.members.first()
        val group = KITCHEN.copy(memberSettings = mapOf(member to MemberSettings(visibility = listOf(ConnectionCondition(home = true)))))
        runBlocking { WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(group, LAMP))) }
        try {
            ConnectionPlace.record(HaEndpoint.Kind.REMOTE)
            launch(pencil(group))
            groupEditorShown("Kitchen")
            // The members are below the fold.
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription(string(R.string.remove)))
            await { eyes(R.string.visibility_hidden_now) == 1 }

            ConnectionPlace.record(HaEndpoint.Kind.HOME)

            await { eyes(R.string.visibility_shown_now) == 1 }
        } finally {
            ConnectionPlace.record(null)
        }
    }

    private fun eyes(description: Int): Int =
        compose.onAllNodes(hasContentDescription(string(description)), useUnmergedTree = true).fetchSemanticsNodes().size

    // --- Loaded from a backup ---

    @Test
    fun `a widget from a backup replaces everything in the editor, and the widget once saved`() {
        launch(fromLauncher())
        listShown()
        val fan = WidgetItem("fan.hall", name = "Fan")
        val backup = WidgetConfig("Hall", listOf(fan, KITCHEN, LAMP.copy(name = "Old lamp")), TileContent.NAME, titleHidden = true)
            .withTransparency(Transparency.TILES)
        loadBackup(WidgetBackup.write(listOf(WidgetConfig("Other"), backup).map(WidgetConfigStore::encode), null))
        await { exists(hasText("Hall")) }
        compose.onNodeWithText("Hall").performClick()
        await { draft().title == "Hall" }
        assertEquals(listOf(KITCHEN, LAMP), stored().items)

        clickSave()

        await { stored().title == "Hall" }
        val kitchen = stored().items[1]
        // A group of its own, not the one it is a copy of.
        assertTrue(kitchen.isGroup && kitchen.entityId != KITCHEN.entityId)
        assertEquals(backup, stored().copy(createdAt = null, items = listOf(stored().items[0], KITCHEN, stored().items[2])))
        assertEquals(KITCHEN, kitchen.copy(entityId = KITCHEN.entityId))
    }

    @Test
    fun `a file that is no backup says so and changes nothing`() {
        launch(fromLauncher())
        listShown()
        loadBackup("hello")
        await { exists(hasText(string(R.string.backup_other_file))) }
        compose.onNodeWithText(string(android.R.string.ok)).performClick()
        assertFalse(draft().hasEdits)
    }

    @Test
    fun `an entity's own Save doesn't put a loaded backup on the widget`() {
        launch(fromLauncher())
        listShown()
        val old = LAMP.copy(name = "Old lamp")
        loadBackup(WidgetBackup.write(listOf(WidgetConfigStore.encode(WidgetConfig("Hall", listOf(old)))), null))
        await { exists(hasText("Hall")) }
        compose.onNodeWithText("Hall").performClick()
        await { draft().title == "Hall" }
        // Also when the process was gone meanwhile.
        val state = Bundle()
        controller!!.pause().saveInstanceState(state).stop().destroy()
        controller = Robolectric.buildActivity(ConfigureActivity::class.java, fromLauncher()).setup(state)
        listShown()

        saveItem(old, old.copy(icon = "mdi:lamp"))

        await { draft().items.single().icon == "mdi:lamp" }
        compose.waitForIdle()
        assertEquals(listOf(KITCHEN, LAMP), stored().items)
        clickSave()
        await { stored().items == listOf(old.copy(icon = "mdi:lamp")) }
    }

    /** Picks a file with [text] in the system's file picker. */
    private fun loadBackup(text: String) {
        val uri = Uri.parse("content://files/backup.json")
        shadowOf(app.contentResolver).registerInputStream(uri, text.byteInputStream())
        compose.onNodeWithContentDescription(string(R.string.backup_load)).performClick()
        compose.waitForIdle()
        val asked = shadowOf(activity()).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.intent.action)
        compose.runOnIdle { shadowOf(activity()).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri)) }
    }

    // --- Following what is saved elsewhere ---

    @Test
    fun `the list shows what was saved elsewhere meanwhile, with its own edits on top, and saves just its edits`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Mine")
        // Meanwhile, from the group's sheet and another editor: the group renamed, an entity added.
        val added = WidgetItem("light.added")
        saveElsewhere(WidgetConfig(items = listOf(KITCHEN.copy(name = "Kitchen 2"), LAMP, added)))

        await { exists(hasText("Kitchen 2")) }
        titleField().assert(hasText("Mine"))
        clickSave()

        await { stored().title == "Mine" }
        assertEquals(WidgetConfig("Mine", listOf(KITCHEN.copy(name = "Kitchen 2"), LAMP, added)), stored())
        await { activity().isFinishing }
        assertEquals(Activity.RESULT_OK, shadowOf(activity()).resultCode)
    }

    @Test
    fun `a group's editor opened from the list follows the group as saved elsewhere, and its Save saves just the group`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Not saved")
        compose.onNodeWithText("Kitchen").performClick()
        groupEditorShown("Kitchen")

        saveElsewhere(WidgetConfig(items = listOf(KITCHEN.copy(name = "Kitchen 2"), LAMP)))
        groupEditorShown("Kitchen 2")
        nameField("Kitchen 2").performTextReplacement("Kitchen 3")
        clickSave()

        // The group is saved at once, and the editor goes back to the list, whose own edits stay
        // unsaved until its Save.
        await { stored().items.first().name == "Kitchen 3" }
        assertEquals(WidgetConfig(items = listOf(KITCHEN.copy(name = "Kitchen 3"), LAMP)), stored())
        listShown()
        compose.onNodeWithText("Kitchen 3").assertExists()
        titleField().assert(hasText("Not saved"))
        assertFalse(activity().isFinishing)
    }

    // --- An entity's dialog ---
    // The dialog itself can't be shown here (see EditItemDialogTest): these save what it would.

    @Test
    fun `an entity's Save saves just that entity at once, and the list's own edits stay unsaved`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Not saved")

        saveItem(LAMP, LAMP.copy(name = "Lamp 2"))

        await { stored().items.last().name == "Lamp 2" }
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP.copy(name = "Lamp 2"))), stored())
        listShown()
        titleField().assert(hasText("Not saved"))
        assertFalse(activity().isFinishing)
    }

    @Test
    fun `after an entity's Save there is nothing left to ask about when leaving`() {
        launch(fromLauncher())
        listShown()
        saveItem(LAMP, LAMP.copy(name = "Lamp 2"))
        await { stored().items.last().name == "Lamp 2" && !draft().hasEdits }

        back()

        await { activity().isFinishing }
    }

    @Test
    fun `an entity just added isn't saved from its dialog, but by the list's Save`() {
        launch(fromLauncher())
        listShown()
        val new = WidgetItem("light.new", name = "New")
        compose.runOnIdle { draft().items.add(new) }
        assertFalse(draft().isSaved(new.entityId))

        saveItem(new, new.copy(name = "New 2"))

        await { exists(hasText("New 2")) }
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
        clickSave()
        await { stored() == WidgetConfig(items = listOf(KITCHEN, LAMP, new.copy(name = "New 2"))) }
    }

    @Test
    fun `an entity taken off the list and added again is saved as the list shows it`() {
        saveElsewhere(WidgetConfig(items = listOf(KITCHEN, LAMP.copy(icon = "mdi:lamp"))))
        launch(fromLauncher())
        listShown()
        val again = WidgetItem(LAMP.entityId)
        compose.runOnIdle { draft().items[1] = again }

        saveItem(again, again.copy(icon = "mdi:fridge"))

        await { stored().items.last().icon == "mdi:fridge" }
        assertEquals(again.copy(icon = "mdi:fridge"), stored().items.last())
        await { !draft().hasEdits }
    }

    @Test
    fun `a member removed from the group elsewhere isn't put back by its dialog's Save`() {
        val two = KITCHEN.copy(members = listOf("light.kitchen", "light.bar"))
        saveElsewhere(WidgetConfig(items = listOf(two, LAMP)))
        launch(pencil(two))
        groupEditorShown("Kitchen")
        saveElsewhere(WidgetConfig(items = listOf(KITCHEN, LAMP)))
        await { draft().group!!.members.toList() == KITCHEN.members }

        compose.runOnIdle { activity().saveMember("light.bar") }

        compose.waitForIdle()
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
    }

    @Test
    fun `on a widget being added nothing is saved before the list's Save`() {
        runBlocking { WidgetConfigStore.delete(app, intArrayOf(W1)) }
        await { stored() == WidgetConfig() }
        launch(fromLauncher())
        listShown()
        compose.runOnIdle { draft().items.add(LAMP) }

        saveItem(LAMP, LAMP.copy(name = "Lamp 2"))

        await { exists(hasText("Lamp 2")) }
        assertEquals(WidgetConfig(), stored())
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity()).resultCode)
        clickSave()
        await { stored() == WidgetConfig(items = listOf(LAMP.copy(name = "Lamp 2")), createdAt = stored().createdAt) }
        // The plus on its empty place shows from now on, and goes when the widget is redrawn in a day.
        assertEquals(true, stored().isNew(System.currentTimeMillis()))
        await { WorkManager.getInstance(app).getWorkInfosForUniqueWork("no_longer_new_$W1").get().size == 1 }
    }

    @Test
    fun `a new group is Done in its editor, and added by the list's Save`() {
        launch(fromLauncher())
        listShown()
        compose.runOnIdle {
            draft().openGroup(null)
            draft().group!!.name = "Hall"
            draft().group!!.members.add("light.hall")
        }
        groupEditorShown("Hall")

        compose.onNodeWithText(string(R.string.done)).performClick()

        listShown()
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
        clickSave()
        await { stored().items.lastOrNull()?.name == "Hall" }
    }

    @Test
    fun `a member's Save saves just that member at once, and the group's other edits stay unsaved`() {
        launch(pencil(KITCHEN))
        groupEditorShown("Kitchen")
        nameField("Kitchen").performTextReplacement("Not saved")
        compose.runOnIdle {
            val group = draft().group!!
            group.members.add("light.new")
            group.editMember("light.kitchen", MemberSettings(), MemberSettings(name = "Ceiling"))
            activity().saveMember("light.kitchen")
        }

        val named = KITCHEN.copy(memberSettings = mapOf("light.kitchen" to MemberSettings(name = "Ceiling")))
        await { stored() == WidgetConfig(items = listOf(named, LAMP)) }
        await { draft().group!!.base == named }
        assertEquals(listOf("light.kitchen", "light.new"), draft().group!!.members.toList())
        groupEditorShown("Not saved")
        assertFalse(activity().isFinishing)
    }

    @Test
    fun `a member just added isn't saved from its dialog, but by the group's Save`() {
        launch(pencil(KITCHEN))
        groupEditorShown("Kitchen")
        compose.runOnIdle {
            val group = draft().group!!
            group.members.add("light.new")
            group.editMember("light.new", MemberSettings(), MemberSettings(name = "New"))
            activity().saveMember("light.new")
        }
        compose.waitForIdle()
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())

        clickSave()

        val withNew = KITCHEN.copy(members = listOf("light.kitchen", "light.new"), memberSettings = mapOf("light.new" to MemberSettings(name = "New")))
        await { stored() == WidgetConfig(items = listOf(withNew, LAMP)) }
    }

    @Test
    fun `a member of a group not on the widget yet isn't saved before the group`() {
        launch(fromLauncher())
        listShown()
        compose.runOnIdle {
            draft().openGroup(null)
            draft().group!!.members.add("light.hall")
            activity().saveMember("light.hall")
        }

        compose.waitForIdle()
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
    }

    @Test
    fun `an entity made a tile in the list is saved as one with its dialog, so its tap stays as set there`() {
        val chip = LAMP.copy(style = ItemStyle.CHIP, tap = TapMode.CONTROLS)
        saveElsewhere(WidgetConfig(items = listOf(KITCHEN, chip)))
        launch(fromLauncher())
        listShown()
        val tile = chip.copy(style = ItemStyle.TILE)
        compose.runOnIdle { draft().items[1] = tile }

        // Opening the controls is a tile's default, saved as none; a chip's would be the quick action.
        val renamed = tile.copy(name = "Lamp 2").withTap(TapMode.CONTROLS, hasQuickAction = true)
        saveItem(tile, renamed)

        await { stored().items.last().name == "Lamp 2" }
        assertEquals(renamed, stored().items.last())
        assertEquals(TapMode.CONTROLS, stored().items.last().tapMode)
    }

    @Test
    fun `an entity's Save goes through when the screen is closed right after it`() {
        launch(fromLauncher())
        listShown()

        compose.runOnUiThread {
            activity().saveItemToList(LAMP, LAMP.copy(name = "Lamp 2"))
            controller!!.pause().stop().destroy()
            controller = null
        }

        await { stored().items.last().name == "Lamp 2" }
    }

    // --- Leaving with unsaved edits ---

    @Test
    fun `leaving without edits doesn't ask`() {
        launch(fromLauncher())
        listShown()

        back()

        await { activity().isFinishing }
    }

    @Test
    fun `leaving with edits asks, and staying keeps them`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Mine")

        back()
        clickDialog(R.string.leave_stay)

        await { !exists(hasText(string(R.string.leave_title))) }
        titleField().assert(hasText("Mine"))
        assertFalse(activity().isFinishing)
    }

    @Test
    fun `discarding when leaving saves nothing`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Mine")

        back()
        clickDialog(R.string.leave_discard)

        await { activity().isFinishing }
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity()).resultCode)
    }

    @Test
    fun `the back arrow asks too`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Mine")

        compose.onNodeWithContentDescription(string(R.string.back)).performClick()

        await { exists(hasText(string(R.string.leave_title))) }
        assertFalse(activity().isFinishing)
    }

    @Test
    fun `leaving a group's editor with edits asks, and discarding goes back to the list without them`() {
        launch(fromLauncher())
        listShown()
        compose.onNodeWithText("Kitchen").performClick()
        groupEditorShown("Kitchen")
        nameField("Kitchen").performTextReplacement("Kitchen 2")

        back()
        clickDialog(R.string.leave_stay)
        groupEditorShown("Kitchen 2")
        compose.onNodeWithContentDescription(string(R.string.back)).performClick()
        clickDialog(R.string.leave_discard)

        listShown()
        compose.onNodeWithText("Kitchen").assertExists()
        assertFalse(draft().hasEdits)
        assertEquals(WidgetConfig(items = listOf(KITCHEN, LAMP)), stored())
    }

    @Test
    fun `leaving a group's editor without edits doesn't ask, nor does a new group left empty`() {
        launch(fromLauncher())
        listShown()
        compose.onNodeWithText("Kitchen").performClick()
        groupEditorShown("Kitchen")
        back()
        listShown()

        compose.runOnIdle { draft().openGroup(null) }
        await { exists(hasText(string(R.string.group_new))) }
        back()
        listShown()
        assertEquals(listOf(KITCHEN, LAMP), draft().items.toList())
    }

    // --- Rotated, or after the process was gone ---

    @Test
    fun `rotated, the editor keeps its edits and the group's editor open`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Mine")
        compose.onNodeWithText("Kitchen").performClick()
        nameField("Kitchen").performTextReplacement("Kitchen 2")

        controller = controller!!.recreate()

        groupEditorShown("Kitchen 2")
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        listShown()
        titleField().assert(hasText("Mine"))
    }

    @Test
    fun `after the process was gone, the editor comes back with its edits, on top of what was saved meanwhile`() {
        launch(fromLauncher())
        listShown()
        titleField().performTextReplacement("Mine")
        compose.onNodeWithText("Kitchen").performClick()
        nameField("Kitchen").performTextReplacement("Kitchen 2")
        val state = Bundle()
        controller!!.pause().saveInstanceState(state).stop().destroy()
        controller = null
        saveElsewhere(WidgetConfig(items = listOf(KITCHEN, LAMP.copy(name = "Lamp 2"))))

        // A new activity and model, from the saved state alone.
        controller = Robolectric.buildActivity(ConfigureActivity::class.java, fromLauncher()).setup(state)

        groupEditorShown("Kitchen 2")
        clickSave()
        listShown()
        titleField().assert(hasText("Mine"))
        compose.onNodeWithText("Lamp 2").assertExists()
        clickSave()
        await { stored().title == "Mine" }
        assertEquals(WidgetConfig("Mine", listOf(KITCHEN.copy(name = "Kitchen 2"), LAMP.copy(name = "Lamp 2"))), stored())
    }

    // --- Icons ---

    @Test
    fun `rotated, the icon picker stays open with what was picked, and the group saves it as an mdi icon`() {
        launch(pencil(KITCHEN))
        groupEditorShown("Kitchen")
        iconField(string(R.string.item_icon_default)).performClick()
        compose.onNode(hasSetTextAction() and hasText(string(R.string.icon_search))).performTextInput("fridge")
        await { exists(hasText(string(R.string.icon_results))) }
        compose.onNodeWithContentDescription("fridge").performClick()

        controller = controller!!.recreate()

        // Still open, with the search and the icon picked.
        await { exists(hasText("mdi:fridge")) }
        // The search runs again, off the main thread: its results come a little later.
        await { exists(hasText(string(R.string.icon_results))) }
        compose.onNodeWithContentDescription("fridge").assertIsSelected()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()
        iconField("fridge").assertExists()
        clickSave()

        await { stored().items.first().icon == "mdi:fridge" }
        assertEquals(WidgetConfig(items = listOf(KITCHEN.copy(icon = "mdi:fridge"), LAMP)), stored())
    }

    @Test
    fun `areas read from Home Assistant update the groups on every widget, and the open group's editor follows`() {
        // On this widget a group from the kitchen area; on another, a group saved before groups kept
        // their area, which copied the dining room's icon.
        val fromArea = KITCHEN.copy(icon = "mdi:countertop", areaId = "kitchen", areaIcon = "mdi:countertop", iconFromArea = true)
        val copied = WidgetItem("${WidgetItem.GROUP_PREFIX}old", name = "Dining room", icon = "mdi:table-chair", members = listOf("light.dining"))
        runBlocking {
            WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(fromArea, LAMP)))
            WidgetConfigStore.save(app, W2, WidgetConfig(items = listOf(copied)))
        }
        watching.launch { WidgetConfigStore.flow(app, W2).collect { saved[W2] = it } }
        await { stored() == WidgetConfig(items = listOf(fromArea, LAMP)) && saved[W2] != null }
        launch(pencil(fromArea))
        groupEditorShown("Kitchen")
        nameField("Kitchen").performTextReplacement("Kitchen 2")

        // The kitchen's icon was changed in Home Assistant; the dining room's wasn't.
        val areas = listOf(Area("kitchen", "Kitchen", "mdi:stove"), Area("dining", "Dining room", "mdi:table-chair"))
        ViewModelProvider(activity())[ConfigureViewModel::class.java].updateAreas(areas)

        await { stored().items.first().areaIcon == "mdi:stove" }
        await { saved.getValue(W2).items.single().areaId == "dining" }
        assertEquals(copied.copy(areaId = "dining", areaIcon = "mdi:table-chair", iconFromArea = true), saved.getValue(W2).items.single())
        // Nothing left to change.
        assertFalse(runBlocking { WidgetConfigStore.updateAreas(app, areas) })
        // The editor took the area's new icon and kept its own edit; saving undoes neither.
        clickSave()
        await { stored().items.first().name == "Kitchen 2" }
        assertEquals(fromArea.copy(name = "Kitchen 2", icon = "mdi:stove", areaIcon = "mdi:stove"), stored().items.first())
    }

    // --- Helpers ---

    private fun launch(intent: Intent) {
        controller = Robolectric.buildActivity(ConfigureActivity::class.java, intent).setup()
    }

    private fun activity(): ConfigureActivity = controller!!.get()

    /** What the launcher opens the editor with. */
    private fun fromLauncher() = Intent(app, ConfigureActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, W1)

    private fun pencil(group: WidgetItem) = ConfigureActivity.editGroupIntent(app, W1, group.entityId)

    private fun string(id: Int) = app.getString(id)

    /** Saves [config] as another editor or a group's sheet would, while this editor is open. */
    private fun saveElsewhere(config: WidgetConfig) {
        runBlocking { WidgetConfigStore.save(app, W1, config) }
        await { stored() == config }
    }

    /** Save, in the list or the group's editor, whichever is open (each has one). */
    private fun clickSave() = compose.onNodeWithText(string(R.string.save)).performClick()

    /** The button [label] of the open dialog; the list behind it may have one of the same name. */
    private fun clickDialog(label: Int) =
        compose.onNode(hasText(string(label)) and hasAnyAncestor(isDialog())).performClick()

    /** Saves what the dialog of [before] would, edited to [after]. */
    private fun saveItem(before: WidgetItem, after: WidgetItem) = compose.runOnIdle {
        activity().saveItemToList(before, after)
    }

    private fun back() = compose.runOnIdle { activity().onBackPressedDispatcher.onBackPressed() }

    private fun draft(): EditorDraft = ViewModelProvider(activity())[ConfigureViewModel::class.java].editor!!

    /**
     * Waits for [condition], letting the main thread run what was posted to it meanwhile (the next
     * step of a save, say), which waitUntil alone doesn't under Robolectric.
     */
    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = TIMEOUT) {
        compose.waitForIdle()
        condition()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** The widget's title field: only the list has it. */
    private fun titleField(): SemanticsNodeInteraction =
        compose.onNode(hasSetTextAction() and hasText(string(R.string.configure_widget_title)))

    /** The icon field, showing [shown]: an icon's name, or Default. */
    private fun iconField(shown: String): SemanticsNodeInteraction =
        compose.onNodeWithContentDescription("${string(R.string.item_icon)}: $shown")

    /** The group editor's name field, holding [name]. */
    private fun nameField(name: String): SemanticsNodeInteraction =
        compose.onNode(hasSetTextAction() and hasText(string(R.string.item_name)) and hasText(name))

    private fun listShown() {
        await { exists(hasSetTextAction() and hasText(string(R.string.configure_widget_title))) }
        compose.onNodeWithText(string(R.string.group)).assertDoesNotExist()
    }

    private fun groupEditorShown(name: String) {
        await { exists(hasSetTextAction() and hasText(string(R.string.item_name)) and hasText(name)) }
        titleField().assertDoesNotExist()
        // One header: the group's, without the widget's above it.
        compose.onNodeWithText(string(R.string.configure_title)).assertDoesNotExist()
    }

    private fun stored(): WidgetConfig = saved.getValue(W1)

    /** The next activity started, once something has started one. */
    private fun nextStarted(): Intent {
        val started = shadowOf(app)
        await { started.peekNextStartedActivity() != null }
        return started.nextStartedActivity
    }

    private companion object {
        const val W1 = 101
        const val W2 = 102
        const val TIMEOUT = 5_000L

        // A made-up token for an address where nothing answers; never a real one.
        val SERVER = ServerSettings(homeUrl = "http://127.0.0.1:9", token = "test-token")

        val KITCHEN = WidgetItem("${WidgetItem.GROUP_PREFIX}kitchen", name = "Kitchen", members = listOf("light.kitchen"))
        val LAMP = WidgetItem("light.lamp", name = "Lamp")
    }
}
