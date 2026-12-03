package me.jhot.swiftcurrent.alarms

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Which occurrence an alarm belongs to. [instanceMs] is the occurrence's start in the provider's millis; it is null
 * for an event that does not repeat, where [seriesId] is just the event id.
 */
data class OccurrenceKey(val seriesId: Long, val instanceMs: Long?)

/** How an alarm is placed relative to its event: a lead time before the start, or a fixed instant. */
sealed interface AlarmRule {
    data class BeforeStart(val minutes: Int) : AlarmRule
    data class At(val instant: Instant) : AlarmRule
}

/**
 * [WAITING] is held by the launcher, [IN_CLOCK] was handed to the clock app, [REMOVE] is a clock alarm still to be
 * dismissed, and [DROPPED] was given up because a move put its time in the past (kept so the agenda can say so).
 */
enum class AlarmState { WAITING, IN_CLOCK, REMOVE, DROPPED }

/** Why a [AlarmState.REMOVE] row's clock alarm is no longer wanted. */
enum class RemovalReason { CANCELLED, MOVED }

data class EventAlarm(
    val id: Long,
    val key: OccurrenceKey,
    val calendarId: Long,
    val title: String?,
    val eventStart: Instant,
    val rule: AlarmRule,
    val at: Instant,
    val label: String,
    val state: AlarmState,
    val reason: RemovalReason? = null,
)

object AlarmRules {
    /** How far ahead of ringing a waiting alarm is handed to the clock app. */
    val LEAD: Duration = Duration.ofHours(2)

    /** The last look at the calendar before ringing, so a late cancellation is caught even in Doze. */
    val LAST_CHECK: Duration = Duration.ofMinutes(10)

    private const val LABEL_24_HOUR = "EEE, MMM d, H:mm"
    private const val LABEL_12_HOUR = "EEE, MMM d, h:mm a"

    /** When the alarm rings, on the minute so a rule never depends on the event's seconds. */
    fun alarmAt(rule: AlarmRule, eventStart: Instant): Instant =
        when (rule) {
            is AlarmRule.BeforeStart -> eventStart.minus(Duration.ofMinutes(rule.minutes.toLong()))
            is AlarmRule.At -> rule.instant
        }.truncatedTo(ChronoUnit.MINUTES)

    /**
     * Whether [at] can still be saved. The current minute is already ringing, so saving it would either miss the
     * ring or fire immediately; only a later minute is a real choice.
     */
    fun canSave(at: Instant, now: Instant): Boolean =
        at.truncatedTo(ChronoUnit.MINUTES).isAfter(now.truncatedTo(ChronoUnit.MINUTES))

    /**
     * Whether the clock should ring [at] now: it must be savable, inside [LEAD], and the next time the wall clock
     * shows its local time must be that exact instant. In a fall-back overlap the local time happens twice, so
     * only the earlier occurrence is the one a clock set for that time would ring.
     */
    fun isDue(at: Instant, now: Instant, zone: ZoneId): Boolean {
        if (!canSave(at, now) || Duration.between(now, at) > LEAD) return false
        val from = now.truncatedTo(ChronoUnit.MINUTES)
        val localTime = at.atZone(zone).toLocalTime()
        val today = from.atZone(zone).toLocalDate()
        // atZone picks the earlier offset in an overlap and shifts forward across a gap, so this is the first
        // instant after the current minute that shows the alarm's local time.
        val firstMatch = LocalDateTime.of(today, localTime).atZone(zone).toInstant()
        val next = if (firstMatch.isAfter(from)) {
            firstMatch
        } else {
            LocalDateTime.of(today.plusDays(1), localTime).atZone(zone).toInstant()
        }
        return next == at
    }

    /** The alarm's label in the clock app, which is also what a dismissal searches for: "Standup (Thu, Dec 10, 9:00)", or [untitled] when the event has no name. */
    fun label(
        title: String?,
        eventStart: Instant,
        zone: ZoneId,
        locale: Locale,
        is24Hour: Boolean,
        untitled: String,
    ): String {
        val pattern = if (is24Hour) LABEL_24_HOUR else LABEL_12_HOUR
        val whenText = DateTimeFormatter.ofPattern(pattern, locale).format(eventStart.atZone(zone))
        val name = if (title.isNullOrBlank()) untitled else title
        return "$name ($whenText)"
    }

    /**
     * The earliest point after [now] at which a row needs attention, so the app can sleep until then instead of
     * polling. A waiting alarm needs both its lead start and its last check; one already in the clock or being
     * removed only needs the last check; a dropped row needs nothing.
     */
    fun nextWake(alarms: List<EventAlarm>, now: Instant): Instant? =
        alarms.asSequence()
            .flatMap { alarm ->
                when (alarm.state) {
                    AlarmState.WAITING -> sequenceOf(alarm.at.minus(LEAD), alarm.at.minus(LAST_CHECK))
                    AlarmState.IN_CLOCK, AlarmState.REMOVE -> sequenceOf(alarm.at.minus(LAST_CHECK))
                    AlarmState.DROPPED -> emptySequence()
                }
            }
            .filter { it.isAfter(now) }
            .minOrNull()
}
