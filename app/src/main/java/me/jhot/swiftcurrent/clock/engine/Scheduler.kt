package me.jhot.swiftcurrent.clock.engine

import me.jhot.swiftcurrent.clock.Token
import java.time.Duration
import java.time.Instant

/** The calendar checks before an event alarm rings, [before] its ring. */
enum class CheckKind(val before: Duration) {
    LEAD(Duration.ofHours(2)),
    LAST(Duration.ofMinutes(10)),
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

    /** Cancels everything set for the alarm, by any earlier process too. */
    fun cancel(alarmId: Long)

    /** The alarms that may still have something set, so one deleted meanwhile can be cancelled. */
    fun scheduledAlarms(): Set<Long>
}
