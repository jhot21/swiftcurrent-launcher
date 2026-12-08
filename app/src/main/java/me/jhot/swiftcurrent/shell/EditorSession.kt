package me.jhot.swiftcurrent.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.catalog.AppSections
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Favorites
import me.jhot.swiftcurrent.core.LabelFallbacks
import me.jhot.swiftcurrent.core.Labels
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.LauncherUpdate
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Renames
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.ui.editor.Candidates
import me.jhot.swiftcurrent.ui.editor.EditorStrings
import me.jhot.swiftcurrent.ui.editor.ItemEditorState
import me.jhot.swiftcurrent.ui.editor.ShortcutCandidate

/**
 * Holds the rules of one editor: what it offers, and the writes its edits make. The state is built
 * once from [data], as reloaded when the editor opened, and kept; every change is written through
 * [update] as it is made, so closing never discards one. [popupEntry] null edits the favorites list,
 * otherwise that entry's pop-up.
 *
 * Writes launch with [CoroutineStart.UNDISPATCHED] so they enter the store lock in the order the
 * edits were made, even though the store itself is reached later.
 */
class EditorSession(
    private val scope: CoroutineScope,
    private val update: LauncherUpdate,
    data: LauncherData,
    apps: List<AppInfo>,
    loaded: List<ShortcutEntry>,
    userCandidates: List<ShortcutCandidate>,
    counts: Map<String, Int>,
    popupEntry: Entry?,
    capacity: Int,
    strings: EditorStrings,
    isInactive: (Entry) -> Boolean,
    isBlocked: (Entry) -> Boolean = { false },
) {
    /** The host a pop-up rename is confined to; null for the favorites list. */
    private val hostId: String? = popupEntry?.id

    val state: ItemEditorState

    init {
        val installed = apps.map { it.component }.toSet()
        // Over everything, not only what is on offer: a hidden app or a turned-off shortcut keeps its name.
        val labels = Labels(
            data,
            apps.associateBy { it.component },
            loaded.associate { it.key to it.label },
            LabelFallbacks(strings.unknownApp, strings.unknownShortcut, strings.newFolder),
        )
        val visible = apps.filter { it.component !in data.hiddenApps }
        // The library entry is the source of truth for a folder's pop-up; a favorite is its mirror.
        val library = data.folders.associateBy { it.id }

        // Conditions belong to the favorite, never the library entry, so the mirror keeps the favorite's own.
        fun resolved(e: Entry) = if (e.target == Target.Folder) library[e.id]?.copy(conditions = e.conditions) ?: e else e
        val favorites = data.favorites.map(::resolved)
        // A candidate never carries conditions: picked into a pop-up they would ride along as inert data.
        val folders = (
            data.folders + favorites.filter { it.target == Target.Folder && it.id !in library }
                .map { it.copy(conditions = emptyList()) }
            )
            .filter { it.id != popupEntry?.id }
        val candidates = Candidates(
            suggestions = visible.filter { (counts[it.component] ?: 0) > 0 }
                .sortedByDescending { counts[it.component] ?: 0 }.take(4),
            apps = AppSections.build(apps, data.hiddenApps, emptyMap(), sortByUsage = false),
            shortcuts = loaded.filter { it.key !in data.settings.disabledShortcuts }
                .map { ShortcutCandidate(it.key, it.label, it.appLabel) } + userCandidates,
            folders = folders,
        )
        val missing = { e: Entry -> (e.target as? Target.App)?.component?.let { it !in installed } ?: false }

        // Undispatched so writes enter the store lock in the order the edits were made.
        fun save(transform: (LauncherData) -> LauncherData) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { update(transform) }
        }

        // Replaces by id, appends when new; the library only ever grows here, a folder is never deleted.
        fun upsert(into: List<Entry>, e0: Entry): List<Entry> {
            val e = e0.copy(conditions = emptyList())
            return if (into.any { it.id == e.id }) into.map { if (it.id == e.id) e else it } else into + e
        }

        lateinit var built: ItemEditorState
        if (popupEntry == null) {
            built = ItemEditorState(
                selected = favorites, candidates = candidates, capacity = capacity, strings = strings,
                isMissing = missing, labels = labels,
                isInactive = isInactive,
                isBlockedEntry = isBlocked,
                onChange = { rows ->
                    val selected = rows.filterIsInstance<PopupRow.Item>().map { it.entry }
                    // The whole library goes with every write, so a folder made or unticked here is kept.
                    val all = built.folders
                    save { d -> d.copy(favorites = selected, folders = all.fold(d.folders) { acc, f -> upsert(acc, f) }) }
                },
            )
        } else {
            val pkg = (popupEntry.target as? Target.App)?.component?.substringBefore('/')
            val self = resolved(popupEntry)
            val popupIsFavorite = data.favorites.any { it.id == popupEntry.id }
            // No stored pop-up yet: the default holds the app's own shortcuts.
            val stored = self.popup?.rows ?: listOfNotNull(pkg?.let { PopupRow.OwnShortcuts(it) })
            built = ItemEditorState(
                selected = stored.filterIsInstance<PopupRow.Item>().map { it.entry },
                candidates = candidates, capacity = null, strings = strings,
                ownShortcutsApp = pkg,
                ownShortcutsIndex = stored.indexOfFirst { it is PopupRow.OwnShortcuts }.takeIf { it >= 0 },
                isMissing = missing, labels = labels,
                isBlockedEntry = isBlocked,
                onChange = { rows ->
                    val edited = self.copy(popup = Popup(rows))
                    val libs = built.folders
                    save { d ->
                        if (!popupIsFavorite) {
                            // No favorite entry to hold it: the app's pop-up lives in its own map.
                            return@save d.copy(
                                appPopups = d.appPopups + (edited.id to Popup(rows)),
                                folders = libs.fold(d.folders) { acc, f -> upsert(acc, f) },
                            )
                        }
                        d.copy(
                            favorites = d.favorites.map { if (it.id == edited.id) edited else it },
                            // Only folders live in the library; an app's pop-up stays on its favorite.
                            folders = (libs.fold(d.folders) { acc, f -> upsert(acc, f) }).let { l ->
                                if (edited.target == Target.Folder) upsert(l, edited) else l
                            },
                        )
                    }
                },
            )
        }
        state = built
    }

    /**
     * Shows the new name at once, then stores it. [Renames.apply] is the one set of rules, and
     * [hostId] keeps a pop-up rename out of entries of the same id elsewhere.
     */
    fun rename(entry: Entry, text: String) {
        val isFolder = entry.target is Target.Folder
        state.applyRename(entry.id, text, isFolder)
        // Undispatched so it enters the store lock in order with the edits around it.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            update { Renames.apply(it, entry.id, text, within = hostId, isFolder = isFolder) }
        }
    }

    /**
     * Shows the new conditions at once, then stores them. The editor writes whole rows, so it must
     * hold them before its next write; only a top-level favorite can carry them.
     */
    fun setConditions(entryId: String, conditions: List<Condition>) {
        state.applyConditions(entryId, conditions)
        // Undispatched so it enters the store lock in order with the edits around it.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // The favorite only: a folder's library entry never carries conditions.
            update { d -> d.copy(favorites = d.favorites.map { if (it.id == entryId) it.copy(conditions = conditions) else it }) }
        }
    }

    companion object {
        /** A favorite by its id, else an installed app by its component (its pop-up is kept in appPopups). */
        fun popupEntry(data: LauncherData, apps: List<AppInfo>, target: EditorTarget): Entry? =
            (target as? EditorTarget.Popup)?.let { t ->
                data.favorites.firstOrNull { it.id == t.entryId }
                    ?: apps.firstOrNull { it.component == t.entryId }?.let { Favorites.menuEntry(data, it.component) }
            }
    }
}
