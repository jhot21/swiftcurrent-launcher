package me.jhot.swiftcurrent.ui.agenda

import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.events.eventLink
import me.jhot.swiftcurrent.clock.events.eventRingsAt
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The locale's short time can carry a narrow or regular no-break space before AM/PM; a plain space reads the same
// and keeps the line breaking predictably.
private fun alarmTime(at: Instant, zone: ZoneId, format: DateTimeFormatter): String =
    format.format(at.atZone(zone)).replace('\u202f', ' ').replace('\u00a0', ' ')

/** One alarm in an expanded event: [minutesBefore] is null for a picked time, and [date] is the day it rings. */
data class EventAlarmItem(
    val id: Long,
    val time: String,
    val minutesBefore: Int?,
    val date: String,
    val off: Boolean,
    val dropped: Boolean,
)

private class Placed(val key: OccurrenceKey, val at: Instant, val alarm: Alarm)

/** The event alarms of each occurrence, earliest ring first. */
private fun byOccurrence(alarms: List<Alarm>): Map<OccurrenceKey, List<Placed>> =
    alarms.mapNotNull { alarm ->
        val key = alarm.rule.eventLink?.key ?: return@mapNotNull null
        val at = alarm.eventRingsAt() ?: return@mapNotNull null
        Placed(key, at, alarm)
    }.sortedBy { it.at }.groupBy { it.key }

/**
 * The alarm marks the agenda's collapsed rows show: the earliest alarm that will ring and how many more will, or a
 * dropped time a move left behind when none will. A switched-off alarm has no mark.
 */
fun alarmMarks(
    alarms: List<Alarm>,
    zone: ZoneId,
    format: DateTimeFormatter,
): Map<OccurrenceKey, AlarmMark> =
    byOccurrence(alarms).mapNotNull { (key, placed) ->
        val live = placed.filter { it.alarm.enabled && !it.alarm.dropped }
        val first = live.firstOrNull()
        val mark = if (first != null) {
            AlarmMark(alarmTime(first.at, zone, format), more = live.size - 1)
        } else {
            placed.firstOrNull { it.alarm.dropped }?.let { AlarmMark(alarmTime(it.at, zone, format), dropped = true) }
        }
        mark?.let { key to it }
    }.toMap()

/** Every alarm of each occurrence, as the expanded event lists them. */
fun alarmItems(
    alarms: List<Alarm>,
    zone: ZoneId,
    time: DateTimeFormatter,
    date: DateTimeFormatter,
): Map<OccurrenceKey, List<EventAlarmItem>> =
    byOccurrence(alarms).mapValues { (_, placed) ->
        placed.map {
            EventAlarmItem(
                id = it.alarm.id,
                time = alarmTime(it.at, zone, time),
                minutesBefore = (it.alarm.rule as? Rule.EventOffset)?.minutes,
                date = date.format(it.at.atZone(zone)),
                off = !it.alarm.enabled,
                dropped = it.alarm.dropped,
            )
        }
    }
