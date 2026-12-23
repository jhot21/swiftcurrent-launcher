package me.jhot.swiftcurrent.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold

/** Picks a Meld mode. Meld sends no broadcast when a mode is made, renamed or deleted, so the list is read at every open. */
@Composable
internal fun MeldModePicker(load: () -> List<String>?, io: CoroutineDispatcher, onPick: (Condition.MeldMode) -> Unit, onDismiss: () -> Unit) {
    val read = readOnOpen(io, load)
    SheetScaffold(title = stringResource(R.string.conditions_kind_meld), onDismiss = onDismiss) {
        if (read != null) {
            val modes = read.value
            when {
                modes == null -> Hint(stringResource(R.string.conditions_meld_unknown))
                modes.isEmpty() -> Hint(stringResource(R.string.conditions_meld_none))
                else -> modes.forEach { m ->
                    SheetCard(icon = null, title = m, onClick = { onPick(Condition.MeldMode(m)) }, modifier = Modifier.testTag("meld-mode-$m"))
                }
            }
        }
    }
}
