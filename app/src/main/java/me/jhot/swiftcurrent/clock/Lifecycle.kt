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

    /** A calendar check wake-up. The engine follows the calendar first; for the alarm itself it is a recompute. */
    data class CalendarCheck(val token: Token) : Event
}

sealed interface Effect {
    data class StartRinging(val token: Token) : Effect
    data class StopRinging(val alarmId: Long) : Effect
    data class Missed(val alarmId: Long, val label: String, val at: Instant) : Effect
    data class Upcoming(val token: Token) : Effect
    data class Snoozed(val token: Token, val until: Instant) : Effect
    data class ClearNotices(val alarmId: Long) : Effect

    /** An event alarm was removed because its event was cancelled or deleted; [at] is when it would have rung. */
    data class Cancelled(val alarmId: Long, val label: String, val at: Instant?) : Effect
}

data class Outcome(val alarm: Alarm?, val occurrence: Occurrence?, val effects: List<Effect>)

/**
 * The pure state machine of one alarm. [Outcome.alarm] null means delete the alarm. Effects are safe to repeat:
 * the same token started twice is the same ring, and notices are replaced by id.
 */
object Lifecycle {
    fun step(alarm: Alarm, occ: Occurrence?, event: Event, now: Instant, zone: ZoneId, settings: Settings): Outcome {
        val token = when (event) {
            Event.Recompute, is Event.CalendarCheck -> return recompute(alarm, occ, now, zone, settings)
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
            Event.Recompute, is Event.CalendarCheck -> error("handled above")
            is Event.Fired -> when {
                occ.phase == Phase.RINGING -> recompute(alarm, occ, now, zone, settings)
                occ.phase == Phase.SNOOZED && now < occ.ringsAt -> unchanged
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
            is Event.Stop -> if (waiting) unchanged else done(alarm, occ, now, zone, settings, missed = false)
            is Event.SkipUpcoming -> if (occ.phase == Phase.RINGING) unchanged else done(alarm, occ, now, zone, settings, missed = false)
            // The service owns the silence timer, so its timeout is trusted even if the wall clock moved.
            is Event.TimedOut -> if (occ.phase == Phase.RINGING) done(alarm, occ, now, zone, settings, missed = true) else unchanged
            is Event.Notice -> if (waiting && now < occ.ringsAt) Outcome(alarm, occ, listOf(Effect.Upcoming(token))) else unchanged
        }
    }

    private val Alarm.isLive get() = enabled && !dropped

    private fun Alarm.eventStart() = when (val r = rule) {
        is Rule.EventOffset -> r.event.start
        is Rule.EventFixed -> r.event.start
        else -> null
    }

    private val Occurrence.isWaiting get() = phase == Phase.WAITING || phase == Phase.NOT_SCHEDULED

    private fun recompute(alarm: Alarm, occ: Occurrence?, now: Instant, zone: ZoneId, settings: Settings): Outcome {
        // Kept only so the agenda can explain it, which it does until the event starts.
        if (alarm.dropped && alarm.eventStart()?.let { it <= now } == true) {
            return outcome(null, null, if (occ == null) emptyList() else ended(occ))
        }
        if (!alarm.isLive) return outcome(alarm, null, if (occ == null) emptyList() else ended(occ))
        if (occ == null) return fresh(alarm, null, now, zone, settings)
        if (occ.revision != alarm.revision) return edited(alarm, occ, now, zone, settings)
        return when (occ.phase) {
            Phase.RINGING -> {
                val deadline = occ.deadline ?: now.plus(settings.silenceAfter)
                if (now >= deadline) {
                    done(alarm, occ, now, zone, settings, missed = true)
                } else {
                    outcome(alarm, occ.copy(deadline = deadline), listOf(Effect.StartRinging(occ.token)))
                }
            }
            Phase.SNOOZED ->
                if (now >= occ.ringsAt) {
                    due(alarm, occ, now, zone, settings)
                } else {
                    outcome(alarm, occ, listOf(Effect.Snoozed(occ.token, occ.ringsAt)))
                }
            Phase.WAITING, Phase.NOT_SCHEDULED -> {
                if (rings(alarm.rule, occ.scheduledFor, zone)) {
                    if (now >= occ.scheduledFor) return due(alarm, occ, now, zone, settings)
                } else {
                    // A time or zone change moved the wall clock: the same occurrence may now be past.
                    val moved = counterpart(alarm.rule, occ.scheduledFor, zone)
                    if (moved != null && moved <= now && occ.lastDone.let { it == null || moved > it }) {
                        return due(alarm, occ.copy(scheduledFor = moved, ringsAt = moved), now, zone, settings)
                    }
                }
                // A weekly alarm rings once a day: after a zone change the next ring is on a later local day than the
                // one that was done, or a ring that already happened would come again before the day is out.
                val after = occ.lastDone?.takeIf { alarm.rule is Rule.Weekly }?.let { endOfDay(it, zone) }
                val out = fresh(alarm, occ.lastDone, now, zone, settings, after)
                if (out.occurrence?.token == occ.token && out.effects.isEmpty()) out else out.plus(Effect.ClearNotices(alarm.id))
            }
        }
    }

    /** A new revision. A ring, snooze or overdue occurrence the new rule still has carries on; otherwise it ends. */
    private fun edited(alarm: Alarm, occ: Occurrence, now: Instant, zone: ZoneId, settings: Settings): Outcome {
        if (rings(alarm.rule, occ.scheduledFor, zone)) {
            val out = recompute(alarm, occ.copy(revision = alarm.revision), now, zone, settings)
            // An upcoming notice carries the old token, so its Dismiss would no longer work.
            return if (occ.isWaiting) out.plus(Effect.ClearNotices(alarm.id)) else out
        }
        val ended = ended(occ)
        if (occ.isWaiting && occ.scheduledFor <= now) {
            // The old occurrence was due and never rang: the new rule's latest ring since a day before it stands in.
            val floor = maxOf(occ.lastDone ?: Instant.MIN, occ.scheduledFor.minus(Duration.ofDays(1)))
            val latest = latestRing(alarm.rule, floor, now, zone)
            if (latest != null) {
                return due(alarm, waiting(alarm, latest, occ.lastDone), now, zone, settings).plus(ended)
            }
        }
        return fresh(alarm, occ.lastDone, now, zone, settings).plus(ended)
    }

    /** The next ring from now. A one-off, dated or event alarm already past is rung or reported, never kept idle. */
    private fun fresh(alarm: Alarm, lastDone: Instant?, now: Instant, zone: ZoneId, settings: Settings, after: Instant? = null): Outcome {
        Schedule.nextRing(alarm.rule, maxOf(notBefore(lastDone, now), after ?: Instant.MIN), zone)?.let {
            return outcome(alarm, waiting(alarm, it, lastDone), emptyList())
        }
        if (alarm.rule is Rule.Weekly) return outcome(alarm, null, emptyList())
        val only = Schedule.nextRing(alarm.rule, Instant.MIN, zone) ?: return outcome(alarm, null, emptyList())
        if (lastDone != null && only <= lastDone) return outcome(null, null, listOf(Effect.ClearNotices(alarm.id)))
        return due(alarm, waiting(alarm, only, lastDone), now, zone, settings)
    }

    /** The occurrence's time has come: ring, unless it is more than the silence time late. */
    private fun due(alarm: Alarm, occ: Occurrence, now: Instant, zone: ZoneId, settings: Settings): Outcome =
        if (Duration.between(occ.ringsAt, now) > settings.silenceAfter) {
            done(alarm, occ, now, zone, settings, missed = true)
        } else {
            outcome(
                alarm,
                occ.copy(phase = Phase.RINGING, deadline = now.plus(settings.silenceAfter)),
                listOf(Effect.ClearNotices(alarm.id), Effect.StartRinging(occ.token)),
            )
        }

    /**
     * Stopped, skipped or missed: a weekly alarm waits for its next day, any other is deleted. After a miss, later rings
     * already past are caught up: the latest rings if within the silence time, and one Missed stands for the rest.
     */
    private fun done(alarm: Alarm, occ: Occurrence, now: Instant, zone: ZoneId, settings: Settings, missed: Boolean): Outcome {
        val effects = listOfNotNull(
            Effect.StopRinging(alarm.id).takeIf { occ.phase == Phase.RINGING },
            Effect.ClearNotices(alarm.id),
            Effect.Missed(alarm.id, alarm.label, occ.scheduledFor).takeIf { missed },
        )
        if (alarm.rule !is Rule.Weekly) return outcome(null, null, effects)
        val lastDone = maxOf(occ.scheduledFor, occ.lastDone ?: occ.scheduledFor)
        val latest = if (missed) latestRing(alarm.rule, lastDone, now, zone) else null
        if (latest != null && Duration.between(latest, now) <= settings.silenceAfter) {
            return due(alarm, waiting(alarm, latest, lastDone), now, zone, settings).plus(effects)
        }
        val next = Schedule.nextRing(alarm.rule, notBefore(latest ?: lastDone, now), zone)
        return outcome(alarm, next?.let { waiting(alarm, it, latest ?: lastDone) }, effects)
    }

    private fun ended(occ: Occurrence): List<Effect> =
        listOfNotNull(Effect.StopRinging(occ.alarmId).takeIf { occ.phase == Phase.RINGING }, Effect.ClearNotices(occ.alarmId))

    private fun waiting(alarm: Alarm, at: Instant, lastDone: Instant?) =
        Occurrence(alarm.id, alarm.revision, at, Phase.WAITING, ringsAt = at, lastDone = lastDone)

    // Never before lastDone, so a wall clock set back does not ring a done occurrence again.
    private fun notBefore(lastDone: Instant?, now: Instant) = if (lastDone != null && lastDone > now) lastDone else now

    private fun endOfDay(at: Instant, zone: ZoneId): Instant =
        at.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().minusNanos(1)

    private fun rings(rule: Rule, at: Instant, zone: ZoneId) = Schedule.nextRing(rule, at.minusNanos(1), zone) == at

    /** The rule's latest ring in (after, upTo], or null. */
    private fun latestRing(rule: Rule, after: Instant, upTo: Instant, zone: ZoneId): Instant? {
        var latest: Instant? = null
        var ring = Schedule.nextRing(rule, after, zone)
        while (ring != null && ring <= upTo) {
            latest = ring
            ring = Schedule.nextRing(rule, ring, zone)
        }
        return latest
    }

    /**
     * The ring in [zone] standing for [at], which was a ring in a zone no longer known: the nearest one, since UTC
     * offsets differ by at most 26 h. Differences over 12 h can pick the neighbouring day.
     */
    private fun counterpart(rule: Rule, at: Instant, zone: ZoneId): Instant? {
        val window = Duration.ofHours(26)
        var best: Instant? = null
        var ring = Schedule.nextRing(rule, at.minus(window), zone)
        while (ring != null && ring <= at.plus(window)) {
            if (best == null || Duration.between(ring, at).abs() < Duration.between(best, at).abs()) best = ring
            ring = Schedule.nextRing(rule, ring, zone)
        }
        return best
    }

    // Effects in a fixed order, each once: end the old ring, clear notices, report, then start or notify.
    private fun outcome(alarm: Alarm?, occ: Occurrence?, effects: List<Effect>) =
        Outcome(alarm, occ, effects.distinct().sortedBy { rank(it) })

    private fun Outcome.plus(extra: List<Effect>) = outcome(alarm, occurrence, effects + extra)

    private fun Outcome.plus(extra: Effect) = plus(listOf(extra))

    private fun rank(effect: Effect) = when (effect) {
        is Effect.StopRinging -> 0
        is Effect.ClearNotices -> 1
        is Effect.Missed -> 2
        else -> 3
    }
}
