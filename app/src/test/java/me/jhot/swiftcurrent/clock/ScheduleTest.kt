package me.jhot.swiftcurrent.clock

import me.jhot.swiftcurrent.alarms.OccurrenceKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class ScheduleTest {
    private val denver = ZoneId.of("America/Denver")

    // 2026-12-07 is a Monday.
    private val monday = LocalDate.of(2026, 12, 7)
    private val seven = LocalTime.of(7, 0)

    private fun at(date: LocalDate, time: LocalTime, zone: ZoneId = denver): Instant =
        LocalDateTime.of(date, time).atZone(zone).toInstant()

    private fun link(start: Instant) = EventLink(OccurrenceKey(1, null), calendarId = 2, title = "Standup", start = start)

    @Test
    fun oneOff_laterToday_isToday() {
        val rule = Schedule.oneOff(seven, at(monday, LocalTime.of(6, 59)), denver)

        assertEquals(Rule.Once(seven, monday), rule)
    }

    @Test
    fun oneOff_currentMinute_isTomorrow() {
        listOf(seven, LocalTime.of(7, 0, 30)).forEach { now ->
            assertEquals(Rule.Once(seven, monday.plusDays(1)), Schedule.oneOff(seven, at(monday, now), denver))
        }
    }

    @Test
    fun nextRing_isStrictlyAfter() {
        val ring = at(monday, seven)
        val once = Rule.Once(seven, monday)
        val weekly = Rule.Weekly(seven, setOf(MONDAY))

        assertEquals(ring, Schedule.nextRing(once, ring.minusMillis(1), denver))
        assertNull(Schedule.nextRing(once, ring, denver))
        assertEquals(at(monday.plusWeeks(1), seven), Schedule.nextRing(weekly, ring, denver))
        assertNull(Schedule.nextRing(Rule.EventFixed(ring, link(ring)), ring, denver))
        assertNull(Schedule.nextRing(Rule.EventOffset(0, link(ring)), ring, denver))
    }

    @Test
    fun once_inPast_isNull() {
        assertNull(Schedule.nextRing(Rule.Once(seven, monday), at(monday.plusDays(1), seven), denver))
    }

    @Test
    fun weekly_picksNextListedDay() {
        val rule = Rule.Weekly(seven, setOf(MONDAY, FRIDAY))

        assertEquals(at(monday.plusDays(4), seven), Schedule.nextRing(rule, at(monday, LocalTime.NOON), denver))
        assertEquals(at(monday, seven), Schedule.nextRing(rule, at(monday, LocalTime.of(6, 0)), denver))
    }

    @Test
    fun weekly_withNoDays_isNull() {
        assertNull(Schedule.nextRing(Rule.Weekly(seven, emptySet()), at(monday, seven), denver))
    }

    @Test
    fun weekly_skipsPausedDatesInclusive() {
        // Paused from one Monday to the next, so both ends are ring days.
        val rule = Rule.Weekly(seven, setOf(MONDAY), pause = monday..monday.plusWeeks(1))

        assertEquals(at(monday.plusWeeks(2), seven), Schedule.nextRing(rule, at(monday.minusDays(1), seven), denver))
    }

    @Test
    fun springForwardGap_ringsAtFollowingValidInstant() {
        val gapDay = LocalDate.of(2027, 3, 14)
        val time = LocalTime.of(2, 30)
        val before = at(gapDay.minusDays(1), seven)
        val expected = LocalDateTime.of(gapDay, LocalTime.of(3, 30)).toInstant(ZoneOffset.ofHours(-6))

        assertEquals(expected, Schedule.nextRing(Rule.Once(time, gapDay), before, denver))
        assertEquals(expected, Schedule.nextRing(Rule.Weekly(time, setOf(gapDay.dayOfWeek)), before, denver))
    }

    @Test
    fun fallBackOverlap_usesEarlierOffset() {
        val overlapDay = LocalDate.of(2027, 11, 7)
        val time = LocalTime.of(1, 30)
        val rule = Rule.Weekly(time, java.time.DayOfWeek.entries.toSet())
        val first = LocalDateTime.of(overlapDay, time).toInstant(ZoneOffset.ofHours(-6))

        assertEquals(first, Schedule.nextRing(rule, at(overlapDay.minusDays(1), seven), denver))
        assertEquals(at(overlapDay.plusDays(1), time), Schedule.nextRing(rule, first, denver))
    }

    @Test
    fun zoneChange_keepsWallTime() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val after = at(monday.minusDays(2), seven)

        listOf(Rule.Once(seven, monday), Rule.Weekly(seven, setOf(MONDAY))).forEach { rule ->
            assertEquals(at(monday, seven), Schedule.nextRing(rule, after, denver))
            assertEquals(at(monday, seven, tokyo), Schedule.nextRing(rule, after, tokyo))
        }
    }

    @Test
    fun eventFixed_keepsInstantAcrossZones() {
        val ring = at(monday, seven)
        val rule = Rule.EventFixed(ring, link(ring.plusSeconds(3600)))

        listOf(denver, ZoneId.of("Asia/Tokyo")).forEach { zone ->
            assertEquals(ring, Schedule.nextRing(rule, ring.minusSeconds(60), zone))
        }
    }

    @Test
    fun eventOffset_subtractsAndTruncatesToMinute() {
        val start = at(monday, LocalTime.of(9, 0, 45))
        val rule = Rule.EventOffset(30, link(start))

        assertEquals(at(monday, LocalTime.of(8, 30)), Schedule.nextRing(rule, at(monday, seven), denver))
    }

    @Test
    fun weeklyOrOnce_emptyDays_isOneOff() {
        val now = at(monday, LocalTime.of(6, 0))

        assertEquals(Rule.Once(seven, monday), Schedule.weeklyOrOnce(seven, emptySet(), now, denver))
        assertEquals(Rule.Weekly(seven, setOf(FRIDAY)), Schedule.weeklyOrOnce(seven, setOf(FRIDAY), now, denver))
    }
}
