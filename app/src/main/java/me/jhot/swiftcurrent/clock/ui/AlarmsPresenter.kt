package me.jhot.swiftcurrent.clock.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Outcome
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Schedule
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.api.MAX_ALARMS
import me.jhot.swiftcurrent.clock.engine.NOTICE_BEFORE
import me.jhot.swiftcurrent.clock.events.eventLink
import me.jhot.swiftcurrent.clock.events.eventRingsAt
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.time.DayOfWeek
import java.time.Duration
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

    /** An event alarm: the day it rings ([on]: today, tomorrow or a date), then "<title>, N min before". */
    data class Event(val title: String, val minutes: Int, val on: Day) : Day

    /** An event alarm at a picked time: the day it rings ([on]: today, tomorrow or a date), then the title, with the time on the card. */
    data class EventAt(val title: String, val on: Day) : Day

    /** A one-off or dated alarm switched off. */
    data object NotScheduled : Day

    /** A weekly alarm whose pause skips its next days: the date it rings again, named by its day if within a week. */
    data class Resume(val date: LocalDate, val withinAWeek: Boolean = true) : Day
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
    /** The ring due within the upcoming notice's lead, which Dismiss skips; null otherwise. */
    val upcoming: Token? = null,
)

/** What [AlarmsPresenter.delete] removed, so Undo can add it back. */
data class Deleted(val alarm: Alarm, val occurrence: Occurrence?)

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
    /** Whether the stored alarm is on, for the editor's "Alarm is off"; a new one is. Never written by Save. */
    val enabled: Boolean = true,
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

    /** An event alarm deleted meanwhile (its event was cancelled, say): nothing was written. */
    data object Gone : SaveResult

    /** The alarm process kept changing it; nothing was written and the edits can be saved again. */
    data object Busy : SaveResult
}

