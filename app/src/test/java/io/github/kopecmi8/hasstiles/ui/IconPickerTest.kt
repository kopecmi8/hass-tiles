package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.GroupPresenter
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The icon field and its picker as the user sees them: what the field shows, finding an icon by an
 * everyday word, the icon picked before coming first, going back to the default icon, and a group
 * from a Home Assistant area defaulting to that area's icon. The icons come from the app's own MDI
 * font and lists, as on a phone.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class IconPickerTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null

    // The editor loads the font before it shows (ConfigureViewModel); so does every test here, so
    // none depends on another having loaded it first.
    @Before
    fun setUp() {
        MdiIcons.ensureLoaded(app)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    /** Shows [content] in an activity of its own, as a screen of the app would. */
    private fun show(content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent { HassTilesTheme(content) }
        }
    }

    /** The field's stored value, as the screen holding it keeps it. */
    private var value by mutableStateOf("")

    private fun showField(initial: String, defaultIcon: String = "lightbulb", suggestions: List<String> = listOf("ceiling-light", "lamp")) {
        value = initial
        show { IconField(value = value, onValueChange = { value = it }, defaultIcon = defaultIcon, suggestions = { suggestions }) }
    }

    @Test
    fun `a blank icon shows as the default, and a searched icon is stored as mdi name`() {
        showField("")
        field(string(R.string.item_icon_default)).performClick()
        compose.onNodeWithText(string(R.string.icon_choose)).assertIsDisplayed()

        // Found by an alias: a couch is the sofa.
        search("couch")
        compose.onNodeWithText(string(R.string.icon_results)).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("sofa").onFirst().performClick()
        compose.onNodeWithText("mdi:sofa").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()

        assertEquals("mdi:sofa", value)
        field("sofa").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.icon_choose)).assertDoesNotExist()
    }

    @Test
    fun `an everyday Czech word finds icons too`() {
        showField("")
        field(string(R.string.item_icon_default)).performClick()

        search("lednice")
        compose.onAllNodesWithContentDescription("fridge").onFirst().performClick()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()

        assertEquals("mdi:fridge", value)
    }

    @Test
    fun `the icon picked before comes first, selected, and the default icon takes it back to none`() {
        showField("mdi:fridge")
        field("fridge").performClick()

        compose.onNodeWithText(string(R.string.icon_suggested)).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("fridge").onFirst().assertIsSelected()
        compose.onNodeWithText("mdi:fridge").assertIsDisplayed()

        compose.onNodeWithText(string(R.string.icon_use_default)).performClick()
        // The bar shows what the default is: here the field's default icon.
        compose.onNodeWithText("lightbulb").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()

        assertEquals("", value)
        field(string(R.string.item_icon_default)).assertIsDisplayed()
    }

    @Test
    fun `going back leaves the icon as it was`() {
        showField("mdi:fridge")
        field("fridge").performClick()
        compose.onNodeWithContentDescription("lamp").performClick()

        pickerBack().performClick()

        assertEquals("mdi:fridge", value)
        compose.onNodeWithText(string(R.string.icon_choose)).assertDoesNotExist()
    }

    @Test
    fun `a search that finds nothing says so`() {
        showField("")
        field(string(R.string.item_icon_default)).performClick()

        search("qqqzzzxxx")

        compose.onNodeWithText(string(R.string.icon_none)).assertIsDisplayed()
    }

    @Test
    fun `a chip can have no icon, and go back to the default one`() {
        value = ""
        show { IconField(value = value, onValueChange = { value = it }, defaultIcon = "lightbulb", suggestions = { emptyList() }, canHide = true) }
        field(string(R.string.item_icon_default)).performClick()

        compose.onNodeWithText(string(R.string.icon_hidden)).performClick()
        compose.onNodeWithText(string(R.string.icon_hidden_help)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()

        assertEquals(WidgetItem.NO_ICON, value)
        field(string(R.string.icon_hidden)).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error)).performClick()
        compose.onNodeWithText(string(R.string.icon_use_default)).performClick()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()
        assertEquals("", value)
    }

    @Test
    fun `a tile isn't offered to have no icon, and one that was a chip without it shows the default`() {
        showField(WidgetItem.NO_ICON)

        field(string(R.string.item_icon_default)).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error)).performClick()

        compose.onNodeWithText(string(R.string.icon_hidden)).assertDoesNotExist()
        compose.onNodeWithText("lightbulb").assertIsDisplayed()
    }

    @Test
    fun `an icon name the font doesn't have is shown as an error`() {
        showField("mdi:no-such-icon-here")

        // TalkBack reads the field as one button, its error with it.
        field("no-such-icon-here").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, string(R.string.item_icon_unknown)))
        value = "mdi:fridge"
        field("fridge").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
    }

    @Test
    fun `a bare name from older versions shows as that icon, and picking it again stores it as mdi name`() {
        showField("fridge")
        field("fridge").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error)).performClick()

        compose.onAllNodesWithContentDescription("fridge").onFirst().assertIsSelected()
        compose.onNodeWithText(string(R.string.icon_select)).performClick()

        assertEquals("mdi:fridge", value)
    }

    @Test
    fun `a group's editor shows the area the group was filled in from as picked, and tapping it again changes nothing`() {
        val kitchen = Area("kitchen", "Kitchen", "mdi:countertop")
        val dining = Area("dining", "Dining room", null)
        val draft = GroupDraft(WidgetItem.group("Kitchen", null, listOf("light.kitchen")).copy(areaId = "kitchen", areaIcon = "mdi:countertop"))
        show { GroupEditor(draft, all = emptyList(), registry = Registry(emptyMap(), listOf(kitchen, dining)), onCancel = {}, onSave = {}, savesNow = true) }

        area("Kitchen").assertIsSelected()
        area("Dining room").assertIsNotSelected()
        // Changed since it was filled in: its own name, a member and that member's settings.
        draft.name = "Kitchen + bar"
        draft.members.add("light.bar")
        draft.settings["light.bar"] = MemberSettings(name = "Bar")

        // Tapping the area it was filled in from leaves all that as it is.
        area("Kitchen").performClick()
        compose.waitForIdle()
        assertEquals("Kitchen + bar", draft.name)
        assertEquals(listOf("light.kitchen", "light.bar"), draft.members.toList())
        assertEquals(MemberSettings(name = "Bar"), draft.settings["light.bar"])
        area("Kitchen").assertIsSelected()

        area("Dining room").performClick()

        area("Dining room").assertIsSelected()
        area("Kitchen").assertIsNotSelected()
        assertEquals("dining", draft.areaId)
    }

    @Test
    fun `a group filled in from an area has no icon of its own and shows the area's`() {
        val draft = GroupDraft(null)
        val kitchen = Area("kitchen", "Kitchen", "mdi:countertop")
        val light = EntityState("light.kitchen", "on", HaJson.parseToJsonElement("""{"friendly_name":"Kitchen light"}""") as JsonObject)
        val registry = Registry(mapOf(light.entityId to RegistryInfo(null, false, areaId = "kitchen")), listOf(kitchen))
        show { GroupEditor(draft, all = listOf(light), registry = registry, onCancel = {}, onSave = {}, savesNow = true) }
        // Before an area: the group's own default.
        field(string(R.string.item_icon_default)).performClick()
        compose.onNodeWithText(GroupPresenter.DEFAULT_ICON).assertIsDisplayed()
        pickerBack().performClick()

        compose.onNodeWithText("Kitchen").performClick()

        val group: WidgetItem = draft.edited()
        // No icon of its own; the area's is saved as its icon too, for versions without areas.
        assertNull(group.ownIcon)
        assertEquals("mdi:countertop", group.icon)
        assertEquals("kitchen", group.areaId)
        assertEquals("mdi:countertop", group.areaIcon)
        assertEquals(listOf("light.kitchen"), group.members)
        // The picker's default is the area's icon.
        field(string(R.string.item_icon_default)).performClick()
        compose.onNodeWithText("countertop").assertIsDisplayed()
    }

    /** The icon field, showing [shown]: an icon's name, or Default. */
    private fun field(shown: String): SemanticsNodeInteraction =
        compose.onNodeWithContentDescription("${string(R.string.item_icon)}: $shown")

    /** An area's chip in a group's editor. */
    private fun area(name: String): SemanticsNodeInteraction =
        compose.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))

    /** The picker's own back arrow; a screen behind it may have one too. */
    private fun pickerBack(): SemanticsNodeInteraction =
        compose.onNode(hasContentDescription(string(R.string.back)) and hasAnyAncestor(isDialog()))

    private fun searchField(): SemanticsNodeInteraction =
        compose.onNode(hasSetTextAction() and hasText(string(R.string.icon_search)))

    /** Searches for [text] and waits for what is found: searched off the main thread. */
    private fun search(text: String) {
        searchField().performTextInput(text)
        compose.waitUntil(timeoutMillis = 5_000) {
            listOf(R.string.icon_results, R.string.icon_none)
                .any { compose.onAllNodesWithText(string(it)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    private fun string(id: Int) = app.getString(id)
}
