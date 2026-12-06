package me.jhot.swiftcurrent.clock.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Schedule
import me.jhot.swiftcurrent.clock.api.MAX_ALARMS
import me.jhot.swiftcurrent.clock.events.eventRingsAt
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What a card says where Clock puts the days. */
sealed interface Day {
    data class Weekly(val days: Set<DayOfWeek>) : Day
    data object Today : Day
    data object Tomorrow : Day
    data class On(val date: LocalDate) : Day

    /** "<title>, N min before". */
    data class Event(val title: String, val minutes: Int) : Day

    /** An event alarm at a picked time: the title, with the time on the card. */
    data class EventAt(val title: String) : Day

    /** A one-off or dated alarm switched off. */
    data object NotScheduled : Day
}

/** One card of the list. [time] is the time of day it rings; [on] is its switch. */
data class AlarmCard(
    val alarm: Alarm,
    val time: LocalTime,
    val on: Boolean,
    val day: Day,
    /** When it rings next, never the silence deadline of a ring under way; null if it is off. */
    val nextRing: Instant?,
    val snoozedUntil: Instant? = null,
    val ringing: Boolean = false,
)

/**
 * What the editor holds until Save. [date] is a scheduled date (Clock's "Schedule alarm"), null for the next time the
 * clock reads [time] or for a weekly alarm; [pause] is only kept with [days]. An event alarm keeps its [event] rule:
 * only its name, sound and vibration are edited.
 */
data class AlarmDraft(
    val id: Long = 0,
    val time: LocalTime,
    val days: Set<DayOfWeek> = emptySet(),
    val date: LocalDate? = null,
    val pause: ClosedRange<LocalDate>? = null,
    val label: String = "",
    val vibrate: Boolean = true,
    /** Null is the default sound. */
    val ringtone: String? = null,
    val event: Rule? = null,
) {
    /** Clearing the last day makes a one-off, which has no pause; picking a day makes it weekly, which has no date. */
    fun withDay(day: DayOfWeek, on: Boolean): AlarmDraft {
        val days = if (on) days + day else days - day
        return copy(days = days, pause = pause.takeIf { days.isNotEmpty() }, date = date.takeIf { days.isEmpty() })
    }
}

sealed interface SaveResult {
    /** [ringsAt] null when it never rings again (an event alarm whose time has passed). */
    data class Saved(val id: Long, val ringsAt: Instant?) : SaveResult

    /** The scheduled date and time are already past. */
    data object PastDate : SaveResult

    /** At [MAX_ALARMS] already. */
    data object TooMany : SaveResult

    /** Deleted meanwhile (it rang and was a one-off, say): nothing was written. */
    data object Gone : SaveResult
}

/**
 * The alarm list and editor's logic, so the screens only draw. It writes the alarm store and asks the alarm process to
 * act ([reconcile]), as [me.jhot.swiftcurrent.clock.events.EventAlarms] does, and never touches an occurrence: a
 * change to an alarm that is ringing or snoozed is a new revision, which the engine carries on or ends
 * (`Lifecycle.edited`). Each change to an existing alarm is made only if the alarm process did not write it meanwhile,
 * and is worked out again on the new state if it did.
 */
