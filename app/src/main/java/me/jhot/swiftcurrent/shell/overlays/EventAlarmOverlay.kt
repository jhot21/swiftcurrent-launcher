package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.shell.EventOverlayActions
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.ui.agenda.EventAlarmSheet
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun EventAlarmOverlay(
    overlay: Overlay.EventAlarm,
    actions: EventOverlayActions,
    now: Instant,
    zone: ZoneId,
    onShowAgenda: () -> Unit,
) {
    val past = stringResource(R.string.alarm_past)
    EventAlarmSheet(
        event = overlay.event,
        now = now,
        zone = zone,
        onSave = { timing ->
            onShowAgenda()
            actions.save(overlay.event, timing, past, overlay.editing)
        },
        onDismiss = onShowAgenda,
        initial = overlay.initial,
    )
}
