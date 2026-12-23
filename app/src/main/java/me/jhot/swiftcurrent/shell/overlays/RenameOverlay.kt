package me.jhot.swiftcurrent.shell.overlays

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Renames
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.shell.ItemActions
import me.jhot.swiftcurrent.shell.LauncherDependencies
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.ui.home.RenameSheet
import me.jhot.swiftcurrent.ui.home.WifiChoices

@Composable
internal fun RenameOverlay(
    overlay: Overlay.Rename,
    data: LauncherData,
    default: String,
    actions: ItemActions,
    context: ContextState,
    deps: LauncherDependencies,
    io: CoroutineDispatcher,
    requestPermission: (String, (Boolean) -> Unit) -> Unit,
    openSettings: (Intent) -> Unit,
    onDismiss: () -> Unit,
) {
    val entry = overlay.entry
    // The stored label, not the snapshot the overlay was opened with.
    val appComponent = (entry.target as? Target.App)?.component
    val current = (appComponent?.let { Renames.appNameOf(data, it) } ?: Renames.customLabelOf(data, entry.id)) ?: default
    fun rename(text: String) {
        onDismiss()
        actions.rename(entry, text)
    }
    val favoriteId = ItemActions.favoriteId(data, entry)
    RenameSheet(
        currentLabel = current,
        defaultLabel = default,
        // Naming it what it is already called is a reset, so a language change still follows.
        onSave = { rename(ItemActions.savedText(it, default)) },
        onReset = { rename("") },
        onDismiss = onDismiss,
        conditions = favoriteId?.let { id -> data.favorites.first { it.id == id }.conditions },
        context = context,
        onConditionsChange = { list ->
            onDismiss()
            actions.setConditions(favoriteId, list)
        },
        loadPairedDevices = { deps.bluetooth.paired() },
        loadModes = { deps.meldModes.modes() },
        loadWifi = { WifiChoices(deps.wifi.current(), deps.seenNetworks.names(), deps.contextState.value.nearby.orEmpty().map { it.ssid }.distinct()) },
        forgetNetwork = deps.seenNetworks::forget,
        wifiProblem = deps.wifi::problem,
        onRefresh = deps::refreshContext,
        onOpenLocationSettings = { openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
        requestPermission = requestPermission,
        io = io,
    )
}
