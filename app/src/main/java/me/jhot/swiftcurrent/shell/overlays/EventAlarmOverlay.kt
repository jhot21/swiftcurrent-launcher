package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.shell.EventOverlayActions
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.produceIo
import me.jhot.swiftcurrent.ui.agenda.EventAlarmSheet
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun EventAlarmOverlay(
    overlay: Overlay.EventAlarm,
    io: CoroutineDispatcher,
    isNotHome: () -> Boolean,
    actions: EventOverlayActions,
    now: Instant,
    zone: ZoneId,
    onShowAgenda: () -> Unit,
) {
    // The home role is a binder call, so it is read off the main thread. No warning until the answer is
    // in: it would otherwise flash for the many who do have the launcher as home.
    val warnNotHome by produceIo(false, io, overlay.event) { isNotHome() }
    val noClock = stringResource(R.string.alarm_no_clock)
    val past = stringResource(R.string.alarm_past)
    EventAlarmSheet(
        event = overlay.event,
        now = now,
        zone = zone,
        warnNotHome = warnNotHome,
        onSave = { rule ->
            onShowAgenda()
            actions.create(overlay.event, rule, noClock, past)
        },
        onDismiss = onShowAgenda,
    )
}
