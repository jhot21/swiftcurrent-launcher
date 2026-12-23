package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.context.WifiProblem
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.WifiState
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens

/**
 * What only a Wi-Fi card has: why the name cannot be read, if it cannot, and the access points the
 * condition is pinned to. [now] is the connection, which is what "Add current access point" would pin.
 */
@Composable
internal fun WifiCardExtras(
    condition: Condition.Wifi,
    now: WifiState?,
    problem: WifiProblem?,
    onChange: (Condition.Wifi) -> Unit,
    onAllow: () -> Unit,
    onOpenLocationSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (problem != null) {
            val (text, action) = when (problem) {
                WifiProblem.NeedsPermission -> R.string.conditions_wifi_needs_permission to onAllow
                WifiProblem.LocationOff -> R.string.conditions_wifi_location_off to onOpenLocationSettings
            }
            // Underlined rather than a button: it explains first, and fixes on a tap.
            Box(Modifier.testTag("wifi-problem").clickable(role = Role.Button, onClick = action).padding(vertical = 8.dp)) {
                AppText(stringResource(text), AppType.label.copy(textDecoration = TextDecoration.Underline), color = Tokens.dimText)
            }
        }
        if (condition.accessPoints.isEmpty()) {
            AppText(stringResource(R.string.conditions_wifi_any_ap), AppType.label, color = Tokens.dimText)
        }
        for (bssid in condition.accessPoints) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppText(bssid, AppType.label, Modifier.weight(1f))
                RemoveButton(stringResource(R.string.conditions_wifi_remove_ap, bssid), "wifi-ap-remove-$bssid") {
                    onChange(condition.copy(accessPoints = condition.accessPoints - bssid))
                }
            }
        }
        val current = (now as? WifiState.Connected)?.takeIf { it.ssid == condition.ssid }?.bssid
            ?.takeIf { it !in condition.accessPoints }
        Box(
            Modifier.testTag("wifi-ap-add").alpha(if (current != null) 1f else 0.4f)
                .background(Tokens.sheet, Tokens.pillShape)
                .clickable(enabled = current != null, role = Role.Button) {
                    if (current != null) onChange(condition.copy(accessPoints = condition.accessPoints + current))
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) { AppText(stringResource(R.string.conditions_wifi_add_ap), AppType.label) }
    }
}
