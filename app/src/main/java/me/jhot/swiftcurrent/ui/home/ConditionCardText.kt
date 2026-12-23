package me.jhot.swiftcurrent.ui.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.core.Condition

/** What a condition's card says. A null [brokenMessage] is a kind that can never be broken. */
internal data class ConditionCardText(
    val kind: String,
    val subject: String,
    val on: String,
    val off: String,
    @StringRes val brokenMessage: Int?,
)

@Composable
internal fun Condition.cardText(): ConditionCardText = when (this) {
    is Condition.Bluetooth -> ConditionCardText(
        kind = stringResource(R.string.conditions_kind_bluetooth),
        subject = if (address == null) stringResource(R.string.conditions_any_bluetooth) else name,
        on = stringResource(R.string.conditions_connected),
        off = stringResource(R.string.conditions_not_connected),
        brokenMessage = R.string.conditions_broken_device,
    )
    is Condition.MeldMode -> ConditionCardText(
        kind = stringResource(R.string.conditions_kind_meld),
        subject = mode,
        on = stringResource(R.string.conditions_active),
        off = stringResource(R.string.conditions_inactive),
        brokenMessage = R.string.conditions_broken_mode,
    )
    is Condition.Wifi -> ConditionCardText(
        kind = stringResource(R.string.conditions_kind_wifi),
        subject = ssid,
        on = stringResource(R.string.conditions_wifi_when),
        off = stringResource(R.string.conditions_wifi_when_not),
        brokenMessage = null,
    )
}
