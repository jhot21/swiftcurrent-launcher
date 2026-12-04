package me.jhot.swiftcurrent.ui.agenda

import me.jhot.swiftcurrent.alarms.AlarmState
import me.jhot.swiftcurrent.alarms.EventAlarm
import me.jhot.swiftcurrent.alarms.OccurrenceKey
import me.jhot.swiftcurrent.alarms.RemovalReason
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The sentences a removal line can use. [cancelled] and [moved] take the event's name as `%1$s` and its time as
 * `%2$s`; [untitled] stands in when the event has no name.
 */
data class RemovalTemplates(val untitled: String, val cancelled: String, val moved: String)

// The locale's short time can carry a narrow or regular no-break space before AM/PM; a plain space reads the same
// and keeps the line breaking predictably.
private fun alarmTime(at: Instant, zone: ZoneId, format: DateTimeFormatter): String =
    format.format(at.atZone(zone)).replace('\u202f', ' ').replace('\u00a0', ' ')

/** The alarm marks the agenda shows, keyed by occurrence: a time to ring, or a dropped time a move left behind. */
fun alarmMarks(
    rows: List<EventAlarm>,
    zone: ZoneId,
    format: DateTimeFormatter,
): Map<OccurrenceKey, AlarmMark> =
    rows.mapNotNull { row ->
        when (row.state) {
            AlarmState.WAITING, AlarmState.IN_CLOCK -> row.key to AlarmMark(alarmTime(row.at, zone, format))
            AlarmState.DROPPED -> row.key to AlarmMark(alarmTime(row.at, zone, format), dropped = true)
            AlarmState.REMOVE -> null
        }
    }.toMap()

/** The clock alarms still to be dismissed, each explained by [templates], in the order [rows] gives them. */
fun removalLines(
    rows: List<EventAlarm>,
    zone: ZoneId,
    format: DateTimeFormatter,
    templates: RemovalTemplates,
): List<RemovalLine> =
    rows.filter { it.state == AlarmState.REMOVE }.map { row ->
        val name = row.title?.takeIf { it.isNotBlank() } ?: templates.untitled
        val template = if (row.reason == RemovalReason.MOVED) templates.moved else templates.cancelled
        RemovalLine(row.id, String.format(template, name, alarmTime(row.at, zone, format)))
    }
