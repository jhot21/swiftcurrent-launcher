package me.jhot.swiftcurrent.alarms

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.clock.OccurrenceKey
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

enum class CreateResult { SAVED, PAST, NO_CLOCK }

/**
 * Keeps the stored alarms, the calendar and the clock app in step. Every entry point holds the same lock, so two
 * triggers can never hand one alarm over twice. State is written before each clock request, since the request
 * itself resumes Home, which reconciles again.
 */
class EventAlarms(
    private val store: EventAlarmStore,
    private val calendar: CalendarRepository,
    private val platform: AlarmPlatform,
    private val now: () -> Instant,
    private val zone: () -> ZoneId,
    private val label: (title: String?, start: Instant) -> String,
) {
    private val lock = Mutex()

    val all: Flow<List<EventAlarm>> get() = store.all
    val isHome: Boolean get() = platform.isHome()

    suspend fun reconcile() = locked {
        // The wake-up that got us here is used up, so the next one is scheduled even when something below throws.
        try {
            deleteExpired()
            if (store.read().isNotEmpty()) {
                followCalendar()
                if (platform.canLaunch()) {
                    if (!platform.screenOn()) removePending()
                    handOverDue()
                }
            }
        } finally {
            scheduleNext()
        }
    }

    /** Replaces whatever alarm this occurrence had. */
    suspend fun create(event: AgendaEvent, rule: AlarmRule): CreateResult = locked {
        val at = AlarmRules.alarmAt(rule, event.start)
        if (!AlarmRules.canSave(at, now())) return@locked CreateResult.PAST
        val alarm = EventAlarm(
            id = 0, key = event.key, calendarId = event.calendarId, title = event.title, eventStart = event.start,
            rule = rule, at = at, label = label(event.title, event.start), state = AlarmState.WAITING,
        )
        val rows = store.read()
        // Clock alarms that must go first: this occurrence's, and any pending removal that shares the new label,
        // which a later dismissal by label could not tell apart from the new one.
        val inClock = rows.filter {
            (it.state == AlarmState.IN_CLOCK && it.key == event.key) || (it.state == AlarmState.REMOVE && it.label == alarm.label)
        }
        val held = rows.filter { it.key == event.key && (it.state == AlarmState.WAITING || it.state == AlarmState.DROPPED) }
        var dismissed = false
        for (old in inClock) {
            if (!dismiss(old)) return@locked CreateResult.NO_CLOCK
            dismissed = true
        }
        var result = CreateResult.SAVED
        if (platform.canLaunch() && AlarmRules.isDue(at, now(), zone())) {
            if (handOver(alarm)) {
                held.forEach { store.delete(it.id) }
            } else {
                result = CreateResult.NO_CLOCK
            }
        } else {
            held.forEach { store.delete(it.id) }
            store.save(alarm)
        }
        if (dismissed) platform.returnHome()
        scheduleNext()
        result
    }

    /** The owner's own removal, so the clock app may come forward whatever the screen is doing. */
    suspend fun remove(id: Long) = locked {
        val alarm = store.read().firstOrNull { it.id == id }
        if (alarm != null) {
            if (alarm.state == AlarmState.IN_CLOCK || alarm.state == AlarmState.REMOVE) {
                if (dismiss(alarm)) platform.returnHome()
            } else {
                store.delete(id)
            }
        }
        scheduleNext()
    }

    /**
     * The owner's removal from the event's menu. By occurrence and under the lock, so a reconcile that replaced the
     * rows since the menu was drawn cannot leave the replacement behind.
     */
    suspend fun removeFor(key: OccurrenceKey) = locked {
        var dismissed = false
        for (alarm in store.read().filter { it.key == key }) {
            if (alarm.state == AlarmState.IN_CLOCK || alarm.state == AlarmState.REMOVE) {
                if (dismiss(alarm)) dismissed = true
            } else {
                store.delete(alarm.id)
            }
        }
        if (dismissed) platform.returnHome()
        scheduleNext()
    }

    // Not cancellable: stopping between a clock request and its record would leave the two disagreeing.
    private suspend fun <T> locked(block: suspend () -> T): T = lock.withLock { withContext(NonCancellable) { block() } }

    private suspend fun deleteExpired() {
        val t = now()
        store.read()
            // A dropped alarm is already past; it stays to be explained until the event itself starts.
            .filter { !(if (it.state == AlarmState.DROPPED) it.eventStart else it.at).isAfter(t) }
            .forEach { store.delete(it.id) }
    }

    private suspend fun followCalendar() {
        val rows = store.read()
        if (rows.isEmpty()) return
        val t = now()
        val from = minOf(rows.minOf { it.eventStart }, t).minus(SLACK)
        // A failed read says nothing about the events, so nothing may change on the strength of it.
        val events = calendar.alarmEvents(from, t.plus(HORIZON)) ?: return
        for (row in rows) {
            val next = AlarmChanges.apply(row, AlarmChanges.match(row, events, zone()), t, label)
            if (next == listOf(row)) continue
            if (next.none { it.id == row.id }) store.delete(row.id)
            next.forEach { store.save(it) }
        }
    }

    private suspend fun removePending() {
        var removed = false
        for (alarm in store.read().filter { it.state == AlarmState.REMOVE }) {
            if (dismiss(alarm)) removed = true
        }
        if (removed) platform.returnHome()
    }

    private suspend fun handOverDue() {
        val rows = store.read()
        val blocked = rows.filter { it.state == AlarmState.REMOVE }.map { it.label }.toSet()
        rows.filter { it.state == AlarmState.WAITING && it.label !in blocked && AlarmRules.isDue(it.at, now(), zone()) }
            .forEach { handOver(it) }
    }

    /** True when the clock took it; otherwise the row is put back as it was (or not kept at all if it was new). */
    private suspend fun handOver(alarm: EventAlarm): Boolean {
        val id = store.save(alarm.copy(state = AlarmState.IN_CLOCK))
        if (platform.set(alarm.at, alarm.label)) {
            // The clock drops a request that arrives while it is still handling the one before.
            platform.settle()
            return true
        }
        if (alarm.id == 0L) store.delete(id) else store.save(alarm)
        return false
    }

    private suspend fun dismiss(alarm: EventAlarm): Boolean {
        store.delete(alarm.id)
        if (!platform.dismiss(alarm.label)) {
            store.save(alarm)
            return false
        }
        platform.settle()
        return true
    }

    private suspend fun scheduleNext() = platform.schedule(AlarmRules.nextWake(store.read(), now()))

    private companion object {
        /** An all-day event's own times can sit a day away from the instant stored for it. */
        val SLACK: Duration = Duration.ofDays(1)

        /** As far ahead as search reads, so a long postponement is still a move and not a deletion. */
        val HORIZON: Duration = Duration.ofDays(365)
    }
}
