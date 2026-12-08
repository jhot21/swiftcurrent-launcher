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
}