enum class ToggleResult { Done, CannotRing, Gone, Busy }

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
    /** The upcoming notice's Dismiss: asks the alarm process to skip that ring. */
    private val skipUpcoming: (Token) -> Unit = {},
) {
    private val lock = Mutex()

    /** By time of day, as Clock lists them. */
    val cards: Flow<List<AlarmCard>> = cards(flowOf(Unit))

    /** [cards], worked out again on each of [ticks] too, so labels such as "Tomorrow" follow the clock. */
    fun cards(ticks: Flow<*>): Flow<List<AlarmCard>> = combine(store.alarms, store.occurrences, ticks) { alarms, occurrences, _ ->
        val byId = occurrences.associateBy { it.alarmId }
        cards(alarms.map { it to byId[it.id] }, now(), zone())
    }

    /**
     * Each write to the alarms or their occurrences, equal content or not: the engine setting a retried alarm only
     * moves its phase, which changes no card.
     */
    val changes: Flow<Unit> = combine(store.alarms, store.occurrences) { _, _ -> }

    /** The first day of the week the editor and cards use, from the alarm settings. */
    val weekStart: Flow<DayOfWeek> = store.settings.map { it.weekStart }

    /** The alarm settings, defaults until first saved. */
    val settings: Flow<Settings> = store.settings

    /**
     * Writes a change to the settings. Nothing is set again: the engine and the ring read them when they act, so a
     * change counts from the next ring, snooze or check, and a ring under way keeps the silence time it began with.
     */
    suspend fun changeSettings(change: (Settings) -> Settings) = lock.withLock {
        store.saveSettings(change(store.settings.first()))
    }

    /** True if any alarm is switched on: only then is the notification permission worth asking for at start. */
    suspend fun anyEnabled(): Boolean = store.readAll().any { it.first.enabled }

    /** Asks the alarm process to set every alarm again, for one it could not set. */
    fun retry() = reconcile()

    /** Skips the upcoming ring of [card], as the upcoming notice's Dismiss does. */
    fun dismiss(card: AlarmCard) {
        card.upcoming?.let(skipUpcoming)
    }

    /** The soonest ring of any alarm, for "next alarm" lines; never a silence deadline. */
    suspend fun nextAlarm(): Instant? {
        val now = now()
        val zone = zone()
        return store.readAll().mapNotNull { (alarm, occ) -> nextRing(alarm, occ, now, zone) }.minOrNull()
    }

    /** The editor's starting point for a stored alarm; null if it is gone. */
    suspend fun draftFor(id: Long): AlarmDraft? = store.alarm(id)?.let { draftOf(it, now(), zone()) }

    /** Switches an alarm on or off, writing nothing unless [ToggleResult.Done]. */
    suspend fun toggle(id: Long, on: Boolean): ToggleResult = lock.withLock {
        val result = change(id) { alarm ->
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
        when (result) {
            is Change.Written -> {
                reconcile()
                ToggleResult.Done
            }
            Change.Refused -> ToggleResult.CannotRing
            Change.Gone -> ToggleResult.Gone
            Change.Busy -> ToggleResult.Busy
        }
    }

    /** A new alarm from the time picker, on and ringing the next time the clock reads [time], as Clock makes one. */
    suspend fun create(time: LocalTime): SaveResult = save(AlarmDraft(time = time))

    /**
     * Writes the draft. A new alarm is switched on. A stored one keeps its rule and its switch unless the time, days,
     * date or pause changed, so a name, sound or vibration change never re-dates (and so ends) a ring or snooze under
     * way, never switches it on, and never undoes a calendar follow; an event alarm always keeps its stored rule.
     * A changed schedule is written as a new rule and switched on. A stored alarm that is gone by now is added again
     * from the draft, unless it follows an event.
     */
    suspend fun save(draft: AlarmDraft): SaveResult = lock.withLock {
        val now = now()
        val zone = zone()
        if (draft.id == 0L) return@withLock add(draft, now, zone)
        var past = false
        var rescheduled = false
        val result = change(draft.id) { stored ->
            val named = stored.copy(label = draft.label.trim(), vibrate = draft.vibrate, ringtone = draft.ringtone)
            rescheduled = false
            if (stored.rule.eventLink != null || !scheduleChanged(draft, draftOf(stored, now, zone))) return@change named
            val rule = ruleOf(draft, now, zone)
            if (rule == null) {
                past = true
                return@change null
            }
            rescheduled = true
            named.copy(rule = rule, enabled = true)
        }
        when (result) {
            is Change.Written -> {
                reconcile()
                val alarm = result.alarm
                // An unchanged schedule keeps its occurrence, with any ring dismissed, snoozed or under way: say when it
                // really rings next, as the switch does. A new schedule starts afresh from its rule.
                val ringsAt = if (rescheduled) {
                    Schedule.nextRing(alarm.rule, now, zone).takeIf { alarm.enabled }
                } else {
                    nextRing(alarm, store.readAll().firstOrNull { it.first.id == alarm.id }?.second, now, zone)
                }
                SaveResult.Saved(alarm.id, ringsAt)
            }
            Change.Refused -> if (past) SaveResult.PastDate else SaveResult.Gone
            // Deleted while the editor was open (a one-off dismissed, say): the owner's Save wins. An event alarm was
            // removed for its event, so it stays removed.
            Change.Gone -> if (draft.event == null) add(draft, now, zone) else SaveResult.Gone
            Change.Busy -> SaveResult.Busy
        }
    }

    private suspend fun add(draft: AlarmDraft, now: Instant, zone: ZoneId): SaveResult {
        val rule = draft.event ?: ruleOf(draft, now, zone) ?: return SaveResult.PastDate
        if (store.readAll().size >= MAX_ALARMS) return SaveResult.TooMany
        val alarm = Alarm(0, rule, draft.label.trim(), enabled = true, vibrate = draft.vibrate, ringtone = draft.ringtone)
        val id = store.save(alarm)
        reconcile()
        return SaveResult.Saved(id, Schedule.nextRing(rule, now, zone))
    }

    /** Deletes the alarm; what was deleted, for [restore], or null if it was already gone. */
    suspend fun delete(id: Long): Deleted? = lock.withLock {
        val (alarm, occ) = store.readAll().firstOrNull { it.first.id == id } ?: return@withLock null
        store.delete(id)
        reconcile()
        Deleted(alarm, occ)
    }

    /**
     * Undo of [delete]: adds the alarm back under a new id. A ring under way or snoozed when it was deleted is over, and
     * an upcoming ring dismissed before stays dismissed, so it is added back with its next ring after those, written
     * with its occurrence. Added back plainly, the engine would ring a one-off due within the silence time again. One
     * that has nothing left to ring is added back switched off, as Clock leaves a one-off that has rung. False if at
     * the cap.
     */
    suspend fun restore(deleted: Deleted): Boolean = lock.withLock {
        if (store.readAll().size >= MAX_ALARMS) return@withLock false
        val (alarm, occ) = deleted
        val live = alarm.enabled && !alarm.dropped
        // Off at first, so the alarm process has nothing to ring before the occurrence below is written with it.
        val id = store.save(alarm.copy(id = 0, revision = 0, enabled = if (live) false else alarm.enabled))
        if (live) {
            val now = now()
            val zone = zone()
            val over = occ?.scheduledFor?.takeIf { occ.phase == Phase.RINGING || occ.phase == Phase.SNOOZED }
            val lastDone = listOfNotNull(occ?.lastDone, over).maxOrNull()
            val next = Schedule.nextRing(alarm.rule, maxOf(now, lastDone ?: now), zone)
            if (next != null) {
                val on = alarm.copy(id = id, revision = 0, enabled = true)
                val waiting = Occurrence(id, 0, next, Phase.WAITING, ringsAt = next, lastDone = lastDone)
                // Refused only if the alarm process wrote the new row first: then it stays off rather than guess.
                store.apply(id, 0 to null, Outcome(on, waiting, emptyList()))
            }
        }
        reconcile()
        true
    }

    /** The draft rung once on [date] instead of by days; null if [date] is already past. */
    fun scheduleDate(draft: AlarmDraft, date: LocalDate): AlarmDraft? {
        if (date < today()) return null
        return draft.copy(date = date, days = emptySet(), pause = null)
    }

    /**
     * The draft's weekly rings skipped from [start] to [end], both included; null unless weekly, in order and not past.
     * The start of a pause already under way may be past.
     */
    fun pause(draft: AlarmDraft, start: LocalDate, end: LocalDate): AlarmDraft? {
        val today = today()
        // A pause under way started in the past: its unchanged start is not checked again, so its end can be moved.
        val startOk = start >= today || start == draft.pause?.start
        if (draft.days.isEmpty() || end < start || !startOk || end < today) return null
        return draft.copy(pause = start..end)
    }

    /** The date [draft] would ring next if saved now; null if never. */
    fun upcomingDate(draft: AlarmDraft): LocalDate? {
        val now = now()
        val zone = zone()
        val rule = draft.event ?: ruleOf(draft, now, zone) ?: return null
        return Schedule.nextRing(rule, now, zone)?.atZone(zone)?.toLocalDate()
    }

    /** When the stored alarm rings next; null if it is gone or off. */
    suspend fun nextRingOf(id: Long): Instant? =
        store.readAll().firstOrNull { it.first.id == id }?.let { (alarm, occ) -> nextRing(alarm, occ, now(), zone()) }

    private fun today() = now().atZone(zone()).toLocalDate()

    private sealed interface Change {
        data class Written(val alarm: Alarm) : Change
        data object Refused : Change
        data object Gone : Change

        /** The alarm process kept writing it; nothing was written. */
        data object Busy : Change
    }

    /**
     * Applies [edit] (null refuses) to the stored alarm if the alarm process has not changed it in between, else reads
     * again and retries, up to [TRIES] times.
     */
    private suspend fun change(id: Long, edit: (Alarm) -> Alarm?): Change {
        repeat(TRIES) {
            val (alarm, occ) = store.readAll().firstOrNull { it.first.id == id } ?: return Change.Gone
            val changed = edit(alarm) ?: return Change.Refused
            if (store.replace(id, alarm.revision to occ, changed)) return Change.Written(changed)
        }
        return Change.Busy
    }

    companion object {
        private const val TRIES = 5

        // Soonest ring first; off alarms have none, so they sink to the bottom by time of day.
        fun cards(rows: List<Pair<Alarm, Occurrence?>>, now: Instant, zone: ZoneId): List<AlarmCard> =
            rows.map { (alarm, occ) -> card(alarm, occ, now, zone) }
                .sortedWith(compareBy<AlarmCard, Instant?>(nullsLast()) { it.nextRing }.thenBy { it.time }.thenBy { it.alarm.id })

        private fun card(alarm: Alarm, occ: Occurrence?, now: Instant, zone: ZoneId): AlarmCard {
            val on = alarm.enabled && !alarm.dropped
            val today = now.atZone(zone).toLocalDate()
            val title = alarm.rule.let { (it as? Rule.EventOffset)?.event ?: (it as? Rule.EventFixed)?.event }?.title
                ?.takeIf { it.isNotBlank() } ?: alarm.label
            val next = if (on) nextRing(alarm, occ, now, zone) else null
            val eventDay by lazy {
                val date = alarm.eventRingsAt()!!.atZone(zone).toLocalDate()
                when (date) {
                    today -> Day.Today
                    today.plusDays(1) -> Day.Tomorrow
                    else -> Day.On(date)
                }
            }
            val day = when (val r = alarm.rule) {
                is Rule.Weekly -> resumes(r, next, now, zone)?.let { Day.Resume(it, it < today.plusDays(7)) } ?: Day.Weekly(r.days)
                is Rule.Once -> when {
                    !on -> Day.NotScheduled
                    r.date == today -> Day.Today
                    r.date == today.plusDays(1) -> Day.Tomorrow
                    else -> Day.On(r.date)
                }
                is Rule.EventOffset -> Day.Event(title, r.minutes, eventDay)
                is Rule.EventFixed -> Day.EventAt(title, eventDay)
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
                nextRing = next,
                snoozedUntil = occ?.takeIf { on && it.phase == Phase.SNOOZED }?.ringsAt,
                ringing = on && occ?.phase == Phase.RINGING,
                upcoming = occ?.takeIf {
                    on && it.phase == Phase.WAITING && it.ringsAt > now && Duration.between(now, it.ringsAt) <= NOTICE_BEFORE
                }?.token,
            )
        }

        // The date a pause holds the alarm until, if the pause skips what would otherwise be its next ring.
        private fun resumes(rule: Rule.Weekly, next: Instant?, now: Instant, zone: ZoneId): LocalDate? {
            if (rule.pause == null || next == null) return null
            val unpaused = Schedule.nextRing(rule.copy(pause = null), now, zone) ?: return null
            return next.atZone(zone).toLocalDate().takeIf { unpaused < next }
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
                enabled = alarm.enabled && !alarm.dropped,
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

        private fun scheduleChanged(draft: AlarmDraft, stored: AlarmDraft) =
            draft.time != stored.time || draft.days != stored.days || draft.date != stored.date || draft.pause != stored.pause

        /** The rule [draft] stands for; null if its scheduled date and time are past. */
        fun ruleOf(draft: AlarmDraft, now: Instant, zone: ZoneId): Rule? = when {
            draft.days.isNotEmpty() -> Rule.Weekly(draft.time, draft.days, draft.pause)
            draft.date != null -> Rule.Once(draft.time, draft.date).takeIf { Schedule.nextRing(it, now, zone) != null }
            else -> Schedule.oneOff(draft.time, now, zone)
        }
    }
}
