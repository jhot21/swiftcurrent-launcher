package me.jhot.swiftcurrent.clock.events

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** How the agenda's sheet places an event alarm: minutes before the start, or a picked instant. */
sealed interface EventTiming {
    data class BeforeStart(val minutes: Int) : EventTiming
    data class At(val instant: Instant) : EventTiming

    /** When it rings for an event starting at [eventStart], on the minute. */
    fun ringsAt(eventStart: Instant): Instant = when (this) {
        is BeforeStart -> eventStart.minus(Duration.ofMinutes(minutes.toLong()))
        is At -> instant
    }.truncatedTo(ChronoUnit.MINUTES)
}

/** When an event alarm rings, from its own rule; null for any other kind. */
fun Alarm.eventRingsAt(): Instant? = when (val r = rule) {
    is Rule.EventOffset -> FollowCalendar.ringsAt(r)
    is Rule.EventFixed -> r.at
    else -> null
}

/**
 * The launcher's side of event alarms: it writes the alarm store and asks the alarm process to act on it, never
 * setting anything with the system itself. One alarm per occurrence.
 */
class EventAlarms(
    private val store: AlarmStore,
    /** Asks the alarm process to bring every alarm up to date with the store. */
    private val reconcile: () -> Unit,
    private val now: () -> Instant,
    /** The label for an event with no title. */
    private val untitled: String,
) {
    private val lock = Mutex()

    /** Every stored event alarm, dropped ones included. */
    val all: Flow<List<Alarm>> = store.alarms.map { alarms -> alarms.filter { it.rule.eventLink != null } }

    /** Replaces whatever alarm the occurrence had. False, saving nothing, when its time has already passed. */
    suspend fun create(event: AgendaEvent, timing: EventTiming): Boolean = lock.withLock {
        val at = timing.ringsAt(event.start)
        if (!FollowCalendar.canSave(at, now())) return@withLock false
        val link = FollowCalendar.link(event)
        val rule = when (timing) {
            is EventTiming.BeforeStart -> Rule.EventOffset(timing.minutes, link)
            is EventTiming.At -> Rule.EventFixed(at, link)
        }
        val replaced = forOccurrence(event.key)
        // The new one first: cut off between the two writes, the occurrence has two alarms rather than none.
        store.save(Alarm(0, rule, event.title?.takeIf { it.isNotBlank() } ?: untitled, enabled = true))
        replaced.forEach { store.delete(it.id) }
        reconcile()
        true
    }

    /**
     * The owner's removal from the event's menu. By occurrence, so an alarm the calendar check replaced since the menu
     * was drawn goes too.
     */
    suspend fun removeFor(key: OccurrenceKey) = lock.withLock {
        forOccurrence(key).forEach { store.delete(it.id) }
        reconcile()
    }

    private suspend fun forOccurrence(key: OccurrenceKey) = store.readAll().map { it.first }.filter { it.rule.eventLink?.key == key }
}
