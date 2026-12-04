package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.EventLink
import me.jhot.swiftcurrent.agenda.EventMenuActions
import me.jhot.swiftcurrent.agenda.LocationIntents
import me.jhot.swiftcurrent.agenda.send.EventDetails
import me.jhot.swiftcurrent.agenda.send.EventSendAction
import me.jhot.swiftcurrent.agenda.send.EventSendActions
import me.jhot.swiftcurrent.alarms.AlarmRule
import me.jhot.swiftcurrent.alarms.AlarmState
import me.jhot.swiftcurrent.alarms.CreateResult
import me.jhot.swiftcurrent.alarms.EventAlarm
import me.jhot.swiftcurrent.alarms.EventAlarms
import me.jhot.swiftcurrent.alarms.OccurrenceKey
import me.jhot.swiftcurrent.search.LaunchOutcome
import java.time.ZoneId
import java.util.Locale

/** One line in an event's menu: something to send the event to, or a link it offers. */
sealed interface EventMenuEntry {
    data class Send(val action: EventSendAction) : EventMenuEntry
    data class Link(val link: EventLink) : EventMenuEntry
}

/**
 * The event sheets' actions, so the shell only draws them. Writes and launches run on [scope] with the default
 * start: closing a sheet does not cancel one, a lock does. A send reads [description] at launch time, so a tap
 * before the sheet's own read arrived still sends the description.
 */
class EventOverlayActions(
    private val scope: CoroutineScope,
    private val io: () -> CoroutineDispatcher,
    private val alarms: EventAlarms?,
    private val launcher: Launcher,
    private val description: (Long) -> String?,
    private val startActivity: (Intent) -> LaunchOutcome,
    private val onNotice: (String) -> Unit,
) {
    /** Installed send apps, then the event's links, then Share. */
    fun menu(location: String?, description: String?, installed: Set<String>): List<EventMenuEntry> =
        EventSendActions.apps.filter { it.isAvailable(installed) }.map { EventMenuEntry.Send(it) } +
            EventMenuActions.links(location, description).map { EventMenuEntry.Link(it) } +
            EventMenuEntry.Send(EventSendActions.share)

    fun hasAlarm(rows: List<EventAlarm>, key: OccurrenceKey): Boolean =
        rows.any { it.key == key && (it.state == AlarmState.WAITING || it.state == AlarmState.IN_CLOCK) }

    fun send(action: EventSendAction, event: AgendaEvent, title: String, zone: ZoneId, locale: Locale) {
        // The description is read again inside the launch, so a tap before it first arrived still sends it.
        launcher.run {
            val details = EventDetails(event, title, description(event.eventId), zone, locale)
            startActivity(action.intent(details))
        }
    }

    fun open(link: EventLink) {
        launcher.run {
            LocationIntents.perform(link.specs) { startActivity(Intent(it.action, Uri.parse(it.uri))) }
        }
    }

    fun create(event: AgendaEvent, rule: AlarmRule, noClock: String, past: String) {
        val alarms = alarms ?: return
        scope.launch {
            when (withContext(io()) { alarms.create(event, rule) }) {
                CreateResult.NO_CLOCK -> onNotice(noClock)
                // The sheet judges "past" by a time that can be a minute old.
                CreateResult.PAST -> onNotice(past)
                CreateResult.SAVED -> Unit
            }
        }
    }

    fun removeFor(key: OccurrenceKey) {
        val alarms = alarms ?: return
        scope.launch { withContext(io()) { alarms.removeFor(key) } }
    }

    fun remove(id: Long) {
        val alarms = alarms ?: return
        scope.launch { withContext(io()) { alarms.remove(id) } }
    }
}
