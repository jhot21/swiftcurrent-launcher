package me.jhot.swiftcurrent.shell

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Favorites
import me.jhot.swiftcurrent.core.IconChoices
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.LauncherUpdate
import me.jhot.swiftcurrent.core.Renames
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.shortcuts.ShortcutProvider
import me.jhot.swiftcurrent.shortcuts.UserShortcuts
import me.jhot.swiftcurrent.shortcuts.userShortcutId
import me.jhot.swiftcurrent.shortcuts.withoutShortcut

/** Which delete the sheet offers for an entry. */
enum class Deletion { NONE, OWN, PINNED }

/**
 * The writes the rename and action sheets make, so the shell only opens them. Writes launch on
 * [scope] with the default start: closing a sheet does not cancel one, a lock does, except for a pinned delete already under way. [userShortcuts]
 * and [shortcuts] are read when a delete runs, and [readShortcuts] is read afresh for [isPinned].
 */
class ItemActions(
    private val scope: CoroutineScope,
    private val io: () -> CoroutineDispatcher,
    private val update: LauncherUpdate,
    private val userShortcuts: UserShortcuts,
    private val shortcuts: ShortcutProvider,
    private val readShortcuts: suspend () -> List<ShortcutEntry>,
    private val invalidateShortcuts: () -> Unit,
    private val onNotice: (String) -> Unit,
) {
    fun rename(entry: Entry, text: String) {
        scope.launch { update { renamed(it, entry, text) } }
    }

    /** A null [choice] puts the default icon back. */
    fun setIcon(key: String, choice: String?) {
        scope.launch { update { IconChoices.set(it, key, choice) } }
    }

    /** Conditions live on the favorite only; a folder's library entry never carries them. */
    fun setConditions(favoriteId: String?, conditions: List<Condition>) {
        scope.launch {
            update { d -> d.copy(favorites = d.favorites.map { if (it.id == favoriteId) it.copy(conditions = conditions) else it }) }
        }
    }

    /** Toggles against what the sheet was drawn with, not what the store holds now. */
    fun setFavorite(component: String, wasFavorite: Boolean) {
        scope.launch { update { if (wasFavorite) Favorites.remove(it, component) else Favorites.add(it, component) } }
    }

    fun hide(component: String) {
        scope.launch { update { it.copy(hiddenApps = it.hiddenApps + component) } }
    }

    /** False without reading for anything that is not a system shortcut; an owner's own is never pinned. */
    suspend fun isPinned(entry: Entry): Boolean {
        val key = (entry.target as? Target.Shortcut)?.key ?: return false
        if (userShortcutId(key) != null) return false
        // Read afresh: Delete is offered on this answer, and the pin may be newer than the last read.
        invalidateShortcuts()
        return readShortcuts().any { it.key == key && it.pinned }
    }

    fun delete(entry: Entry, deletion: Deletion) {
        val key = (entry.target as? Target.Shortcut)?.key ?: return
        when (deletion) {
            Deletion.NONE -> Unit
            Deletion.OWN -> {
                val id = userShortcutId(key) ?: return
                scope.launch { userShortcuts.delete(id, update) }
            }
            Deletion.PINNED -> scope.launch {
                // Once the system is asked to unpin, the stored entry must go too, even if a lock cancels this in between.
                val outcome = withContext(NonCancellable) {
                    val r = withContext(io()) { shortcuts.unpin(key) }
                    invalidateShortcuts()
                    if (r == LaunchOutcome.Launched) update { it.withoutShortcut(key) }
                    r
                }
                // A lock discards messages, so a failure found after one is not announced.
                ensureActive()
                if (outcome is LaunchOutcome.Failed) onNotice(outcome.message)
            }
        }
    }

    companion object {
        /** Pure, so the same rename reaches the shell and a test without Android. */
        fun renamed(data: LauncherData, entry: Entry, text: String): LauncherData {
            val appComponent = (entry.target as? Target.App)?.component
            // An app is named once, whether or not it is a favorite; shortcuts and folders per entry.
            return if (appComponent != null) Renames.setAppName(data, appComponent, text)
            else Renames.apply(data, entry.id, text, isFolder = entry.target is Target.Folder)
        }

        /** Naming it what it is already called is a reset; the raw text is returned, since a write sanitizes it. */
        fun savedText(typed: String, default: String): String = if (Renames.sanitize(typed) == default) "" else typed

        fun deletion(entry: Entry, pinned: Boolean): Deletion {
            val key = (entry.target as? Target.Shortcut)?.key ?: return Deletion.NONE
            return when {
                userShortcutId(key) != null -> Deletion.OWN
                pinned -> Deletion.PINNED
                else -> Deletion.NONE
            }
        }

        /** Only a top-level favorite can carry conditions; an entry inside a pop-up, or an app that is no favorite, cannot. */
        fun favoriteId(data: LauncherData, entry: Entry): String? = entry.id.takeIf { id -> data.favorites.any { it.id == id } }
    }
}
