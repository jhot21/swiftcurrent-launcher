package me.jhot.swiftcurrent.ui.agenda

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.SheetCard
import me.jhot.swiftcurrent.ui.design.SheetScaffold
import me.jhot.swiftcurrent.ui.design.Tokens

/**
 * Asks before an event is hidden for good: nothing is stored until a choice is tapped. Cancel is first, takes focus and
 * is what the scrim and Back do, so the way out is the default. A [repeating] event offers its one occurrence or the
 * whole series; a one-off, a single choice.
 */
@Composable
fun EventHideSheet(
    title: String,
    repeating: Boolean,
    onHideOccurrence: () -> Unit,
    onHideSeries: () -> Unit,
    onCancel: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SheetScaffold(title = title, onDismiss = onCancel) {
        AppText(
            stringResource(if (repeating) R.string.event_hide_warning_repeating else R.string.event_hide_warning_one),
            AppType.label, color = Tokens.dimText,
        )
        SheetCard(
            icon = null, title = stringResource(R.string.event_hide_cancel),
            onClick = onCancel, modifier = Modifier.focusRequester(focus).testTag("event-hide-cancel"),
        )
        SheetCard(
            icon = { HideGlyph() },
            title = stringResource(if (repeating) R.string.event_hide_this else R.string.event_hide_one),
            onClick = onHideOccurrence, modifier = Modifier.testTag("event-hide-occurrence"),
        )
        if (repeating) {
            SheetCard(
                icon = { HideGlyph() }, title = stringResource(R.string.event_hide_series),
                onClick = onHideSeries, modifier = Modifier.testTag("event-hide-series"),
            )
        }
    }
}

@Composable
private fun HideGlyph() = ItemGlyph(EventMenuIcon.HIDE)
