package me.jhot.swiftcurrent.clock.events

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Phase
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
 * setting anything with the system itself. An occurrence can have several.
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

    /**
     * Adds an alarm to the occurrence, or changes the one with id [editing], leaving one alarm at any ring time. False,
     * saving nothing, when its time has already passed.
     *
     * A ringing or snoozed alarm is never deleted, which would stop its ring: editing one adds another beside it.
     */
    suspend fun save(event: AgendaEvent, timing: EventTiming, editing: Long? = null): Boolean = lock.withLock {
        val at = timing.ringsAt(event.start)
        if (!FollowCalendar.canSave(at, now())) return@withLock false
        val link = FollowCalendar.link(event)
        val rule = when (timing) {
            is EventTiming.BeforeStart -> Rule.EventOffset(timing.minutes, link)
            is EventTiming.At -> Rule.EventFixed(at, link)
        }
        val rows = store.readAll().filter { it.first.rule.eventLink != null }
        val busy = rows.filter { it.second?.phase == Phase.RINGING || it.second?.phase == Phase.SNOOZED }
            .map { it.first.id }.toSet()
        // By id alone: the calendar check can re-key a moved occurrence while the creator is open.
        val edited = rows.firstOrNull { it.first.id == editing }?.first
        val same = rows.map { it.first }.filter {
            it.id != editing && it.id !in busy && !it.dropped && it.rule.eventLink?.key == event.key && it.eventRingsAt() == at
        }
        val base = edited ?: same.firstOrNull()
            ?: Alarm(0, rule, event.title?.takeIf { it.isNotBlank() } ?: untitled, enabled = true)
        // A new row, so no runtime state of the old one is left behind. The new one first: cut off between the writes,
        // the occurrence has two alarms rather than none.
        store.save(base.copy(id = 0, rule = rule, enabled = true, dropped = false, revision = 0))
        (listOfNotNull(edited) + same).filter { it.id !in busy }.forEach { store.delete(it.id) }
        reconcile()
        true
    }

    /** The owner's removal of one alarm. */
    suspend fun remove(id: Long) = lock.withLock {
        store.delete(id)
        reconcile()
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
