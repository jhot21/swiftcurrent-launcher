package me.jhot.swiftcurrent.clock.engine

import me.jhot.swiftcurrent.clock.Token
import java.time.Duration
import java.time.Instant

/** The calendar checks before an event alarm rings, [before] its ring. */
enum class CheckKind(val before: Duration) {
    LEAD(Duration.ofHours(2)),
    LAST(Duration.ofMinutes(10)),
}

/** One wake-up the engine wants set. */
sealed interface Request {
    val token: Token
    val at: Instant

    /** At the occurrence's own time, or a later one for a snooze. */
    data class Ring(override val token: Token, override val at: Instant) : Request
    data class Notice(override val token: Token, override val at: Instant) : Request
    data class Check(override val token: Token, val kind: CheckKind, override val at: Instant) : Request

    /**
     * At a ringing occurrence's silence deadline. The ringing service's own timer ends the ring; this wake-up is for
     * when the service or its process has died, so the ring resumes or is reported missed.
     */
    data class Backstop(override val token: Token, override val at: Instant) : Request
}

/**
 * Sets the system wake-ups for alarms. Each call returns false when the request was refused, never substituting an
 * inexact alarm. Setting the same token and kind again replaces the earlier request.
 */
interface Scheduler {
    /** The ring at [at]: the occurrence's own time, or a later one for a snooze. */
    fun ring(token: Token, at: Instant): Boolean

    fun notice(token: Token, at: Instant): Boolean

    fun check(token: Token, kind: CheckKind, at: Instant): Boolean

    fun backstop(token: Token, at: Instant): Boolean

    /** Cancels everything set for the alarm, by any earlier process too. */
    fun cancel(alarmId: Long)

    /** Cancels what is set for the alarm, by any earlier process too, except the intents [keep] would use. */
    fun cancelExcept(alarmId: Long, keep: Set<Request>)

    /** The alarms that may still have something set, so one deleted meanwhile can be cancelled. */
    fun scheduledAlarms(): Set<Long>
}
