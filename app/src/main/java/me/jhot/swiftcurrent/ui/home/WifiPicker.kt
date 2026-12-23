package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.WifiState
import me.jhot.swiftcurrent.core.orElse
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens

/** What the Wi-Fi picker offers: the connection now, and the names seen before, most recent first. */
data class WifiChoices(val current: WifiState?, val seen: List<String>)

/**
 * Picks a Wi-Fi network: the current one first, then others seen before, each of which can be forgotten,
 * then a typed name. A pick is by name alone; access points are pinned on the card.
 */
@Composable
internal fun WifiPicker(
    load: () -> WifiChoices?,
    forget: (String) -> Unit,
    io: CoroutineDispatcher,
    onPick: (Condition.Wifi) -> Unit,
    onDismiss: () -> Unit,
) {
    val read = readOnOpen(io, load)
    val scope = rememberCoroutineScope()
    var forgotten by remember { mutableStateOf(emptySet<String>()) }
    var typed by rememberSaveable { mutableStateOf("") }
    SheetScaffold(title = stringResource(R.string.conditions_wifi_picker), onDismiss = onDismiss) {
        val choices = read?.value
        val current = (choices?.current as? WifiState.Connected)?.ssid
        if (current != null) {
            SheetCard(
                icon = null, title = current, description = stringResource(R.string.conditions_wifi_current),
                onClick = { onPick(Condition.Wifi(current)) }, modifier = Modifier.testTag("wifi-current"),
            )
        }
        if (choices?.current is WifiState.Hidden) Hint(stringResource(R.string.conditions_wifi_hidden))
        for (name in choices?.seen.orEmpty()) {
            if (name == current || name in forgotten) continue
            SheetCard(
                icon = null, title = name, onClick = { onPick(Condition.Wifi(name)) },
                modifier = Modifier.testTag("wifi-seen-$name"),
                trailing = {
                    RemoveButton(stringResource(R.string.conditions_wifi_forget, name), "wifi-forget-$name") {
                        forgotten = forgotten + name
                        scope.launch(io) { orElse(Unit) { forget(name) } }
                    }
                },
            )
        }
        val canAdd = typed.isNotBlank()
        fun add() {
            // A keyboard adds a space after a suggestion, and a name with one would never match with nothing to
            // show for it. A network that really ends in a space can still be picked from the list.
            if (canAdd) onPick(Condition.Wifi(typed.trim()))
        }
        Box(Modifier.fillMaxWidth().background(Tokens.card, Tokens.cardShape).padding(horizontal = 20.dp, vertical = 14.dp)) {
            if (typed.isEmpty()) AppText(stringResource(R.string.conditions_wifi_name), AppType.body, color = Tokens.dimText)
            BasicTextField(
                value = typed,
                onValueChange = { typed = it },
                singleLine = true,
                textStyle = AppType.body.copy(color = Tokens.text),
                cursorBrush = SolidColor(Tokens.text),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.fillMaxWidth().testTag("wifi-name-field"),
            )
        }
        Box(
            Modifier.fillMaxWidth().testTag("wifi-name-add").alpha(if (canAdd) 1f else 0.4f)
                .background(Tokens.text, Tokens.pillShape)
                .clickable(enabled = canAdd, role = Role.Button, onClick = ::add)
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) { AppText(stringResource(R.string.conditions_wifi_add_name), AppType.body, color = Tokens.black) }
    }
}
