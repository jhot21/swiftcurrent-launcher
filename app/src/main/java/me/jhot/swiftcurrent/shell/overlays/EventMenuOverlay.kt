package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.EventLink
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.shell.EventMenuEntry
import me.jhot.swiftcurrent.shell.EventOverlayActions
import me.jhot.swiftcurrent.shell.Overlay
import me.jhot.swiftcurrent.shell.produceIo
import me.jhot.swiftcurrent.ui.agenda.EventMenuItem
import me.jhot.swiftcurrent.ui.agenda.EventMenuSheet
import java.time.ZoneId
import java.util.Locale

/** The long-press menu of an agenda event. [sendTargets] are read when the agenda opens, not here. */
@Composable
internal fun EventMenuOverlay(
    overlay: Overlay.EventMenu,
    io: CoroutineDispatcher,
    readDescription: (Long) -> String?,
    actions: EventOverlayActions,
    sendTargets: Set<String>,
    title: String,
    alarmRows: List<Alarm>,
    zone: ZoneId,
    locale: Locale,
    onLaunching: () -> Unit,
    onAlarmSheet: () -> Unit,
    onShowAgenda: () -> Unit,
    onHide: () -> Unit,
) {
    val event = overlay.event
    val description by produceIo<String?>(null, io, event) { readDescription(event.eventId) }
    val openLink = stringResource(R.string.event_menu_open_link)
    val openMaps = stringResource(R.string.event_menu_open_maps)

    val items = actions.menu(event.location, description, sendTargets).map { entry ->
        when (entry) {
            is EventMenuEntry.Send -> {
                val action = entry.action
                EventMenuItem("event-menu-${action.id}", stringResource(action.label), action.icon) {
                    onLaunching()
                    actions.send(action, event, title, zone, locale)
                }
            }
            is EventMenuEntry.Link -> {
                val maps = entry.link.kind == EventLink.Kind.MAPS
                EventMenuItem(
                    if (maps) "event-menu-maps" else "event-menu-link",
                    if (maps) openMaps else openLink,
                    if (maps) EventMenuIcon.MAP else EventMenuIcon.LINK,
                ) {
                    onLaunching()
                    actions.open(entry.link)
                }
            }
        }
    }
    EventMenuSheet(
        title = title,
        hasAlarm = actions.hasAlarm(alarmRows, event.key),
        onCreate = onAlarmSheet,
        onChange = onAlarmSheet,
        onRemove = {
            onShowAgenda()
            actions.removeFor(event.key)
        },
        onDismiss = onShowAgenda,
        extras = items,
        onHide = onHide,
    )
}
