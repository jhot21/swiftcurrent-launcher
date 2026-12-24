package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.core.IconChoices
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.icons.BuiltinIcons
import me.jhot.swiftcurrent.shell.ItemActions
import me.jhot.swiftcurrent.shell.LauncherDependencies
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.produceIo
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.home.IconPickerSheet

@Composable
internal fun ChangeIconOverlay(
    overlay: Overlay.ChangeIcon,
    data: LauncherData,
    label: String,
    actions: ItemActions,
    deps: LauncherDependencies,
    io: CoroutineDispatcher,
    onDismiss: () -> Unit,
) {
    val entry = overlay.entry
    val key = IconChoices.key(entry.target, entry.id)
    val component = (entry.target as? Target.App)?.component
    val packs by produceIo(emptyList(), io, deps) { deps.rowIcons.packs() }
    val size = with(LocalDensity.current) { Tokens.rowIconSize.roundToPx() * 2 }
    IconPickerSheet(
        title = label,
        picked = key in data.icons,
        builtins = BuiltinIcons.all.keys.toList(),
        packs = packs,
        names = { deps.rowIcons.packIcons(it, component) },
        load = { deps.rowIcons.custom(it, data.settings.tintIconPack, size) },
        io = io,
        onPick = { choice ->
            onDismiss()
            actions.setIcon(key, choice)
        },
        onDismiss = onDismiss,
    )
}
