package me.jhot.swiftcurrent.alarms

import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.OccurrenceKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmChangesTest {
    private val zone = ZoneId.of("America/Denver")

    private fun at(d: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(2026, 11, d, h, m, 0, 0, zone).toInstant()

    private fun labelOf(title: String?, start: Instant): String =
        "${title ?: "Event"}@${start.toEpochMilli()}"

    private fun event(
        title: String? = "Standup",
        start: Instant = at(12, 9),
        key: OccurrenceKey = OccurrenceKey(7, null),
        calendarId: Long = 1,
    ) = AgendaEvent(
        title = title,
        start = start,
        end = start.plus(Duration.ofHours(1)),
        allDay = false,
        location = null,
        calendarColor = 0,
        calendarId = calendarId,
        eventId = key.seriesId,
        key = key,
    )

    private fun alarm(
        id: Long = 1,
        key: OccurrenceKey = OccurrenceKey(7, null),
        calendarId: Long = 1,
        title: String? = "Standup",
        eventStart: Instant = at(12, 9),
        rule: AlarmRule = AlarmRule.BeforeStart(60),
        state: AlarmState,
        reason: RemovalReason? = null,
    ): EventAlarm {
        val at = AlarmRules.alarmAt(rule, eventStart)
        return EventAlarm(
            id = id,
            key = key,
            calendarId = calendarId,
            title = title,
            eventStart = eventStart,
            rule = rule,
            at = at,
            label = labelOf(title, eventStart),
            state = state,
            reason = reason,
        )
    }

    @Test
    fun an_exact_key_matches_a_moved_one_off() {
        val alarm = alarm(state = AlarmState.WAITING)
        val moved = event(start = at(12, 11))

        assertEquals(moved, AlarmChanges.match(alarm, listOf(moved), zone))
    }

    @Test
    fun a_series_occurrence_matches_by_local_date_when_the_key_changed() {
        val oldStart = at(12, 9)
        val alarm = alarm(key = OccurrenceKey(7, oldStart.toEpochMilli()), eventStart = oldStart, state = AlarmState.WAITING)
        val moved = event(start = at(12, 14), key = OccurrenceKey(7, at(12, 14).toEpochMilli()))

        assertEquals(moved, AlarmChanges.match(alarm, listOf(moved), zone))
    }

    @Test
    fun the_nearest_start_wins_among_the_series_on_that_date() {
        val oldStart = at(12, 9)
        val alarm = alarm(key = OccurrenceKey(7, oldStart.toEpochMilli()), eventStart = oldStart, state = AlarmState.WAITING)
        val near = event(start = at(12, 10), key = OccurrenceKey(7, at(12, 10).toEpochMilli()))
        val far = event(start = at(12, 20), key = OccurrenceKey(7, at(12, 20).toEpochMilli()))
        val anotherDay = event(start = at(13, 9), key = OccurrenceKey(7, at(13, 9).toEpochMilli()))

        assertEquals(near, AlarmChanges.match(alarm, listOf(far, anotherDay, near), zone))
    }

    @Test
    fun calendar_title_and_start_match_after_an_id_change() {
        val alarm = alarm(state = AlarmState.WAITING)
        val recreated = event(key = OccurrenceKey(9, null))

        assertEquals(recreated, AlarmChanges.match(alarm, listOf(recreated), zone))
    }

    @Test
    fun an_unknown_event_does_not_match() {
        val alarm = alarm(state = AlarmState.WAITING)

        assertNull(AlarmChanges.match(alarm, emptyList(), zone))
        assertNull(
            AlarmChanges.match(
                alarm,
                listOf(event(start = at(12, 11), key = OccurrenceKey(9, null), calendarId = 2)),
                zone,
            ),
        )
    }

    @Test
    fun a_matched_event_replaces_the_stored_key() {
        val alarm = alarm(state = AlarmState.WAITING)
        val recreated = event(key = OccurrenceKey(9, null))
        val matched = AlarmChanges.match(alarm, listOf(recreated), zone)

        assertEquals(listOf(alarm.copy(key = recreated.key)), AlarmChanges.apply(alarm, matched, at(10, 9), ::labelOf))
    }

    @Test
    fun waiting_before_start_moved_follows_the_event() {
        val alarm = alarm(state = AlarmState.WAITING)
        val moved = event(start = at(12, 11))

        assertEquals(
            listOf(
                alarm.copy(
                    key = moved.key,
                    eventStart = moved.start,
                    at = at(12, 10),
                    label = labelOf(moved.title, moved.start),
                ),
            ),
            AlarmChanges.apply(alarm, moved, at(10, 9), ::labelOf),
        )
    }

    @Test
    fun waiting_at_moved_keeps_its_time() {
        val fixed = at(12, 8)
        val alarm = alarm(rule = AlarmRule.At(fixed), state = AlarmState.WAITING)
        val moved = event(start = at(12, 11))

        val result = AlarmChanges.apply(alarm, moved, at(10, 9), ::labelOf)

        assertEquals(
            listOf(
                alarm.copy(
                    key = moved.key,
                    eventStart = moved.start,
                    label = labelOf(moved.title, moved.start),
                ),
            ),
            result,
        )
        assertEquals(fixed, result.single().at)
    }

    @Test
    fun waiting_cancelled_is_deleted() {
        val alarm = alarm(state = AlarmState.WAITING)

        assertTrue(AlarmChanges.apply(alarm, null, at(10, 9), ::labelOf).isEmpty())
    }

    @Test
    fun in_clock_before_start_moved_replaces_the_row() {
        val alarm = alarm(state = AlarmState.IN_CLOCK)
        val moved = event(start = at(12, 11))

        assertEquals(
            listOf(
                alarm.copy(state = AlarmState.REMOVE, reason = RemovalReason.MOVED),
                EventAlarm(
                    id = 0,
                    key = moved.key,
                    calendarId = moved.calendarId,
                    title = moved.title,
                    eventStart = moved.start,
                    rule = AlarmRule.BeforeStart(60),
                    at = at(12, 10),
                    label = labelOf(moved.title, moved.start),
                    state = AlarmState.WAITING,
                ),
            ),
            AlarmChanges.apply(alarm, moved, at(10, 9), ::labelOf),
        )
    }

    @Test
    fun in_clock_at_moved_updates_only_the_start() {
        val alarm = alarm(rule = AlarmRule.At(at(12, 8)), state = AlarmState.IN_CLOCK)
        val moved = event(start = at(12, 11))

        assertEquals(
            listOf(alarm.copy(key = moved.key, eventStart = moved.start)),
            AlarmChanges.apply(alarm, moved, at(10, 9), ::labelOf),
        )
    }

    @Test
    fun in_clock_cancelled_awaits_removal() {
        val alarm = alarm(state = AlarmState.IN_CLOCK)

        assertEquals(
            listOf(alarm.copy(state = AlarmState.REMOVE, reason = RemovalReason.CANCELLED)),
            AlarmChanges.apply(alarm, null, at(10, 9), ::labelOf),
        )
    }

    @Test
    fun remove_rows_are_left_alone() {
        val alarm = alarm(state = AlarmState.REMOVE, reason = RemovalReason.MOVED)

        assertEquals(listOf(alarm), AlarmChanges.apply(alarm, null, at(10, 9), ::labelOf))
        assertEquals(listOf(alarm), AlarmChanges.apply(alarm, event(start = at(12, 11)), at(10, 9), ::labelOf))
    }

    @Test
    fun dropped_cancelled_is_deleted() {
        val alarm = alarm(state = AlarmState.DROPPED)

        assertTrue(AlarmChanges.apply(alarm, null, at(10, 9), ::labelOf).isEmpty())
    }

    @Test
    fun dropped_moved_keeps_its_state() {
        val alarm = alarm(state = AlarmState.DROPPED)
        val moved = event(start = at(12, 11))

        val result = AlarmChanges.apply(alarm, moved, at(10, 9), ::labelOf)

        assertEquals(listOf(alarm.copy(key = moved.key, eventStart = moved.start)), result)
        assertEquals(alarm.at, result.single().at)
        assertEquals(alarm.label, result.single().label)
    }

    @Test
    fun an_unchanged_event_changes_nothing() {
        val unchanged = event()
        for (state in listOf(AlarmState.WAITING, AlarmState.IN_CLOCK, AlarmState.DROPPED)) {
            val alarm = alarm(state = state)
            assertEquals(listOf(alarm), AlarmChanges.apply(alarm, unchanged, at(10, 9), ::labelOf))
        }
    }

    @Test
    fun a_title_change_relabels_waiting_rows_only() {
        val renamed = event(title = "Renamed")
        val waiting = alarm(state = AlarmState.WAITING)

        assertEquals(
            listOf(waiting.copy(title = "Renamed", label = labelOf("Renamed", renamed.start))),
            AlarmChanges.apply(waiting, renamed, at(10, 9), ::labelOf),
        )

        val inClock = alarm(state = AlarmState.IN_CLOCK)
        assertEquals(
            listOf(inClock.copy(title = "Renamed")),
            AlarmChanges.apply(inClock, renamed, at(10, 9), ::labelOf),
        )
    }

    @Test
    fun a_move_that_puts_the_alarm_in_the_past_drops_it() {
        val now = at(12, 9, 30)
        val moved = event(start = at(12, 10))

        val waiting = alarm(state = AlarmState.WAITING)
        assertEquals(
            listOf(
                waiting.copy(
                    key = moved.key,
                    eventStart = moved.start,
                    at = at(12, 9),
                    label = labelOf(moved.title, moved.start),
                    state = AlarmState.DROPPED,
                ),
            ),
            AlarmChanges.apply(waiting, moved, now, ::labelOf),
        )

        val inClock = alarm(state = AlarmState.IN_CLOCK)
        assertEquals(
            listOf(
                inClock.copy(state = AlarmState.REMOVE, reason = RemovalReason.MOVED),
                EventAlarm(
                    id = 0,
                    key = moved.key,
                    calendarId = moved.calendarId,
                    title = moved.title,
                    eventStart = moved.start,
                    rule = AlarmRule.BeforeStart(60),
                    at = at(12, 9),
                    label = labelOf(moved.title, moved.start),
                    state = AlarmState.DROPPED,
                ),
            ),
            AlarmChanges.apply(inClock, moved, now, ::labelOf),
        )
    }

    @Test
    fun a_decline_changes_nothing() {
        val alarm = alarm(state = AlarmState.WAITING)

        assertEquals(listOf(alarm), AlarmChanges.apply(alarm, event(), at(10, 9), ::labelOf))
    }

    @Test
    fun a_series_split_by_this_and_following_is_found_by_calendar_title_and_date() {
        val stored = alarm(key = OccurrenceKey(7, at(12, 9).toEpochMilli()), state = AlarmState.WAITING)
        val moved = event(start = at(12, 10), key = OccurrenceKey(8, at(12, 10).toEpochMilli()))
        assertEquals(moved, AlarmChanges.match(stored, listOf(moved), zone))
    }

    @Test
    fun the_series_split_rule_ignores_other_calendars_titles_dates_and_one_offs() {
        val stored = alarm(key = OccurrenceKey(7, at(12, 9).toEpochMilli()), state = AlarmState.WAITING)
        val key = OccurrenceKey(8, 1)
        val others = listOf(
            event(start = at(12, 10), key = key, calendarId = 2),
            event(start = at(12, 10), key = key, title = "Retro"),
            event(start = at(13, 10), key = key),
            event(start = at(12, 10), key = OccurrenceKey(9, null)),
        )
        assertNull(AlarmChanges.match(stored, others, zone))
        // A deleted one-off must not adopt a namesake.
        assertNull(AlarmChanges.match(alarm(state = AlarmState.WAITING), listOf(event(start = at(12, 10), key = key)), zone))
    }
}
