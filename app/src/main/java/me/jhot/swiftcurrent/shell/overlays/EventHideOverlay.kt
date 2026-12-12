package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import me.jhot.swiftcurrent.agenda.AgendaHiding
import me.jhot.swiftcurrent.core.HiddenEvent
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.ui.agenda.EventHideSheet

/** The confirmation for hiding an agenda event; [onHide] is given what to keep, and the shell stores it. */
@Composable
internal fun EventHideOverlay(
    overlay: Overlay.EventHide,
    title: String,
    onHide: (HiddenEvent) -> Unit,
    onCancel: () -> Unit,
) {
    val event = overlay.event
    val occurrence = AgendaHiding.occurrence(event)
    EventHideSheet(
        title = title,
        repeating = occurrence != null,
        onHideOccurrence = { onHide(occurrence ?: AgendaHiding.series(event)) },
        onHideSeries = { onHide(AgendaHiding.series(event)) },
        onCancel = onCancel,
    )
}
