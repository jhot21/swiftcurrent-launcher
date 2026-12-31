package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineDispatcher
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventLink
import me.jhot.swiftcurrent.agenda.EventMenuIcon
import me.jhot.swiftcurrent.agenda.EventText
import me.jhot.swiftcurrent.shell.EventMenuEntry
import me.jhot.swiftcurrent.shell.EventOverlayActions
import me.jhot.swiftcurrent.shell.produceIo
import me.jhot.swiftcurrent.ui.agenda.EventAlarmItem
import me.jhot.swiftcurrent.ui.agenda.EventMenuItem
import me.jhot.swiftcurrent.ui.agenda.ExpandedEvent
import java.time.ZoneId
import java.util.Locale

/**
 * What the agenda shows under an open event: its description, what can be done with it and its alarms. [sendTargets]
 * are read when the agenda opens, so the chips do not arrive late. [onLaunching] closes the agenda before another app
 * starts.
 */
@Composable
internal fun EventExpansion(
    event: AgendaEvent,
    io: CoroutineDispatcher,
    readDescription: (Long) -> String?,
    actions: EventOverlayActions,
    sendTargets: Set<String>,
    title: String,
    alarms: List<EventAlarmItem>,
    canAlarm: Boolean,
    zone: ZoneId,
    locale: Locale,
    onOpenInCalendar: () -> Unit,
    onLaunching: () -> Unit,
    onAddAlarm: () -> Unit,
    onEditAlarm: (Long) -> Unit,
    onHide: () -> Unit,
) {
    val description by produceIo<String?>(null, io, event) { readDescription(event.eventId) }
    val openLink = stringResource(R.string.event_menu_open_link)
    val openMaps = stringResource(R.string.event_menu_open_maps)

    val chips = buildList {
        add(EventMenuItem("event-open", stringResource(R.string.event_open_calendar), EventMenuIcon.CALENDAR, onOpenInCalendar))
        for (entry in actions.menu(event.location, description, sendTargets)) {
            add(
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
                },
            )
        }
        add(EventMenuItem("event-menu-hide", stringResource(R.string.event_menu_hide), EventMenuIcon.HIDE, onHide))
    }
    ExpandedEvent(
        description?.let(EventText::plain),
        chips,
        alarms,
        canAlarm,
        onAddAlarm = onAddAlarm,
        onEditAlarm = onEditAlarm,
        onRemoveAlarm = actions::remove,
    )
}
