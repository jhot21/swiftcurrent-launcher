package me.jhot.swiftcurrent.clock

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

enum class VolumeButtons { CONTROL, SNOOZE, STOP, NOTHING }

data class Settings(
    val silenceAfter: Duration = Duration.ofMinutes(5),
    val snooze: Duration = Duration.ofMinutes(10),
    val crescendo: Duration = Duration.ofSeconds(30),
    val volumeButtons: VolumeButtons = VolumeButtons.CONTROL,
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
)

enum class Phase { WAITING, RINGING, SNOOZED, NOT_SCHEDULED }

data class Occurrence(
    val alarmId: Long,
    val revision: Int,
    val scheduledFor: Instant,
    val phase: Phase,
    val ringsAt: Instant,
    val deadline: Instant? = null,
    val lastDone: Instant? = null,
) {
    val token: Token get() = Token(alarmId, revision, scheduledFor)
}

data class Token(val alarmId: Long, val revision: Int, val scheduledFor: Instant)

sealed interface Event {
    data object Recompute : Event
    data class Fired(val token: Token) : Event
    data class Snooze(val token: Token) : Event
    data class Stop(val token: Token) : Event
    data class SkipUpcoming(val token: Token) : Event
    data class TimedOut(val token: Token) : Event
    data class Notice(val token: Token) : Event
}

sealed interface Effect {
    data class StartRinging(val token: Token) : Effect
    data class StopRinging(val alarmId: Long) : Effect
    data class Missed(val alarmId: Long, val label: String, val at: Instant) : Effect
    data class Upcoming(val token: Token) : Effect
    data class Snoozed(val token: Token, val until: Instant) : Effect
    data class ClearNotices(val alarmId: Long) : Effect
}

data class Outcome(val alarm: Alarm?, val occurrence: Occurrence?, val effects: List<Effect>)

/**
 * The pure state machine of one alarm. [Outcome.alarm] null means delete the alarm. Effects are safe to repeat:
 * the same token started twice is the same ring, and notices are replaced by id.
 */
object Lifecycle {
    fun step(alarm: Alarm, occ: Occurrence?, event: Event, now: Instant, zone: ZoneId, settings: Settings): Outcome {
        val token = when (event) {
            Event.Recompute -> return recompute(alarm, occ, now, zone, settings)
            is Event.Fired -> event.token
            is Event.Snooze -> event.token
            is Event.Stop -> event.token
            is Event.SkipUpcoming -> event.token
            is Event.TimedOut -> event.token
            is Event.Notice -> event.token
        }
        // A notification or timer made for an earlier revision or occurrence must not touch the current one.
        if (occ == null || token != occ.token || token.alarmId != alarm.id || token.revision != alarm.revision) {
            return Outcome(alarm, occ, emptyList())
        }
        if (!alarm.isLive) return recompute(alarm, occ, now, zone, settings)
        val unchanged = Outcome(alarm, occ, emptyList())
        val waiting = occ.phase == Phase.WAITING || occ.phase == Phase.NOT_SCHEDULED
        return when (event) {
            Event.Recompute -> error("handled above")
            is Event.Fired -> when (occ.phase) {
                Phase.RINGING -> recompute(alarm, occ, now, zone, settings)
                else -> due(alarm, occ, now, zone, settings)
            }
            is Event.Snooze ->
                if (occ.phase != Phase.RINGING) {
                    unchanged
                } else {
                    val until = now.plus(settings.snooze)
                    Outcome(
                        alarm,
                        occ.copy(phase = Phase.SNOOZED, ringsAt = until, deadline = null),
                        listOf(Effect.StopRinging(alarm.id), Effect.Snoozed(token, until)),
                    )
                }
            is Event.Stop -> if (waiting) unchanged else done(alarm, occ, now, zone, missed = false)
            is Event.SkipUpcoming -> if (occ.phase == Phase.RINGING) unchanged else done(alarm, occ, now, zone, missed = false)
            // The service owns the silence timer, so its timeout is trusted even if the wall clock moved.
            is Event.TimedOut -> if (occ.phase == Phase.RINGING) done(alarm, occ, now, zone, missed = true) else unchanged
            is Event.Notice -> if (waiting && now < occ.ringsAt) Outcome(alarm, occ, listOf(Effect.Upcoming(token))) else unchanged
        }
    }

