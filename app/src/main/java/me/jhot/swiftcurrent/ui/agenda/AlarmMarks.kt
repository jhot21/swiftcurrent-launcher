package me.jhot.swiftcurrent.ui.agenda

import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.events.eventLink
import me.jhot.swiftcurrent.clock.events.eventRingsAt
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The locale's short time can carry a narrow or regular no-break space before AM/PM; a plain space reads the same
// and keeps the line breaking predictably.
private fun alarmTime(at: Instant, zone: ZoneId, format: DateTimeFormatter): String =
    format.format(at.atZone(zone)).replace('\u202f', ' ').replace('\u00a0', ' ')

/** The alarm marks the agenda shows, keyed by occurrence: a time to ring, or a dropped time a move left behind. */
fun alarmMarks(
    alarms: List<Alarm>,
    zone: ZoneId,
    format: DateTimeFormatter,
): Map<OccurrenceKey, AlarmMark> =
    alarms.mapNotNull { alarm ->
        val key = alarm.rule.eventLink?.key ?: return@mapNotNull null
        val at = alarm.eventRingsAt() ?: return@mapNotNull null
        key to AlarmMark(alarmTime(at, zone, format), dropped = alarm.dropped)
    }.toMap()
