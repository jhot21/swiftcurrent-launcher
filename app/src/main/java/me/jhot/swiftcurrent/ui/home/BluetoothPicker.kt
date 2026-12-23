package me.jhot.swiftcurrent.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.context.PairedDevice
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold

/**
 * Picks a Bluetooth device: "Any Bluetooth device" first, then paired devices by name. The device
 * list is read each time the picker opens. A blank name is stored as the address, so the condition
 * always has something to show once the device is gone.
 */
@Composable
internal fun BluetoothPicker(load: () -> List<PairedDevice>?, io: CoroutineDispatcher, onPick: (Condition.Bluetooth) -> Unit, onDismiss: () -> Unit) {
    val read = readOnOpen(io, load)
    val any = stringResource(R.string.conditions_any_bluetooth)
    SheetScaffold(title = stringResource(R.string.conditions_bluetooth_picker), onDismiss = onDismiss) {
        SheetCard(icon = null, title = any, onClick = { onPick(Condition.Bluetooth(null, any)) }, modifier = Modifier.testTag("bt-any"))
        if (read != null) {
            val devices = read.value
            when {
                devices == null -> Hint(stringResource(R.string.conditions_bluetooth_unknown))
                devices.isEmpty() -> Hint(stringResource(R.string.conditions_bluetooth_none))
                else -> devices.map { it.copy(name = it.name.ifBlank { it.address }) }
                    .sortedBy { it.name.lowercase() }
                    .forEach { d ->
                        SheetCard(
                            icon = null, title = d.name, onClick = { onPick(Condition.Bluetooth(d.address, d.name)) },
                            modifier = Modifier.testTag("bt-device-${d.address}"),
                        )
                    }
            }
        }
    }
}