class AlarmsPresenter(
    private val store: AlarmStore,
    private val reconcile: () -> Unit,
    private val now: () -> Instant,
    private val zone: () -> ZoneId,
) {
    private val lock = Mutex()

    /** Soonest first; switched-off alarms last, by time of day. */
    val cards: Flow<List<AlarmCard>> = combine(store.alarms, store.occurrences) { alarms, occurrences ->
        val byId = occurrences.associateBy { it.alarmId }
        cards(alarms.map { it to byId[it.id] }, now(), zone())
    }

    /** The soonest ring of any alarm, for "next alarm" lines; never a silence deadline. */
    suspend fun nextAlarm(): Instant? {
        val now = now()
        val zone = zone()
        return store.readAll().mapNotNull { (alarm, occ) -> nextRing(alarm, occ, now, zone) }.minOrNull()
    }

    /** The editor's starting point for a stored alarm; null if it is gone. */
    suspend fun draftFor(id: Long): AlarmDraft? = store.alarm(id)?.let { draftOf(it, now(), zone()) }

    /** Switches an alarm on or off. False, writing nothing, if it is gone or can no longer ring. */
    suspend fun toggle(id: Long, on: Boolean): Boolean = lock.withLock {
        val changed = change(id) { alarm ->
            if (!on) return@change alarm.copy(enabled = false)
            if (alarm.dropped) return@change null
            val now = now()
            val zone = zone()
            val rule = when (val r = alarm.rule) {
                // Ruling R4: the engine reports a past one-off as missed, so it is moved to the next such time.
                is Rule.Once -> if (Schedule.nextRing(r, now, zone) == null) Schedule.oneOff(r.time, now, zone) else r
                else -> r
            }
            if (Schedule.nextRing(rule, now, zone) == null) return@change null
            alarm.copy(enabled = true, rule = rule)
        }
        if (changed != null) reconcile()
        changed != null
    }

    /** A new alarm from the time picker, on and ringing the next time the clock reads [time], as Clock makes one. */
    suspend fun create(time: LocalTime): SaveResult = save(AlarmDraft(time = time))

    /** Writes the draft and switches the alarm on. */
    suspend fun save(draft: AlarmDraft): SaveResult = lock.withLock {
        val now = now()
        val zone = zone()
        val rule = draft.event ?: ruleOf(draft, now, zone) ?: return@withLock SaveResult.PastDate
        val result = if (draft.id == 0L) {
            if (store.readAll().size >= MAX_ALARMS) return@withLock SaveResult.TooMany
            val alarm = Alarm(0, rule, draft.label.trim(), enabled = true, vibrate = draft.vibrate, ringtone = draft.ringtone)
            SaveResult.Saved(store.save(alarm), Schedule.nextRing(rule, now, zone))
        } else {
            change(draft.id) {
                it.copy(rule = rule, label = draft.label.trim(), enabled = true, vibrate = draft.vibrate, ringtone = draft.ringtone)
            }?.let { SaveResult.Saved(it.id, Schedule.nextRing(rule, now, zone)) } ?: SaveResult.Gone
        }
        reconcile()
        result
    }

    suspend fun delete(id: Long) = lock.withLock {
        store.delete(id)
        reconcile()
    }

    /** The draft rung once on [date] instead of by days; null if [date] is already past. */
    fun scheduleDate(draft: AlarmDraft, date: LocalDate): AlarmDraft? {
        if (date < now().atZone(zone()).toLocalDate()) return null
        return draft.copy(date = date, days = emptySet(), pause = null)
    }

    /** The draft's weekly rings skipped from [start] to [end], both included; null unless weekly and in order. */
    fun pause(draft: AlarmDraft, start: LocalDate, end: LocalDate): AlarmDraft? {
        if (draft.days.isEmpty() || end < start) return null
        return draft.copy(pause = start..end)
    }

    /**
     * Applies [edit] to the stored alarm if the alarm process has not changed it in between, else reads again and
     * retries. Returns what was written, or null if the alarm is gone, [edit] refused, or it kept changing.
     */
    private suspend fun change(id: Long, edit: (Alarm) -> Alarm?): Alarm? {
        repeat(TRIES) {
            val (alarm, occ) = store.readAll().firstOrNull { it.first.id == id } ?: return null
            val changed = edit(alarm) ?: return null
            if (store.replace(id, alarm.revision to occ, changed)) return changed
        }
        return null
    }

    companion object {
        private const val TRIES = 5

        fun cards(rows: List<Pair<Alarm, Occurrence?>>, now: Instant, zone: ZoneId): List<AlarmCard> {
            val cards = rows.map { (alarm, occ) -> card(alarm, occ, now, zone) }
            val (on, off) = cards.partition { it.on }
            return on.sortedWith(compareBy({ sortKey(it) }, { it.alarm.id })) +
                off.sortedWith(compareBy({ it.time }, { it.alarm.id }))
        }

        // A ring under way first, then by when each rings.
        private fun sortKey(card: AlarmCard): Instant = when {
            card.ringing -> Instant.MIN
            else -> card.snoozedUntil ?: card.nextRing ?: Instant.MAX
        }

        private fun card(alarm: Alarm, occ: Occurrence?, now: Instant, zone: ZoneId): AlarmCard {
            val on = alarm.enabled && !alarm.dropped
            val today = now.atZone(zone).toLocalDate()
            val title = alarm.rule.let { (it as? Rule.EventOffset)?.event ?: (it as? Rule.EventFixed)?.event }?.title
                ?.takeIf { it.isNotBlank() } ?: alarm.label
            val day = when (val r = alarm.rule) {
                is Rule.Weekly -> Day.Weekly(r.days)
                is Rule.Once -> when {
                    !on -> Day.NotScheduled
                    r.date == today -> Day.Today
                    r.date == today.plusDays(1) -> Day.Tomorrow
                    else -> Day.On(r.date)
                }
                is Rule.EventOffset -> Day.Event(title, r.minutes)
                is Rule.EventFixed -> Day.EventAt(title)
            }
            val time = when (val r = alarm.rule) {
                is Rule.Weekly -> r.time
                is Rule.Once -> r.time
                else -> alarm.eventRingsAt()!!.atZone(zone).toLocalTime()
            }
            return AlarmCard(
                alarm = alarm,
                time = time,
                on = on,
                day = day,
                nextRing = if (on) nextRing(alarm, occ, now, zone) else null,
                snoozedUntil = occ?.takeIf { on && it.phase == Phase.SNOOZED }?.ringsAt,
                ringing = on && occ?.phase == Phase.RINGING,
            )
        }

        /**
         * When [alarm] rings next: a snooze's end, the occurrence waiting, or for one ringing now the rule's next ring
         * after it. Never the ring's silence deadline, which is only a backstop.
         */
        fun nextRing(alarm: Alarm, occ: Occurrence?, now: Instant, zone: ZoneId): Instant? {
            if (!alarm.enabled || alarm.dropped) return null
            return when (occ?.phase) {
                null -> Schedule.nextRing(alarm.rule, now, zone)
                Phase.RINGING -> Schedule.nextRing(alarm.rule, maxOf(occ.scheduledFor, now), zone)
                Phase.WAITING, Phase.NOT_SCHEDULED, Phase.SNOOZED -> occ.ringsAt
            }
        }

        /** A stored alarm as the editor shows it. A one-off whose date is past or next is a plain one-off again. */
        fun draftOf(alarm: Alarm, now: Instant, zone: ZoneId): AlarmDraft {
            val base = AlarmDraft(
                id = alarm.id,
                time = LocalTime.MIDNIGHT,
                label = alarm.label,
                vibrate = alarm.vibrate,
                ringtone = alarm.ringtone,
            )
            return when (val r = alarm.rule) {
                is Rule.Weekly -> base.copy(time = r.time, days = r.days, pause = r.pause)
                is Rule.Once -> {
                    val scheduled = r != Schedule.oneOff(r.time, now, zone) && Schedule.nextRing(r, now, zone) != null
                    base.copy(time = r.time, date = r.date.takeIf { scheduled })
                }
                else -> base.copy(time = alarm.eventRingsAt()!!.atZone(zone).toLocalTime(), event = r)
            }
        }

        /** The rule [draft] stands for; null if its scheduled date and time are past. */
        fun ruleOf(draft: AlarmDraft, now: Instant, zone: ZoneId): Rule? = when {
            draft.days.isNotEmpty() -> Rule.Weekly(draft.time, draft.days, draft.pause)
            draft.date != null -> Rule.Once(draft.time, draft.date).takeIf { Schedule.nextRing(it, now, zone) != null }
            else -> Schedule.oneOff(draft.time, now, zone)
        }
    }
}
