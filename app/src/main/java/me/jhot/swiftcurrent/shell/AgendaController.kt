package me.jhot.swiftcurrent.shell

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.CalendarAccess
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.events.eventLink
import me.jhot.swiftcurrent.clock.events.eventRingsAt
import java.time.Instant
import java.time.ZoneId

private const val AGENDA_DAYS = 14

data class AgendaState(
    /** Assumed until read, so search does not ask for a permission it may already have. */
    val contactsGranted: Boolean = true,
    val calendarGranted: Boolean = false,
    val events: List<AgendaEvent> = emptyList(),
    val now: Instant,
    val zone: ZoneId,
    val storedAlarms: List<Alarm> = emptyList(),
) {
    /**
     * The stored event alarms still worth showing. One ringing, snoozed or past lasts until it is stopped or the next
     * recompute, and showing it would claim an alarm still to come. A switched-off one still to come is kept, so its
     * event does not look as if it had none. A dropped one is past by definition and is explained until its event starts.
     */
    val alarmRows: List<Alarm>
        get() = storedAlarms.filter {
            if (it.dropped) {
                it.rule.eventLink?.start?.isAfter(now) == true
            } else {
                it.eventRingsAt()?.isAfter(now) == true
            }
        }
}

/** What the agenda knows: permissions, upcoming events, the time they were read at, and the stored event alarms. */
class AgendaController(private val deps: LauncherDependencies, private val io: CoroutineDispatcher) {
    private val _state = MutableStateFlow(AgendaState(now = Instant.ofEpochMilli(deps.clock.nowMs()), zone = deps.clock.zone()))
    val state: StateFlow<AgendaState> = _state.asStateFlow()

    /**
     * Permissions are granted or revoked in system settings, so they are read again with every refresh: on collection
     * and then on each minute tick.
     */
    suspend fun refreshOnTicks(enabledCalendars: Set<Long>?) {
        deps.clock.minuteTicks().collect { refresh(enabledCalendars) }
    }

    suspend fun followAlarms() {
        deps.eventAlarms?.all?.collect { rows -> _state.update { it.copy(storedAlarms = rows) } }
    }

    private suspend fun refresh(enabledCalendars: Set<Long>?) {
        val read = try {
            withContext(io) {
                val now = Instant.ofEpochMilli(deps.clock.nowMs())
                val calendar = if (deps.permissions.calendarGranted()) deps.calendar.load(now, AGENDA_DAYS, enabledCalendars) else CalendarAccess.Denied
                Read(deps.permissions.contactsGranted(), calendar, now, deps.clock.zone())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        // Applied after the return to this context, so a cancelled refresh writes nothing.
        _state.update {
            it.copy(
                contactsGranted = read.contacts,
                calendarGranted = read.calendar is CalendarAccess.Granted,
                events = (read.calendar as? CalendarAccess.Granted)?.events.orEmpty(),
                now = read.now,
                zone = read.zone,
            )
        }
    }

    private class Read(val contacts: Boolean, val calendar: CalendarAccess, val now: Instant, val zone: ZoneId)
}
