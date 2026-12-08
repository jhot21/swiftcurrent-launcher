package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.context.BlockedApps
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shell.EditorTarget
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.produceIo
import me.jhot.swiftcurrent.shortcuts.ShortcutEntry
import me.jhot.swiftcurrent.ui.home.PopupHost
import me.jhot.swiftcurrent.ui.home.ShortcutRowModel

/** A stack shows every sheet, the one opened last on top; Back and the scrim close only that one. */
@Composable
internal fun PopupOverlay(
    overlay: Overlay.Popup,
    data: LauncherData,
    io: CoroutineDispatcher,
    blocked: Set<String>,
    userShortcutPackages: Map<String, String>,
    readShortcuts: suspend () -> List<ShortcutEntry>,
    labelOf: (Entry) -> String,
    onDismiss: () -> Unit,
    onEntry: (Entry, Rect) -> Unit,
    onEntrySwipe: (Entry, Rect) -> Unit,
    onShortcut: (ShortcutRowModel) -> Unit,
    onEdit: (EditorTarget) -> Unit,
) {
    generateSequence(overlay) { it.below }.toList().asReversed().forEach { frame ->
        key(frame) {
            val shortcutEntries by produceIo(emptyList<ShortcutEntry>(), io, frame) { readShortcuts() }
            PopupHost(
                entry = frame.entry,
                anchor = frame.anchor,
                blocked = blocked,
                userShortcutPackages = userShortcutPackages,
                onDismiss = onDismiss,
                ownShortcuts = { pkg ->
                    shortcutEntries.filter { it.packageName == pkg && !BlockedApps.isBlocked(it, blocked) }
                        .map { ShortcutRowModel(it.key, it.label) }
                },
                labelOf = labelOf,
                onEntry = onEntry,
                onEntrySwipe = onEntrySwipe,
                onShortcut = onShortcut,
                // A favorite and any app have a pop-up to edit (an app that is no favorite keeps it in appPopups);
                // a folder opened inside another pop-up does not.
                onEdit = if (frame.entry.target is Target.App || data.favorites.any { it.id == frame.entry.id }) {
                    { onEdit(EditorTarget.Popup(frame.entry.id)) }
                } else {
                    null
                },
            )
        }
    }
}
