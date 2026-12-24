package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.Favorites
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shell.Deletion
import me.jhot.swiftcurrent.shell.ItemActions
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.produceIo
import me.jhot.swiftcurrent.ui.home.ActionSheet
import me.jhot.swiftcurrent.ui.home.ActionSheetCallbacks
import me.jhot.swiftcurrent.ui.home.FavoriteAction

@Composable
internal fun ActionSheetOverlay(
    overlay: Overlay.ActionSheet,
    data: LauncherData,
    label: String,
    actions: ItemActions,
    io: CoroutineDispatcher,
    onDismiss: () -> Unit,
    onEditFavorites: () -> Unit,
    onRename: (Entry) -> Unit,
    onChangeIcon: (Entry) -> Unit,
    onAppInfo: (component: String) -> Unit,
) {
    val entry = overlay.entry
    val component = (entry.target as? Target.App)?.component
    // From the list the entry is a stand-in for the app; whether it is a favorite only matters for add/remove.
    val favorite = if (overlay.fromList && component != null) Favorites.entryFor(data, component) else null
    // Only a shortcut this launcher pinned is the owner's to delete; the index says which ones are.
    val pinned by produceIo(false, io, entry) { actions.isPinned(entry) }
    val deletion = ItemActions.deletion(entry, pinned)
    ActionSheet(
        entry = entry,
        onDismiss = onDismiss,
        label = label,
        callbacks = ActionSheetCallbacks(
            showEditFavorites = !overlay.fromList,
            canRename = true,
            favorite = if (overlay.fromList && component != null) {
                FavoriteAction(isFavorite = favorite != null) {
                    onDismiss()
                    actions.setFavorite(component, wasFavorite = favorite != null)
                }
            } else {
                null
            },
            onEditFavorites = onEditFavorites,
            onRename = { onRename(entry) },
            onChangeIcon = { onChangeIcon(entry) },
            onDelete = if (deletion == Deletion.NONE) {
                null
            } else {
                {
                    onDismiss()
                    actions.delete(entry, deletion)
                }
            },
            onAppInfo = {
                onDismiss()
                if (component != null) onAppInfo(component)
            },
            onHide = {
                onDismiss()
                if (component != null) actions.hide(component)
            },
        ),
    )
}
