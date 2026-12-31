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
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.clock.events.eventLink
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
    /** After an alarm is made: the notification permission is asked for then, as after a save in the alarm list. */
    private val afterSave: () -> Unit = {},
) {
    /** Installed send apps, then the event's links, then Share. */
    fun menu(location: String?, description: String?, installed: Set<String>): List<EventMenuEntry> =
        EventSendActions.apps.filter { it.isAvailable(installed) }.map { EventMenuEntry.Send(it) } +
            EventMenuActions.links(location, description).map { EventMenuEntry.Link(it) } +
            EventMenuEntry.Send(EventSendActions.share)

    /** A live alarm: a dropped one is only explained, and the menu offers to create one again. */
    fun hasAlarm(rows: List<Alarm>, key: OccurrenceKey): Boolean =
        rows.any { it.rule.eventLink?.key == key && it.enabled && !it.dropped }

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

    fun save(event: AgendaEvent, timing: EventTiming, past: String, editing: Long? = null) {
        val alarms = alarms ?: return
        scope.launch {
            // The sheet judges "past" by a time that can be a minute old.
            if (withContext(io()) { alarms.save(event, timing, editing) }) afterSave() else onNotice(past)
        }
    }

    fun remove(id: Long) {
        val alarms = alarms ?: return
        scope.launch { withContext(io()) { alarms.remove(id) } }
    }

    fun removeFor(key: OccurrenceKey) {
        val alarms = alarms ?: return
        scope.launch { withContext(io()) { alarms.removeFor(key) } }
    }
}
