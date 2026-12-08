package me.jhot.swiftcurrent.clock.engine

import android.database.sqlite.SQLiteException
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.Lifecycle
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Outcome
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Schedule
import me.jhot.swiftcurrent.clock.events.FollowCalendar
import me.jhot.swiftcurrent.clock.events.FollowResult
import me.jhot.swiftcurrent.clock.events.eventLink
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

private const val TAG = "AlarmEngine"

/** The upcoming notice comes this long before a ring; the alarm list's Dismiss shows for as long. */
internal val NOTICE_BEFORE: Duration = Duration.ofHours(2)

/** A compare-and-swap lost this many times in a row means something is wrong, not busy. */
private const val MAX_RACES = 50

/** An all-day event's own times can sit a day away from the instant stored for it. */
private val CALENDAR_SLACK: Duration = Duration.ofDays(1)

/** As far ahead as search reads, so a long postponement is still a move and not a deletion. */
private val CALENDAR_HORIZON: Duration = Duration.ofDays(365)

/** Waits between tries while another process holds the database: about 15 s in all. */
private val LOCK_WAITS_MS = List(30) { minOf(50L * (it + 1), 500L) }

/**
 * Runs [Lifecycle] against the store and keeps the system wake-ups in step with the result. One operation at a time:
 * every call takes the same lock. A write refused because the alarm changed meanwhile is redone from a fresh read.
 */
