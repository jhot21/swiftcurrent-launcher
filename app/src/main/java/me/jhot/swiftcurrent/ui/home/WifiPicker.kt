package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.context.WifiProblem
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.WifiState
import me.jhot.swiftcurrent.core.orElse
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens

/**
 * What the Wi-Fi picker loads once: the connection now, the names joined before (most recent first) and
 * what stops names being read.
 */
data class WifiChoices(val current: WifiState?, val seen: List<String>, val problem: WifiProblem? = null)

/**
 * The rows under the current network. Joined names in range lead. Then, to pick a Connected network, the
 * other joined ones, so neighbors' networks do not bury them; to pick a Nearby one, the others in range.
 */
internal fun pickerNames(current: String?, seen: List<String>, nearby: List<String>, nearbyMode: Boolean): List<String> {
    val inRange = nearby.toSet()
    val (near, far) = seen.partition { it in inRange }
    val strangers = nearby.distinct() - seen.toSet()
    val ordered = if (nearbyMode) near + strangers + far else near + far + strangers
    return ordered - listOfNotNull(current).toSet()
}

/**
 * Picks a Wi-Fi network, to be connected to or nearby: a field that narrows the list and offers to add what
 * was typed, then the current network, those joined before, each of which can be forgotten, and those in
 * range. A pick is by name alone; access points are pinned on the card.
 */
@Composable
internal fun WifiPicker(
    /** Names in range, strongest first. Live, since a scan can land while the picker is open. */
    inRange: List<String>,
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
    var nearbyMode by rememberSaveable { mutableStateOf(false) }
    fun pick(name: String) = onPick(Condition.Wifi(name, nearby = nearbyMode))
    val choices = read?.value
    val current = (choices?.current as? WifiState.Connected)?.ssid
    val joined = choices?.seen.orEmpty().filterNot { it in forgotten }
    val names = pickerNames(current, joined, inRange, nearbyMode)
    val listed = listOfNotNull(current) + names
    // A keyboard adds a space after a suggestion, and a name with one would never match with nothing to show for
    // it. A network that really ends in a space can still be picked from the list.
    val query = typed.trim()
    fun matches(name: String) = name.contains(query, ignoreCase = true)
    // Names differ by case, so only the same casing counts as already listed.
    val canAdd = query.isNotEmpty() && query !in listed
    val scroll = rememberScrollState()
    // What adding offers is at the top, wherever the list had got to.
    LaunchedEffect(query) { scroll.scrollTo(0) }
    fun done() {
        if (query.isEmpty()) return
        pick(listed.firstOrNull { it == query } ?: listed.firstOrNull { it.equals(query, ignoreCase = true) } ?: query)
    }
    SheetScaffold(
        title = stringResource(R.string.conditions_wifi_picker),
        onDismiss = onDismiss,
        tall = true,
        scrollState = scroll,
        header = {
            WifiModeToggle(nearbyMode) { nearbyMode = it }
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
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().testTag("wifi-name-field"),
                )
            }
        },
    ) {
        if (canAdd) {
            SheetCard(
                icon = null, title = stringResource(R.string.conditions_wifi_add_name, query),
                onClick = { pick(query) }, modifier = Modifier.testTag("wifi-name-add"),
            )
        }
        if (current != null && matches(current)) {
            SheetCard(
                icon = null, title = current, description = stringResource(R.string.conditions_wifi_current),
                onClick = { pick(current) }, modifier = Modifier.testTag("wifi-current"),
            )
        }
        if (choices?.current is WifiState.Hidden) Hint(stringResource(R.string.conditions_wifi_hidden))
        val nearbyLabel = stringResource(R.string.conditions_wifi_nearby)
        if (nearbyMode && choices != null && inRange.isEmpty()) {
            val why = when (choices.problem) {
                WifiProblem.LocationOff -> R.string.conditions_wifi_location_off
                WifiProblem.NeedsPermission -> R.string.conditions_wifi_needs_permission
                null -> R.string.conditions_wifi_none_nearby
            }
            Hint(stringResource(why))
        }
        for (name in names.filter(::matches)) key(name) {
            SheetCard(
                icon = null, title = name, description = nearbyLabel.takeIf { name in inRange },
                onClick = { pick(name) }, modifier = Modifier.testTag("wifi-seen-$name"),
                trailing = if (name in joined) {
                    {
                        RemoveButton(stringResource(R.string.conditions_wifi_forget, name), "wifi-forget-$name") {
                            forgotten = forgotten + name
                            scope.launch(io) { orElse(Unit) { forget(name) } }
                        }
                    }
                } else {
                    null
                },
            )
        }
    }
}
