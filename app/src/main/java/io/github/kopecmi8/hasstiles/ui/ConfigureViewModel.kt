package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.bundleOf
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.widget.HassTilesWidget
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The widget editor's state, kept through rotation and, as [EditorDraft.Snapshot], the process
 * going. It follows the widget as saved, so the editor always shows what is saved now with its own
 * edits on top ([EditorDraft.rebase]); saving writes just those edits.
 */
class ConfigureViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {

    val appWidgetId: Int = handle[AppWidgetManager.EXTRA_APPWIDGET_ID] ?: AppWidgetManager.INVALID_APPWIDGET_ID

    /** The group the editor was opened for alone, from its sheet. */
    val editGroup: String? = handle[ConfigureActivity.EXTRA_EDIT_GROUP]

    /** Null until the widget is read. */
    internal var editor by mutableStateOf<EditorDraft?>(null)
        private set

    /**
     * Whether the widget was saved before, if only empty, so any Save in the editor saves at once. One
     * being added has nothing saved: it is saved as a whole, by the list's Save, which is what adds it.
     */
    internal var placed by mutableStateOf(false)
        private set

    init {
        val restored = handle.get<Bundle>(KEY_DRAFT)?.getString(KEY_DRAFT)
            ?.let { runCatching { HaJson.decodeFromString<EditorDraft.Snapshot>(it) }.getOrNull() }
        handle.setSavedStateProvider(KEY_DRAFT) {
            bundleOf(KEY_DRAFT to editor?.let { HaJson.encodeToString(EditorDraft.Snapshot.serializer(), it.snapshot()) })
        }
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) viewModelScope.launch {
            MdiIcons.ensureLoaded(app)
            WidgetConfigStore.flow(app, appWidgetId).collect { saved ->
                placed = WidgetConfigStore.isSaved(app, appWidgetId)
                val open = editor
                when {
                    open != null -> open.rebase(saved)
                    restored != null -> editor = EditorDraft.restore(restored).also { it.rebase(saved) }
                    else -> editor = EditorDraft.open(saved, editGroup)
                }
            }
        }
        // The icon picker's catalog (every icon's name and aliases), built off the main thread
        // before the picker is first opened.
        viewModelScope.launch(Dispatchers.Default) { IconCatalog.shared(app) }
    }

    /**
     * Gives the groups on every widget their area's icon as [areas], Home Assistant's now, have it
     * ([WidgetConfigStore.updateAreas]), and redraws the widgets if any changed. Here rather than in
     * the screen, so rotating it doesn't cut the save short; the editor follows what is saved.
     */
    internal fun updateAreas(areas: List<Area>) {
        if (areas.isEmpty()) return
        viewModelScope.launch {
            if (WidgetConfigStore.updateAreas(getApplication(), areas)) HassTilesWidget().updateAll(getApplication())
        }
    }

    /** Saves the edits made to the widget's list into the widget as saved now. */
    internal suspend fun save() {
        val open = editor ?: return
        WidgetConfigStore.saveEdits(getApplication(), appWidgetId, open.base, open.edited())
    }

    /** Saves just the edits made to the group open now, into the widget as saved now. */
    internal suspend fun saveGroup() {
        val group = editor?.group ?: return
        val base = group.base ?: return
        WidgetConfigStore.saveItemEdits(getApplication(), appWidgetId, base, group.edited())
    }

    /**
     * Saves the group open now, as [saveGroup], and goes back to the widget's list with it; a group new
     * to the widget is added to it. The rest of the list's edits stay unsaved. While the widget is being
     * added, the group just joins the list. Returns whether the group was saved.
     */
    internal suspend fun saveGroupToList(): Boolean {
        val open = editor ?: return false
        val group = open.group ?: return false
        val id = group.edited().entityId
        if (open.isSaved(id)) {
            saveGroup()
            open.closeGroup(keep = true)
            return true
        }
        open.closeGroup(keep = true)
        return addToWidget(open, id)
    }

    /**
     * Takes the edits from the dialog of the item [before] (as the dialog got it) to [after] into the
     * list and saves just that item at once; one new to the widget is added to it. The rest of the
     * list's edits stay unsaved, as with [saveGroupToList]. The item is saved as the list has it, so
     * its chip switch goes too (what a tap does by default depends on it), and one taken off the list
     * and added again doesn't keep its old settings. While the widget is being added, nothing is
     * saved. Returns whether it was saved.
     */
    internal suspend fun saveItemToList(before: WidgetItem, after: WidgetItem): Boolean {
        val open = editor ?: return false
        val id = before.entityId
        open.editItem(before, after)
        val saved = open.base.items.firstOrNull { it.entityId == id } ?: return addToWidget(open, id)
        val edited = open.items.firstOrNull { it.entityId == id } ?: return false
        WidgetConfigStore.saveItemEdits(getApplication(), appWidgetId, saved, edited)
        return true
    }

    /**
     * Saves just the member [entityId] of the group open now, with its settings as the group's editor
     * has them; one new to the group is added to it. The rest of the group's edits stay unsaved.
     * Returns whether it was saved: a group not on the widget yet is saved as a whole.
     */
    internal suspend fun saveMember(entityId: String): Boolean {
        val open = editor ?: return false
        val group = open.group ?: return false
        val base = group.base?.takeIf { open.isSaved(it.entityId) } ?: return false
        val edited = group.savedWith(entityId) ?: return false
        WidgetConfigStore.saveItemEdits(getApplication(), appWidgetId, base, edited)
        return true
    }

    /** Adds just the list's item [id] to the widget as saved, unless the widget itself is being added. */
    private suspend fun addToWidget(open: EditorDraft, id: String): Boolean {
        if (!placed) return false
        val base = open.base
        val edited = open.savedWith(id) ?: return false
        WidgetConfigStore.saveEdits(getApplication(), appWidgetId, base, edited)
        return true
    }

    private companion object {
        const val KEY_DRAFT = "draft"
    }
}
