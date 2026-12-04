package me.jhot.swiftcurrent.ui.agenda

import me.jhot.swiftcurrent.alarms.AlarmRule
import me.jhot.swiftcurrent.alarms.AlarmState
import me.jhot.swiftcurrent.alarms.EventAlarm
import me.jhot.swiftcurrent.alarms.OccurrenceKey
import me.jhot.swiftcurrent.alarms.RemovalReason
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class AlarmMarksTest {
    private val zone: ZoneId = ZoneId.of("UTC")
    private val six: Instant = Instant.parse("2026-12-04T06:00:00Z")
    private val format: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm'\u202f'a", Locale.US)
    private val templates = RemovalTemplates(
        untitled = "Untitled",
        cancelled = "%1\$s cancelled %2\$s",
        moved = "%1\$s moved %2\$s",
    )

    private fun alarm(
        id: Long,
        state: AlarmState,
        title: String? = "Standup",
        reason: RemovalReason? = null,
    ) = EventAlarm(
        id = id,
        key = OccurrenceKey(id, null),
        calendarId = 1,
        title = title,
        eventStart = six,
        rule = AlarmRule.At(six),
        at = six,
        label = "",
        state = state,
        reason = reason,
    )

    @Test
    fun waiting_and_handed_over_alarms_are_marked_with_their_time() {
        val rows = listOf(
            alarm(1, AlarmState.WAITING),
            alarm(2, AlarmState.IN_CLOCK),
        )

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
        val rows = listOf(alarm(1, AlarmState.DROPPED))

        assertEquals(mapOf(OccurrenceKey(1, null) to AlarmMark("6:00 AM", dropped = true)), alarmMarks(rows, zone, format))
    }

    @Test
    fun a_removal_has_no_mark() {
        val rows = listOf(alarm(1, AlarmState.REMOVE, reason = RemovalReason.CANCELLED))

        assertEquals(emptyMap<OccurrenceKey, AlarmMark>(), alarmMarks(rows, zone, format))
    }

    @Test
    fun removal_lines_name_the_event_and_say_why() {
        val rows = listOf(
            alarm(1, AlarmState.REMOVE, reason = RemovalReason.MOVED),
            alarm(2, AlarmState.REMOVE, reason = RemovalReason.CANCELLED),
            alarm(3, AlarmState.REMOVE, reason = null),
            alarm(4, AlarmState.WAITING),
        )

        assertEquals(
            listOf(
                RemovalLine(1, "Standup moved 6:00 AM"),
                RemovalLine(2, "Standup cancelled 6:00 AM"),
                RemovalLine(3, "Standup cancelled 6:00 AM"),
            ),
            removalLines(rows, zone, format, templates),
        )
    }

    @Test
    fun a_blank_title_reads_as_untitled() {
        val rows = listOf(
            alarm(1, AlarmState.REMOVE, title = "", reason = RemovalReason.CANCELLED),
            alarm(2, AlarmState.REMOVE, title = null, reason = RemovalReason.CANCELLED),
        )

        assertEquals(
            listOf(
                RemovalLine(1, "Untitled cancelled 6:00 AM"),
                RemovalLine(2, "Untitled cancelled 6:00 AM"),
            ),
            removalLines(rows, zone, format, templates),
        )
    }
}
