package me.jhot.swiftcurrent.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class LifecycleTest {
    private val denver = ZoneId.of("America/Denver")
    private val settings = Settings()

    // 2026-12-07 is a Monday.
    private val monday = LocalDate.of(2026, 12, 7)
    private val seven = LocalTime.of(7, 0)
    private val ring = at(monday, seven)

    private fun at(date: LocalDate, time: LocalTime, zone: ZoneId = denver): Instant =
        LocalDateTime.of(date, time).atZone(zone).toInstant()

    private fun min(n: Long) = Duration.ofMinutes(n)

    private val daily = Alarm(1, Rule.Weekly(seven, DayOfWeek.entries.toSet()), "Wake", enabled = true, revision = 3)
    private val once = Alarm(2, Rule.Once(seven, monday), "Once", enabled = true, revision = 1)
    private val event = run {
        val start = ring.plus(min(30))
        val link = EventLink(OccurrenceKey(9, null), calendarId = 2, title = "Standup", start = start)
        Alarm(3, Rule.EventOffset(30, link), "Standup", enabled = true, revision = 1)
    }

    private fun waiting(alarm: Alarm, at: Instant = ring, lastDone: Instant? = null) =
        Occurrence(alarm.id, alarm.revision, at, Phase.WAITING, ringsAt = at, lastDone = lastDone)

    private fun ringing(alarm: Alarm, since: Instant = ring) =
        Occurrence(alarm.id, alarm.revision, ring, Phase.RINGING, ringsAt = ring, deadline = since.plus(min(5)))

    private fun snoozed(alarm: Alarm, until: Instant) =
        Occurrence(alarm.id, alarm.revision, ring, Phase.SNOOZED, ringsAt = until)

    private fun step(alarm: Alarm, occ: Occurrence?, event: Event, now: Instant) =
        Lifecycle.step(alarm, occ, event, now, denver, settings)

    @Test
    fun stop_deletesOnceAndEventAlarms() {
        listOf(once, event).forEach { alarm ->
            val occ = ringing(alarm)

            val out = step(alarm, occ, Event.Stop(occ.token), ring.plus(min(1)))

            assertNull(out.alarm)
            assertNull(out.occurrence)
            assertEquals(listOf(Effect.StopRinging(alarm.id), Effect.ClearNotices(alarm.id)), out.effects)
        }
    }

    @Test
    fun stop_weekly_waitsForNextDay() {
        val occ = ringing(daily)

        val out = step(daily, occ, Event.Stop(occ.token), ring.plus(min(1)))

        val tomorrow = at(monday.plusDays(1), seven)
        assertEquals(daily, out.alarm)
        assertEquals(waiting(daily, tomorrow, lastDone = ring), out.occurrence)
        assertEquals(listOf(Effect.StopRinging(daily.id), Effect.ClearNotices(daily.id)), out.effects)
    }

    @Test
    fun stop_whileSnoozed_endsTheOccurrence() {
        val occ = snoozed(daily, ring.plus(min(10)))

        val out = step(daily, occ, Event.Stop(occ.token), ring.plus(min(3)))

        assertEquals(waiting(daily, at(monday.plusDays(1), seven), lastDone = ring), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id)), out.effects)
    }

    @Test
    fun fired_startsRinging_withDeadlineFromNow() {
        val occ = waiting(daily)
        val now = ring.plusSeconds(2)

        val out = step(daily, occ, Event.Fired(occ.token), now)

        assertEquals(occ.copy(phase = Phase.RINGING, deadline = now.plus(min(5))), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.StartRinging(occ.token)), out.effects)
    }

    @Test
    fun snooze_ringsInTenMinutes_andRestartsDeadline() {
        val occ = ringing(daily)
        val now = ring.plus(min(2))

        val snoozedOut = step(daily, occ, Event.Snooze(occ.token), now)

        val until = now.plus(min(10))
        assertEquals(snoozed(daily, until), snoozedOut.occurrence)
        assertEquals(listOf(Effect.StopRinging(daily.id), Effect.Snoozed(occ.token, until)), snoozedOut.effects)

        // The snooze fire carries the same token and starts a fresh 5-minute silence timeout.
        val fireAt = until.plusSeconds(1)
        val again = step(daily, snoozedOut.occurrence, Event.Fired(occ.token), fireAt)

        assertEquals(Phase.RINGING, again.occurrence!!.phase)
        assertEquals(fireAt.plus(min(5)), again.occurrence.deadline)
        assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.StartRinging(occ.token)), again.effects)
    }

    @Test
    fun snooze_whenNotRinging_changesNothing() {
        val occ = waiting(daily)

        val out = step(daily, occ, Event.Snooze(occ.token), ring.minus(min(1)))

        assertEquals(Outcome(daily, occ, emptyList()), out)
    }

    @Test
    fun timeout_reportsMissed() {
        val occ = ringing(daily)

        val out = step(daily, occ, Event.TimedOut(occ.token), ring.plus(min(5)))

        assertEquals(waiting(daily, at(monday.plusDays(1), seven), lastDone = ring), out.occurrence)
        assertEquals(
            listOf(Effect.StopRinging(daily.id), Effect.ClearNotices(daily.id), Effect.Missed(daily.id, "Wake", ring)),
            out.effects,
        )

        val onceOut = step(once, ringing(once), Event.TimedOut(ringing(once).token), ring.plus(min(5)))
        assertNull(onceOut.alarm)
        assertTrue(Effect.Missed(once.id, "Once", ring) in onceOut.effects)
    }

    @Test
    fun overdueWithinSilence_rings() {
        listOf(waiting(daily), snoozed(daily, ring)).forEach { occ ->
            // Exactly the silence time overdue still rings.
            listOf(ring, ring.plus(min(3)), ring.plus(min(5))).forEach { now ->
                val out = step(daily, occ, Event.Recompute, now)

                assertEquals(occ.copy(phase = Phase.RINGING, deadline = now.plus(min(5))), out.occurrence)
                assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.StartRinging(occ.token)), out.effects)
            }
        }
    }

    @Test
    fun overdueRecompute_thenFired_isValid_andKeepsDeadline() {
        val occ = waiting(daily)
        val found = ring.plus(min(2))
        val rung = step(daily, occ, Event.Recompute, found).occurrence!!

        // The service starts and reports Fired, and again after a restart.
        listOf(found.plusSeconds(1), found.plus(min(4))).forEach { now ->
            val out = step(daily, rung, Event.Fired(occ.token), now)

            assertEquals(rung, out.occurrence)
            assertEquals(found.plus(min(5)), out.occurrence!!.deadline)
            assertEquals(listOf(Effect.StartRinging(occ.token)), out.effects)
        }
    }

    @Test
    fun ringingPastDeadline_isMissed_onRecomputeOrFired() {
        val occ = ringing(daily)
        val now = ring.plus(min(6))
        val expected = listOf(Effect.StopRinging(daily.id), Effect.ClearNotices(daily.id), Effect.Missed(daily.id, "Wake", ring))

        listOf(Event.Recompute, Event.Fired(occ.token)).forEach { e ->
            val out = step(daily, occ, e, now)

            assertEquals(waiting(daily, at(monday.plusDays(1), seven), lastDone = ring), out.occurrence)
            assertEquals(expected, out.effects)
        }
    }

    @Test
    fun overdueBeyondSilence_isMissed() {
        val now = ring.plus(min(5)).plusSeconds(1)

        listOf(Event.Recompute, Event.Fired(waiting(daily).token)).forEach { e ->
            val out = step(daily, waiting(daily), e, now)

            assertEquals(waiting(daily, at(monday.plusDays(1), seven), lastDone = ring), out.occurrence)
            assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.Missed(daily.id, "Wake", ring)), out.effects)
        }

        // A snooze that ended too long ago is missed too, and a one-off is then deleted.
        val late = step(once, snoozed(once, ring), Event.Recompute, now)
        assertNull(late.alarm)
        assertEquals(listOf(Effect.ClearNotices(once.id), Effect.Missed(once.id, "Once", ring)), late.effects)
    }

    @Test
    fun skipUpcoming_weeklyAdvances_othersDelete() {
        val now = ring.minus(min(60))

        val weekly = step(daily, waiting(daily), Event.SkipUpcoming(waiting(daily).token), now)
        assertEquals(daily, weekly.alarm)
        assertEquals(waiting(daily, at(monday.plusDays(1), seven), lastDone = ring), weekly.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id)), weekly.effects)

        listOf(once, event).forEach { alarm ->
            val out = step(alarm, waiting(alarm), Event.SkipUpcoming(waiting(alarm).token), now)

            assertNull(out.alarm)
            assertNull(out.occurrence)
            assertEquals(listOf(Effect.ClearNotices(alarm.id)), out.effects)
        }
    }

    @Test
    fun notice_showsUpcoming_onlyWhileWaiting() {
        val now = ring.minus(min(120))

        val out = step(daily, waiting(daily), Event.Notice(waiting(daily).token), now)
        assertEquals(Outcome(daily, waiting(daily), listOf(Effect.Upcoming(waiting(daily).token))), out)

        val rang = step(daily, ringing(daily), Event.Notice(ringing(daily).token), ring.plusSeconds(1))
        assertEquals(Outcome(daily, ringing(daily), emptyList()), rang)
    }

    @Test
    fun staleToken_changesNothing() {
        val occ = ringing(daily)
        val now = ring.plus(min(1))
        val stale = listOf(
            occ.token.copy(revision = daily.revision - 1),
            occ.token.copy(scheduledFor = ring.minus(Duration.ofDays(1))),
            occ.token.copy(alarmId = 99),
        )
        stale.forEach { token ->
            listOf(
                Event.Fired(token), Event.Snooze(token), Event.Stop(token),
                Event.SkipUpcoming(token), Event.TimedOut(token), Event.Notice(token),
            ).forEach { e ->
                assertEquals("$e", Outcome(daily, occ, emptyList()), step(daily, occ, e, now))
            }
        }

        // No occurrence at all: also nothing.
        assertEquals(Outcome(daily, null, emptyList()), step(daily, null, Event.Stop(occ.token), now))
    }

    @Test
    fun recompute_isIdempotent() {
        val cases = listOf(
            daily to null,
            daily to waiting(daily, at(monday.plusDays(1), seven), lastDone = ring),
            daily to snoozed(daily, ring.plus(min(10))),
            daily to ringing(daily),
            once to waiting(once),
            daily.copy(enabled = false) to null,
        )
        val now = ring.plus(min(2))

        cases.forEach { (alarm, occ) ->
            val first = step(alarm, occ, Event.Recompute, now)
            val second = step(first.alarm!!, first.occurrence, Event.Recompute, now)

            assertEquals(first.alarm, second.alarm)
            assertEquals(first.occurrence, second.occurrence)
        }
    }

    @Test
    fun recompute_newAlarm_waitsForNextRing() {
        val out = step(daily, null, Event.Recompute, ring.plus(min(2)))

        assertEquals(waiting(daily, at(monday.plusDays(1), seven)), out.occurrence)
        assertEquals(emptyList<Effect>(), out.effects)
    }

    @Test
    fun recompute_notScheduled_isWaitingAgain() {
        val occ = waiting(daily).copy(phase = Phase.NOT_SCHEDULED)

        val out = step(daily, occ, Event.Recompute, ring.minus(min(60)))

        assertEquals(waiting(daily), out.occurrence)
    }

    @Test
    fun recompute_zoneChange_followsWallTime() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val occ = waiting(daily)

        val out = Lifecycle.step(daily, occ, Event.Recompute, ring.minus(Duration.ofHours(30)), tokyo, settings)

        val next = Schedule.nextRing(daily.rule, ring.minus(Duration.ofHours(30)), tokyo)!!
        assertEquals(waiting(daily, next), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id)), out.effects)
    }

    @Test
    fun editWhileRinging_stopsAndReschedules() {
        val occ = ringing(daily)
        val edited = daily.copy(rule = Rule.Weekly(LocalTime.of(8, 0), DayOfWeek.entries.toSet()), revision = 4)

        val out = step(edited, occ, Event.Recompute, ring.plus(min(1)))

        assertEquals(edited, out.alarm)
        assertEquals(waiting(edited, at(monday, LocalTime.of(8, 0))), out.occurrence)
        assertEquals(listOf(Effect.StopRinging(daily.id), Effect.ClearNotices(daily.id)), out.effects)
    }

    @Test
    fun disableWhileSnoozed_clears() {
        val occ = snoozed(daily, ring.plus(min(10)))
        val disabled = daily.copy(enabled = false, revision = 4)

        val out = step(disabled, occ, Event.Recompute, ring.plus(min(2)))

        assertEquals(disabled, out.alarm)
        assertNull(out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id)), out.effects)

        val whileRinging = step(disabled, ringing(daily), Event.Recompute, ring.plus(min(2)))
        assertNull(whileRinging.occurrence)
        assertEquals(listOf(Effect.StopRinging(daily.id), Effect.ClearNotices(daily.id)), whileRinging.effects)
    }

    @Test
    fun dropped_isNotScheduled() {
        val out = step(event.copy(dropped = true), null, Event.Recompute, ring.minus(min(60)))

        assertNull(out.occurrence)
        assertEquals(emptyList<Effect>(), out.effects)
    }

    private val chicago = ZoneId.of("America/Chicago")
    private val losAngeles = ZoneId.of("America/Los_Angeles")

    @Test
    fun zoneChangeEast_pastOneOff_isMissedAndDeleted() {
        // 07:00 Denver is 14:00Z; at 13:30Z in Chicago 07:00 local (13:00Z) has passed.
        val out = Lifecycle.step(once, waiting(once), Event.Recompute, ring.minus(min(30)), chicago, settings)

        assertNull(out.alarm)
        assertNull(out.occurrence)
        assertEquals(
            listOf(Effect.ClearNotices(once.id), Effect.Missed(once.id, "Once", at(monday, seven, chicago))),
            out.effects,
        )
    }

    @Test
    fun zoneChangeEast_withinSilence_rings() {
        val now = at(monday, LocalTime.of(7, 3), chicago)
        val out = Lifecycle.step(once, waiting(once), Event.Recompute, now, chicago, settings)

        val moved = waiting(once, at(monday, seven, chicago))
        assertEquals(moved.copy(phase = Phase.RINGING, deadline = now.plus(min(5))), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(once.id), Effect.StartRinging(moved.token)), out.effects)
    }

    @Test
    fun zoneChangeEast_pastWeekly_isMissedThenWaits() {
        val chicagoSeven = at(monday, seven, chicago)
        val out = Lifecycle.step(daily, waiting(daily), Event.Recompute, ring.minus(min(30)), chicago, settings)

        assertEquals(waiting(daily, at(monday.plusDays(1), seven, chicago), lastDone = chicagoSeven), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.Missed(daily.id, "Wake", chicagoSeven)), out.effects)
    }

    @Test
    fun zoneChangeWest_isNotMissed() {
        // In Los Angeles 07:00 Monday is still ahead, and Sunday's ring was done in Denver.
        val sunday = ring.minus(Duration.ofDays(1))
        val occ = waiting(daily, lastDone = sunday)

        val out = Lifecycle.step(daily, occ, Event.Recompute, ring.minus(min(30)), losAngeles, settings)

        assertEquals(waiting(daily, at(monday, seven, losAngeles), lastDone = sunday), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id)), out.effects)
    }

    @Test
    fun zoneChangeWest_afterTodaysRing_doesNotRingTodayAgain() {
        // Monday's ring was done at 07:00 Denver; half an hour later the phone is in Los Angeles, where 07:00 is still ahead.
        val tuesday = at(monday.plusDays(1), seven)
        val occ = waiting(daily, tuesday, lastDone = ring)

        val out = Lifecycle.step(daily, occ, Event.Recompute, ring.plus(min(30)), losAngeles, settings)

        assertEquals(waiting(daily, at(monday.plusDays(1), seven, losAngeles), lastDone = ring), out.occurrence)
    }

    @Test
    fun newOneOff_alreadyPast_isMissedNotKept() {
        val late = step(once, null, Event.Recompute, ring.plus(min(60)))
        assertNull(late.alarm)
        assertEquals(listOf(Effect.ClearNotices(once.id), Effect.Missed(once.id, "Once", ring)), late.effects)

        val now = ring.plus(min(2))
        val soon = step(once, null, Event.Recompute, now)
        assertEquals(waiting(once).copy(phase = Phase.RINGING, deadline = now.plus(min(5))), soon.occurrence)
    }

    @Test
    fun editWhileOverdueWithinSilence_rings() {
        val now = ring.plus(min(2))

        val relabelled = daily.copy(label = "Up", revision = 4)
        val out = step(relabelled, waiting(daily), Event.Recompute, now)
        assertEquals(waiting(relabelled).copy(phase = Phase.RINGING, deadline = now.plus(min(5))), out.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.StartRinging(waiting(relabelled).token)), out.effects)

        val oneMinute = LocalTime.of(7, 1)
        val retimed = daily.copy(rule = Rule.Weekly(oneMinute, DayOfWeek.entries.toSet()), revision = 4)
        val moved = step(retimed, waiting(daily), Event.Recompute, now)
        assertEquals(Phase.RINGING, moved.occurrence!!.phase)
        assertEquals(at(monday, oneMinute), moved.occurrence.scheduledFor)
    }

    @Test
    fun editNotYetDue_isNeverMissed() {
        val earlier = LocalTime.of(6, 0)
        val now = ring.minus(min(30))
        val edits = listOf(
            daily.copy(rule = Rule.Weekly(earlier, DayOfWeek.entries.toSet()), revision = 4),
            once.copy(rule = Rule.Once(LocalTime.of(8, 0), monday), revision = 2),
        )
        edits.forEach { edited ->
            val out = step(edited, waiting(edited.copy(revision = edited.revision - 1)), Event.Recompute, now)

            assertTrue("$edited", out.effects.none { it is Effect.Missed || it is Effect.StartRinging })
            assertEquals(Phase.WAITING, out.occurrence!!.phase)
        }
    }

    @Test
    fun overdueBySeveralDays_reportsOneMissed_andRingsTheLatest() {
        val thursday = monday.plusDays(3)

        // The latest ring is within the silence time: one Missed for the first, and the latest rings.
        val now = at(thursday, LocalTime.of(7, 2))
        val out = step(daily, waiting(daily), Event.Recompute, now)
        val latest = waiting(daily, at(thursday, seven), lastDone = ring)
        assertEquals(latest.copy(phase = Phase.RINGING, deadline = now.plus(min(5))), out.occurrence)
        assertEquals(
            listOf(Effect.ClearNotices(daily.id), Effect.Missed(daily.id, "Wake", ring), Effect.StartRinging(latest.token)),
            out.effects,
        )

        // All of them too late: one Missed stands for all, and the next day waits.
        val later = at(thursday, LocalTime.of(8, 0))
        val skipped = step(daily, waiting(daily), Event.Recompute, later)
        assertEquals(waiting(daily, at(thursday.plusDays(1), seven), lastDone = at(thursday, seven)), skipped.occurrence)
        assertEquals(listOf(Effect.ClearNotices(daily.id), Effect.Missed(daily.id, "Wake", ring)), skipped.effects)
    }

    @Test
    fun labelEditWhileRinging_keepsRinging() {
        val relabelled = daily.copy(label = "Up", revision = 4)
        val occ = ringing(daily)

        val out = step(relabelled, occ, Event.Recompute, ring.plus(min(1)))

        val carried = occ.copy(revision = 4)
        assertEquals(carried, out.occurrence)
        assertEquals(listOf(Effect.StartRinging(carried.token)), out.effects)
    }

    @Test
    fun labelEditWhileSnoozed_staysSnoozed() {
        val relabelled = daily.copy(label = "Up", revision = 4)
        val until = ring.plus(min(10))
        val occ = snoozed(daily, until)

        val out = step(relabelled, occ, Event.Recompute, ring.plus(min(3)))

        val carried = occ.copy(revision = 4)
        assertEquals(carried, out.occurrence)
        assertEquals(listOf(Effect.Snoozed(carried.token, until)), out.effects)
    }

    @Test
    fun firedWhileSnoozed_beforeItEnds_isIgnored() {
        val occ = snoozed(daily, ring.plus(min(10)))

        assertEquals(Outcome(daily, occ, emptyList()), step(daily, occ, Event.Fired(occ.token), ring.plus(min(3))))
    }

    @Test
    fun ringingWithoutDeadline_getsOne() {
        val occ = ringing(daily).copy(deadline = null)
        val now = ring.plus(min(1))

        val out = step(daily, occ, Event.Recompute, now)

        assertEquals(occ.copy(deadline = now.plus(min(5))), out.occurrence)
        assertEquals(listOf(Effect.StartRinging(occ.token)), out.effects)
    }

    @Test
    fun clockSetBack_doesNotRepeatDoneOccurrence() {
        val stopped = step(daily, ringing(daily), Event.Stop(ringing(daily).token), ring.plus(min(1)))
        val next = at(monday.plusDays(1), seven)

        // The wall clock is set back to before the ring that was just stopped.
        listOf(ring.minus(min(5)), ring).forEach { now ->
            val out = step(daily, stopped.occurrence, Event.Recompute, now)

            assertEquals(waiting(daily, next, lastDone = ring), out.occurrence)
            assertEquals(emptyList<Effect>(), out.effects)
        }

        // Also after an edit, which keeps the record of the done occurrence.
        val edited = daily.copy(revision = 4)
        val out = step(edited, stopped.occurrence, Event.Recompute, ring.minus(min(5)))
        assertEquals(waiting(edited, next, lastDone = ring), out.occurrence)
    }

    // A dropped event alarm stays to be explained on the agenda until its event starts, then goes.
    @Test
    fun droppedEventAlarm_isDeletedOnceItsEventStarts() {
        val dropped = event.copy(dropped = true)
        val start = (event.rule as Rule.EventOffset).event.start

        val before = step(dropped, null, Event.Recompute, start.minusSeconds(1))
        assertEquals(dropped, before.alarm)
        assertNull(before.occurrence)

        val after = step(dropped, null, Event.Recompute, start)
        assertNull(after.alarm)
    }

    @Test
    fun calendarCheck_isARecompute() {
        val occ = waiting(event)
        val now = ring.minus(min(10))
        assertEquals(step(event, occ, Event.Recompute, now), step(event, occ, Event.CalendarCheck(occ.token), now))
    }

    /** Ruling (11b): a Silence after change counts from the next ring; a ring under way keeps the deadline it began with. */
    @Test
    fun silenceAfterChanged_ringUnderWayKeepsItsDeadline() {
        val occ = ringing(daily)
        val longer = settings.copy(silenceAfter = min(25))

        val out = Lifecycle.step(daily, occ, Event.Recompute, ring.plus(min(6)), denver, longer)

        // Past the deadline it began with (5 minutes), so it ends as missed although 25 minutes have not passed.
        assertEquals(Phase.WAITING, out.occurrence!!.phase)
        assertTrue(out.effects.contains(Effect.StopRinging(daily.id)))
    }
}