class AlarmEngine(
    private val store: AlarmStore,
    private val scheduler: Scheduler,
    private val ringer: suspend (Effect) -> Unit,
    private val now: () -> Instant,
    private val zone: () -> ZoneId,
    private val calendar: CalendarRepository,
    /** Whether the user has unlocked since boot: the calendar is not readable before. */
    private val unlocked: () -> Boolean,
    /** The label of an alarm for an event with no title. */
    private val untitled: String,
) {
    private val mutex = Mutex()

    /**
     * What this process has set per alarm, so a recompute with nothing new asks the system for nothing. An alarm
     * missing here is unknown, as after a process start: whatever an earlier process set for it is cancelled once
     * what it needs is set.
     */
    private val armed = mutableMapOf<Long, Set<Request>>()

    suspend fun handle(id: Long, event: Event) {
        if (event is Event.CalendarCheck) followCalendar()
        mutex.withLock { step(id, event) }
    }

    suspend fun recomputeAll() = mutex.withLock { recompute() }

    /**
     * What the launcher asks for after an edit, at Home resume and at screen off. Everything is set first, so a
     * calendar read cut off by the broadcast limit cannot leave a new alarm unset; the calendar is checked after.
     */
    suspend fun reconcile() {
        recomputeAll()
        followCalendar()
    }

    private suspend fun recompute() {
        val ids = retrying { store.readAll() }.map { it.first.id }
        for (id in ids) {
            try {
                step(id, Event.Recompute)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One alarm that cannot be looked after must not keep the others from being scheduled.
                Log.e(TAG, "recompute of alarm $id failed", e)
            }
        }
        val known = try {
            scheduler.scheduledAlarms()
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot list scheduled alarms", e)
            emptySet()
        }
        for (gone in known + armed.keys - ids.toSet()) {
            gone(gone)
            armed.remove(gone)
        }
    }

    /**
     * Brings event alarms in step with the calendar. Changes nothing unless the read worked: a failed or partial read,
     * a missing permission or a locked user leaves every alarm as it is. An alarm ringing or snoozed is left alone, so
     * a check never ends a ring. Each write is a compare-and-swap, so an edit the owner made meanwhile stands.
     */
    private suspend fun followCalendar() {
        if (!unlocked()) return
        // Read and decided outside the lock, so no ring waits on the calendar; a snapshot gone stale meanwhile is
        // refused by the compare-and-swap writes.
        val rows = retrying { store.readAll() }.filter { (alarm, occ) ->
            alarm.rule.eventLink != null && occ?.phase != Phase.RINGING && occ?.phase != Phase.SNOOZED
        }
        if (rows.isEmpty()) return
        val now = now()
        val zone = zone()
        val from = minOf(rows.minOf { it.first.rule.eventLink!!.start }, now).minus(CALENDAR_SLACK)
        val events = readCalendar(from, now.plus(CALENDAR_HORIZON)) ?: return
        for ((alarm, occ) in rows) {
            try {
                val event = FollowCalendar.match(alarm.rule.eventLink!!, events, zone)
                when (val result = FollowCalendar.apply(alarm, event, now, untitled)) {
                    is FollowResult.Keep -> if (result.alarm != alarm) {
                        mutex.withLock {
                            if (retrying { store.replace(alarm.id, alarm.revision to occ, result.alarm) }) {
                                step(alarm.id, Event.Recompute)
                            }
                        }
                    }
                    is FollowResult.Removed -> mutex.withLock { removeCancelled(alarm, occ, zone) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "calendar follow of alarm ${alarm.id} failed", e)
            }
        }
    }

    /**
     * The provider read is blocking and cannot be interrupted, so it runs on its own and is waited for in a way the
     * broadcast limit can cut off; a read left behind then ends on its own and its answer is dropped. Null when it
     * failed in any way.
     */
    private suspend fun readCalendar(from: Instant, to: Instant): List<AgendaEvent>? =
        CoroutineScope(Dispatchers.IO).async {
            try {
                calendar.alarmEvents(from, to)
            } catch (e: RuntimeException) {
                Log.e(TAG, "calendar read failed", e)
                null
            }
        }.await()

    private suspend fun removeCancelled(alarm: Alarm, occ: Occurrence?, zone: ZoneId) {
        val at = occ?.scheduledFor ?: Schedule.nextRing(alarm.rule, Instant.MIN, zone)
        val effects = listOfNotNull(
            Effect.ClearNotices(alarm.id),
            // A dropped or switched-off alarm was not going to ring, so its going needs no word.
            Effect.Cancelled(alarm.id, alarm.label, at).takeIf { alarm.enabled && !alarm.dropped },
        )
        if (!retrying { store.apply(alarm.id, alarm.revision to occ, Outcome(null, null, effects)) }) return
        disarm(alarm.id)
        deliver(effects)
    }

    /**
     * Sets what the outcome needs first, then writes it once, its phase saying whether the ring could be set, so no
     * stored WAITING is ever without its ring. Requests no longer wanted are cancelled only after the write: a refused
     * write is redone from a fresh read, and that pass cancels what the newer outcome does not need.
     */
    private suspend fun step(id: Long, event: Event) {
        repeat(MAX_RACES) {
            val (alarm, occ) = retrying { store.readAll() }.firstOrNull { it.first.id == id } ?: run {
                gone(id)
                return
            }
            // An event's own intent is used up even when the event changes nothing.
            consume(id, event)
            // A save left the occurrence a revision behind: the event cannot match it, so bring it up to date.
            val current = if (occ != null && occ.revision != alarm.revision) Event.Recompute else event
            val settings = retrying { store.settings.first() }
            val now = now()
            val out = Lifecycle.step(alarm, occ, current, now, zone(), settings)
            val planned = out.occurrence?.takeIf { out.alarm != null }
            val wanted = if (planned == null) emptySet() else plan(out.alarm!!, planned)
            val stale = armed[id].let { it == null || (it - wanted).isNotEmpty() }
            val ringSet = set(id, wanted)
            val written = out.copy(occurrence = planned?.let { decide(it, ringSet) })
            // Refused: the alarm changed meanwhile, so read it again and redo the same event.
            if (!retrying { store.apply(id, alarm.revision to occ, written) }) return@repeat
            if (stale) prune(id, wanted)
            if (!ringSet) Log.w(TAG, "alarm $id could not be scheduled")
            deliver(out.effects + upcoming(occ, planned, now))
            return
        }
        error("alarm $id kept changing during $event")
    }

    /**
     * An occurrence made already inside the notice window gets no notice request (one already due would fire at once,
     * and its re-arm again), so the step that makes its token shows the notice. Only that step: a later recompute of
     * the same token must not bring back a notice the user swiped away.
     */
    private fun upcoming(before: Occurrence?, after: Occurrence?, now: Instant): List<Effect> {
        if (after == null || after.token == before?.token) return emptyList()
        if (after.phase != Phase.WAITING && after.phase != Phase.NOT_SCHEDULED) return emptyList()
        val inWindow = after.ringsAt.minus(NOTICE_BEFORE) <= now && now < after.ringsAt
        return if (inWindow) listOf(Effect.Upcoming(after.token)) else emptyList()
    }

    /** The alarm was deleted: anything set for it goes, and a ring or notice of it ends. */
    private suspend fun gone(id: Long) {
        disarm(id)
        deliver(listOf(Effect.StopRinging(id), Effect.ClearNotices(id)))
    }

    private fun decide(occ: Occurrence, ringSet: Boolean) = when (occ.phase) {
        Phase.WAITING, Phase.NOT_SCHEDULED -> occ.copy(phase = if (ringSet) Phase.WAITING else Phase.NOT_SCHEDULED)
        // A snooze or ring keeps its phase: losing it would ring the occurrence again or not at all.
        Phase.SNOOZED, Phase.RINGING -> occ
    }

    /**
     * Sets each wanted request not already set; setting one again replaces it. Returns whether the ring is set, or
     * none is needed. A throw is a refusal: the alarm is then marked, not left waiting with nothing set.
     */
    private fun set(id: Long, wanted: Set<Request>): Boolean {
        val have = armed[id].orEmpty().intersect(wanted)
        val added = (wanted - have).filterTo(mutableSetOf()) { request ->
            val ok = try {
                when (request) {
                    is Request.Ring -> scheduler.ring(request.token, request.at)
                    is Request.Notice -> scheduler.notice(request.token, request.at)
                    is Request.Check -> scheduler.check(request.token, request.kind, request.at)
                    is Request.Backstop -> scheduler.backstop(request.token, request.at)
                }
            } catch (e: RuntimeException) {
                Log.e(TAG, "request failed: $request", e)
                false
            }
            if (!ok) Log.w(TAG, "refused: $request")
            ok
        }
        // What was set but is no longer wanted stays recorded until it is cancelled.
        val now = armed[id].orEmpty() + added
        armed[id] = now
        val ring = wanted.filterIsInstance<Request.Ring>().singleOrNull()
        return ring == null || ring in now
    }

    private fun prune(id: Long, wanted: Set<Request>) {
        try {
            scheduler.cancelExcept(id, wanted)
            armed[id] = armed[id].orEmpty().intersect(wanted)
        } catch (e: RuntimeException) {
            Log.e(TAG, "cancel failed for alarm $id", e)
            // Unknown again, so the next pass cancels once more.
            armed.remove(id)
        }
    }

    private fun plan(alarm: Alarm, occ: Occurrence): Set<Request> {
        val token = occ.token
        val now = now()
        return when (occ.phase) {
            // The ringing service owns the ring from here, its silence timer included; the backstop covers its death.
            Phase.RINGING -> setOfNotNull(occ.deadline?.let { Request.Backstop(token, it) })
            Phase.SNOOZED -> setOf(Request.Ring(token, occ.ringsAt))
            Phase.WAITING, Phase.NOT_SCHEDULED -> buildSet {
                add(Request.Ring(token, occ.ringsAt))
                // Only ahead of now: one already due would fire at once, and its re-arm would fire again.
                occ.ringsAt.minus(NOTICE_BEFORE).takeIf { it > now }?.let { add(Request.Notice(token, it)) }
                if (alarm.rule is Rule.EventOffset || alarm.rule is Rule.EventFixed) {
                    for (kind in CheckKind.entries) {
                        occ.ringsAt.minus(kind.before).takeIf { it > now }?.let { add(Request.Check(token, kind, it)) }
                    }
                }
            }
        }
    }

    private fun consume(id: Long, event: Event) {
        val used: (Request) -> Boolean = when (event) {
            is Event.Fired -> { request ->
                (request is Request.Ring || request is Request.Backstop) && request.token == event.token
            }
            is Event.Notice -> { request -> request is Request.Notice && request.token == event.token }
            is Event.CalendarCheck -> { request -> request is Request.Check && request.token == event.token }
            else -> return
        }
        armed[id]?.let { requests -> armed[id] = requests.filterNot(used).toSet() }
    }

    private fun disarm(id: Long) {
        if (armed[id]?.isEmpty() == true) return
        prune(id, emptySet())
    }

    private suspend fun deliver(effects: List<Effect>) {
        for (effect in effects) {
            try {
                ringer(effect)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "effect $effect failed", e)
            }
        }
    }

    /** The other process may hold the database for a moment; that is a wait, never an answer. */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        for (wait in LOCK_WAITS_MS) {
            try {
                return block()
            } catch (e: SQLiteException) {
                Log.w(TAG, "database busy, retrying", e)
                delay(wait)
            }
        }
        return block()
    }
}
