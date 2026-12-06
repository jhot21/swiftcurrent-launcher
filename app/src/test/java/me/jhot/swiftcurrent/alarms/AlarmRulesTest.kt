package me.jhot.swiftcurrent.alarms

import me.jhot.swiftcurrent.clock.OccurrenceKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class AlarmRulesTest {
    private val zone = ZoneId.of("America/Denver")

    private fun at(d: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(2026, 11, d, h, m, 0, 0, zone).toInstant()

    private fun alarm(id: Long, at: Instant, state: AlarmState) = EventAlarm(
        id = id,
        key = OccurrenceKey(id, null),
        calendarId = 1,
        title = null,
        eventStart = at,
        rule = AlarmRule.At(at),
        at = at,
        label = "",
        state = state,
    )

    @Test
    fun alarm_is_truncated_to_the_minute() {
        val start = ZonedDateTime.of(2026, 11, 12, 9, 30, 45, 0, zone).toInstant()
        assertEquals(at(12, 9, 20), AlarmRules.alarmAt(AlarmRule.BeforeStart(10), start))
        assertEquals(at(12, 9, 30), AlarmRules.alarmAt(AlarmRule.At(start), start))
    }

    @Test
    fun due_exactly_two_hours_ahead_but_not_a_minute_more() {
        val now = at(10, 9, 0)
        assertTrue(AlarmRules.isDue(now.plus(Duration.ofHours(2)), now, zone))
        assertFalse(AlarmRules.isDue(now.plus(Duration.ofHours(2)).plus(Duration.ofMinutes(1)), now, zone))
    }

    @Test
    fun the_current_minute_is_neither_due_nor_savable() {
        val now = ZonedDateTime.of(2026, 11, 10, 9, 0, 30, 0, zone).toInstant()
        val at = at(10, 9, 0)
        assertFalse(AlarmRules.canSave(at, now))
        assertFalse(AlarmRules.isDue(at, now, zone))
    }

    @Test
    fun both_instants_of_a_repeated_local_hour_are_handed_over() {
        // DST ends at 02:00 on 1 Nov 2026, so 01:30 happens twice: 07:30Z (MDT) and 08:30Z (MST).
        val now = ZonedDateTime.of(2026, 11, 1, 0, 50, 0, 0, zone).toInstant()
        val first = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, zone).toInstant()
        val second = first.plus(Duration.ofHours(1))
        // Google Clock rings the second one (seen on the emulator), so that one is exact.
        assertTrue(AlarmRules.isDue(second, now, zone))
        assertTrue(AlarmRules.isDue(second, first.plusSeconds(600), zone))
        // The first one cannot be asked for; it is still handed over, to ring an hour late rather than never.
        assertTrue(AlarmRules.isDue(first, now, zone))
        assertFalse(AlarmRules.isDue(first, first.plusSeconds(600), zone))
    }

    @Test
    fun label_has_title_date_and_time() {
        val start = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, zone).toInstant()
        assertEquals(
            "Standup (Thu, Dec 10, 9:00)",
            AlarmRules.label("Standup", start, zone, Locale.US, is24Hour = true, untitled = "Event"),
        )
        // An absent or blank title falls back to the caller's untitled word.
        assertEquals(
            "Event (Thu, Dec 10, 9:00)",
            AlarmRules.label("  ", start, zone, Locale.US, is24Hour = true, untitled = "Event"),
        )
    }

    @Test
    fun label_uses_12_hour_time_when_asked() {
        val start = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, zone).toInstant()
        assertEquals(
            "Standup (Thu, Dec 10, 9:00 AM)",
            AlarmRules.label("Standup", start, zone, Locale.US, is24Hour = false, untitled = "Event"),
        )
    }

    @Test
    fun next_wake_is_the_earliest_future_point() {
        val now = at(10, 9, 0)

        // A WAITING alarm watches both when it enters the lead window and its last check.
        val waiting = alarm(1, now.plus(Duration.ofMinutes(150)), AlarmState.WAITING)
        assertEquals(now.plus(Duration.ofMinutes(30)), AlarmRules.nextWake(listOf(waiting), now))

        // IN_CLOCK and REMOVE only need their last check.
        val inClock = alarm(2, now.plus(Duration.ofMinutes(60)), AlarmState.IN_CLOCK)
        val remove = alarm(3, now.plus(Duration.ofMinutes(45)), AlarmState.REMOVE)
        assertEquals(now.plus(Duration.ofMinutes(35)), AlarmRules.nextWake(listOf(inClock, remove), now))

        // DROPPED contributes nothing, and points already past are skipped.
        val dropped = alarm(4, now.plus(Duration.ofMinutes(40)), AlarmState.DROPPED)
        val past = alarm(5, now.minus(Duration.ofMinutes(60)), AlarmState.WAITING)
        assertEquals(
            now.plus(Duration.ofMinutes(35)),
            AlarmRules.nextWake(listOf(inClock, remove, dropped, past), now),
        )

        assertNull(AlarmRules.nextWake(emptyList(), now))
    }
}