    private val Alarm.isLive get() = enabled && !dropped

    private fun recompute(alarm: Alarm, occ: Occurrence?, now: Instant, zone: ZoneId, settings: Settings): Outcome {
        if (occ != null && (occ.revision != alarm.revision || !alarm.isLive)) {
            // Edited, disabled or dropped: the old ring or snooze ends, and the current rule applies.
            val ended = listOfNotNull(Effect.StopRinging(alarm.id).takeIf { occ.phase == Phase.RINGING }, Effect.ClearNotices(alarm.id))
            val fresh = if (alarm.isLive) waitingFor(alarm, occ.lastDone, now, zone) else null
            return Outcome(alarm, fresh, ended)
        }
        if (!alarm.isLive) return Outcome(alarm, null, emptyList())
        if (occ == null) return Outcome(alarm, waitingFor(alarm, null, now, zone), emptyList())
        return when (occ.phase) {
            Phase.RINGING ->
                if (now >= occ.deadline!!) {
                    done(alarm, occ, now, zone, missed = true)
                } else {
                    Outcome(alarm, occ, listOf(Effect.StartRinging(occ.token)))
                }
            Phase.SNOOZED ->
                if (now >= occ.ringsAt) {
                    due(alarm, occ, now, zone, settings)
                } else {
                    Outcome(alarm, occ, listOf(Effect.Snoozed(occ.token, occ.ringsAt)))
                }
            Phase.WAITING, Phase.NOT_SCHEDULED -> {
                // Overdue only if the rule still rings then; a time or zone change may have moved it.
                val stillDue = Schedule.nextRing(alarm.rule, occ.scheduledFor.minusNanos(1), zone) == occ.scheduledFor
                if (stillDue && now >= occ.scheduledFor) return due(alarm, occ, now, zone, settings)
                val fresh = waitingFor(alarm, occ.lastDone, now, zone)
                when {
                    fresh == null -> Outcome(alarm, null, listOf(Effect.ClearNotices(alarm.id)))
                    fresh.token == occ.token -> Outcome(alarm, fresh, emptyList())
                    else -> Outcome(alarm, fresh, listOf(Effect.ClearNotices(alarm.id)))
                }
            }
        }
    }

    /** The occurrence's time has come: ring, unless it is more than the silence time late. */
    private fun due(alarm: Alarm, occ: Occurrence, now: Instant, zone: ZoneId, settings: Settings): Outcome =
        if (Duration.between(occ.ringsAt, now) > settings.silenceAfter) {
            done(alarm, occ, now, zone, missed = true)
        } else {
            Outcome(
                alarm,
                occ.copy(phase = Phase.RINGING, deadline = now.plus(settings.silenceAfter)),
                listOf(Effect.ClearNotices(alarm.id), Effect.StartRinging(occ.token)),
            )
        }

    /** Stopped, skipped or missed: a weekly alarm waits for its next day, any other is deleted. */
    private fun done(alarm: Alarm, occ: Occurrence, now: Instant, zone: ZoneId, missed: Boolean): Outcome {
        val effects = listOfNotNull(
            Effect.StopRinging(alarm.id).takeIf { occ.phase == Phase.RINGING },
            Effect.ClearNotices(alarm.id),
            Effect.Missed(alarm.id, alarm.label, occ.scheduledFor).takeIf { missed },
        )
        if (alarm.rule !is Rule.Weekly) return Outcome(null, null, effects)
        val lastDone = maxOf(occ.scheduledFor, occ.lastDone ?: occ.scheduledFor)
        return Outcome(alarm, waitingFor(alarm, lastDone, now, zone), effects)
    }

    // Never before lastDone, so a wall clock set back does not ring a done occurrence again.
    private fun waitingFor(alarm: Alarm, lastDone: Instant?, now: Instant, zone: ZoneId): Occurrence? {
        val after = if (lastDone != null && lastDone > now) lastDone else now
        val next = Schedule.nextRing(alarm.rule, after, zone) ?: return null
        return Occurrence(alarm.id, alarm.revision, next, Phase.WAITING, ringsAt = next, lastDone = lastDone)
    }
}
