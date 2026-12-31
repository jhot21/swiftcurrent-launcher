package me.jhot.swiftcurrent.ui.agenda

import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class AlarmMarksTest {
    private val zone: ZoneId = ZoneId.of("UTC")
    private val six: Instant = Instant.parse("2026-12-04T06:00:00Z")
    private val format: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm'\u202f'a", Locale.US)

    private fun link(id: Long) = EventLink(OccurrenceKey(id, null), 1, "Standup", six.plus(Duration.ofMinutes(30)))

    private fun fixed(id: Long, dropped: Boolean = false) =
        Alarm(id, Rule.EventFixed(six, link(id)), "Standup", enabled = true, dropped = dropped)

    private fun offset(id: Long) = Alarm(id, Rule.EventOffset(30, link(id)), "Standup", enabled = true)

    @Test
    fun event_alarms_are_marked_with_their_time() {
        val rows = listOf(fixed(1), offset(2))

        assertEquals(
            mapOf(
                OccurrenceKey(1, null) to AlarmMark("6:00 AM"),
                OccurrenceKey(2, null) to AlarmMark("6:00 AM"),
            ),
            alarmMarks(rows, zone, format),
        )

        val noBreak = DateTimeFormatter.ofPattern("h:mm'\u00a0'a", Locale.US)
        assertEquals(
            mapOf(
                OccurrenceKey(1, null) to AlarmMark("6:00 AM"),
                OccurrenceKey(2, null) to AlarmMark("6:00 AM"),
            ),
            alarmMarks(rows, zone, noBreak),
        )
    }

    @Test
    fun a_dropped_alarm_is_marked_as_dropped() {
        assertEquals(
            mapOf(OccurrenceKey(1, null) to AlarmMark("6:00 AM", dropped = true)),
            alarmMarks(listOf(fixed(1, dropped = true)), zone, format),
        )
    }

    @Test
    fun other_alarms_have_no_mark() {
        val weekly = Alarm(3, Rule.Once(LocalTime.of(6, 0), LocalDate.of(2026, 12, 4)), "Up", enabled = true)

        assertEquals(emptyMap<OccurrenceKey, AlarmMark>(), alarmMarks(listOf(weekly), zone, format))
    }

    private val date: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val key = OccurrenceKey(1, null)

    private fun at(hhmm: String, id: Long, enabled: Boolean = true, dropped: Boolean = false) =
        Alarm(id, Rule.EventFixed(Instant.parse("2026-12-04T$hhmm:00Z"), link(1)), "Standup", enabled, dropped = dropped)

    @Test
    fun the_mark_is_the_earliest_enabled_alarm_and_counts_the_rest() {
        val rows = listOf(at("10:45", 1), at("10:30", 2), at("09:00", 3, enabled = false))

        assertEquals(mapOf(key to AlarmMark("10:30 AM", more = 1)), alarmMarks(rows, zone, format))
    }

    @Test
    fun an_enabled_alarm_wins_over_a_dropped_one() {
        val rows = listOf(at("05:00", 1, dropped = true), at("10:30", 2))

        assertEquals(mapOf(key to AlarmMark("10:30 AM")), alarmMarks(rows, zone, format))
    }

    @Test
    fun only_switched_off_alarms_leave_no_mark() {
        assertEquals(emptyMap<OccurrenceKey, AlarmMark>(), alarmMarks(listOf(at("10:30", 1, enabled = false)), zone, format))
    }

    @Test
    fun items_are_listed_earliest_first_with_how_they_were_set() {
        val before = Alarm(1, Rule.EventOffset(45, link(1).copy(start = Instant.parse("2026-12-04T11:30:00Z"))), "Standup", true)
        val rows = listOf(before, at("09:00", 2, enabled = false), at("08:00", 3, dropped = true))

        assertEquals(
            mapOf(
                key to listOf(
                    EventAlarmItem(3, "8:00 AM", null, "Dec 4", off = false, dropped = true),
                    EventAlarmItem(2, "9:00 AM", null, "Dec 4", off = true, dropped = false),
                    EventAlarmItem(1, "10:45 AM", 45, "Dec 4", off = false, dropped = false),
                ),
            ),
            alarmItems(rows, zone, format, date),
        )
    }
}
