package me.jhot.swiftcurrent.clock

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** The [Alarm.ringtone] of a vibrate-only alarm. */
const val SILENT = "silent"

/** When an alarm rings. Local-time rules follow the wall clock; [EventFixed] stays at its instant. */
sealed interface Rule {
    /** A one-off or dated alarm. */
    data class Once(val time: LocalTime, val date: LocalDate) : Rule

    /** [pause] skips the dates inside it, both ends included. */
    data class Weekly(
        val time: LocalTime,
        val days: Set<DayOfWeek>,
        val pause: ClosedRange<LocalDate>? = null,
    ) : Rule

    /** [minutes] before the event starts. */
    data class EventOffset(val minutes: Int, val event: EventLink) : Rule

    data class EventFixed(val at: Instant, val event: EventLink) : Rule
}

/**
 * Which occurrence an alarm belongs to. [instanceMs] is the occurrence's start in the provider's millis; it is null
 * for an event that does not repeat, where [seriesId] is just the event id.
 */
data class OccurrenceKey(val seriesId: Long, val instanceMs: Long?)

/** The event occurrence an alarm follows, as it was last seen. */
data class EventLink(val key: OccurrenceKey, val calendarId: Long, val title: String?, val start: Instant)

data class Alarm(
    val id: Long,
    val rule: Rule,
    val label: String,
    val enabled: Boolean,
    val vibrate: Boolean = true,
    /** Null is the default sound; [SILENT] is none. */
    val ringtone: String? = null,
    val revision: Int = 0,
    val dropped: Boolean = false,
)
