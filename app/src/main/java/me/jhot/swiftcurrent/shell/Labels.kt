package me.jhot.swiftcurrent.shell

import me.jhot.swiftcurrent.catalog.AppInfo
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Renames
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shortcuts.userShortcutId

/** The neutral words for what has no name of its own: never a raw id. */
data class LabelFallbacks(val unknownApp: String, val unknownShortcut: String, val newFolder: String)

/** What the shell calls an entry. [apps] are by component and already carry the owner's names. */
class Labels(
    private val data: LauncherData,
    private val apps: Map<String, AppInfo>,
    private val systemLabels: Map<String, String>,
    private val fallbacks: LabelFallbacks,
) {
    /** What an entry is called with no custom label: also what a rename's Reset goes back to. */
    fun defaultOf(entry: Entry): String = when (val t = entry.target) {
        // The system's name for the app, which a rename's Reset goes back to.
        is Target.App -> apps[t.component]?.systemLabel ?: fallbacks.unknownApp
        is Target.Shortcut ->
            (userShortcutId(t.key)?.let { id -> data.userShortcuts.firstOrNull { it.id == id }?.label } ?: systemLabels[t.key])
                ?: fallbacks.unknownShortcut
        Target.Folder -> fallbacks.newFolder
    }

    fun of(entry: Entry): String = when (val t = entry.target) {
        // An app has one name wherever it appears. An app that is gone has only the name an entry kept for it.
        is Target.App ->
            apps[t.component]?.label ?: Renames.appNameOf(data, t.component) ?: entry.customLabel?.ifBlank { null } ?: fallbacks.unknownApp
        else -> entry.customLabel?.ifBlank { null } ?: defaultOf(entry)
    }
}
