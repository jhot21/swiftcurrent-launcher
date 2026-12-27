package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Lifecycle
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.VolumeButtons
import me.jhot.swiftcurrent.clock.api.MAX_ALARMS
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class AlarmsPresenterTest {
    private val zone = ZoneId.of("America/Denver")

    // 10:00 in Denver on Monday 2026-12-07.
    private val now = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, zone).toInstant()
    private val today = LocalDate.of(2026, 12, 7)
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ClockDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val store = RoomAlarmStore(db)
    private var reconciles = 0
    private val presenter = AlarmsPresenter(store, { reconciles++ }, { now }, { zone })

    @After
    fun close() = db.close()

    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone).toInstant()

    private fun once(h: Int, date: LocalDate = today.plusDays(1), label: String = "", enabled: Boolean = true) =
        Alarm(0, Rule.Once(LocalTime.of(h, 0), date), label, enabled = enabled)

    private fun weekly(h: Int, label: String = "", enabled: Boolean = true) =
        Alarm(0, Rule.Weekly(LocalTime.of(h, 0), setOf(MONDAY, WEDNESDAY, FRIDAY)), label, enabled = enabled)

    private val link = EventLink(OccurrenceKey(7, null), 1, "Standup", at(8, 9))

    private var legacy = 1L

    private suspend fun seed(alarm: Alarm, phase: Phase, at: Instant, deadline: Instant? = null): Long =
        store.importAlarm(legacy++, alarm, Occurrence(0, 0, at, phase, at, deadline))

    private suspend fun only() = store.readAll().single()

    // ---- the list ----

    // The list stays open past midnight: "Tomorrow" must become "Today" when the list is told the time moved on.
    @Test
    fun cards_workedOutAgainOnEachTick_soTomorrowBecomesToday() = runTest {
        var clock = now
        val presenter = AlarmsPresenter(store, { }, { clock }, { zone })
        store.save(once(7, today.plusDays(1)))
        val ticks = MutableStateFlow(0)
        val seen = mutableListOf<Day>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            presenter.cards(ticks).collect { seen += it.single().day }
        }
        waitFor { seen.isNotEmpty() }
        clock = at(8, 0, 1)
        ticks.value = 1
        waitFor { seen.size == 2 }
        job.cancel()

        assertEquals(listOf(Day.Tomorrow, Day.Today), seen)
    }

    // A weekly alarm whose pause covers its next days says when it rings again (ref 11a "Resume on Friday").
    @Test
    fun pausedWeeklyCard_saysWhenItResumes() = runTest {
        store.save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, WEDNESDAY, FRIDAY), today..today.plusDays(2)), "", true))
        // Today (Monday) 7:00 is past anyway, Wednesday is paused, so Friday.
        assertEquals(Day.Resume(today.plusDays(4)), presenter.cards.first().single().day)
    }

    @Test
    fun weeklyCard_withAPauseThatSkipsNothingYet_saysItsDays() = runTest {
        store.save(Alarm(0, Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY), today.plusDays(10)..today.plusDays(12)), "", true))
        assertEquals(Day.Weekly(setOf(MONDAY)), presenter.cards.first().single().day)
    }

    // Within the upcoming notice's two hours a card offers Dismiss, which skips that ring as the notice's button does.
    @Test
    fun upcomingCard_offersDismiss_whichSkipsThatRing() = runTest {
        val skipped = mutableListOf<Token>()
        val presenter = AlarmsPresenter(store, { }, { now }, { zone }, skipUpcoming = { skipped += it })
        val soon = seed(weekly(11), Phase.WAITING, at(7, 11))
        val later = seed(weekly(13), Phase.WAITING, at(7, 13))
        val cards = presenter.cards.first().associateBy { it.alarm.id }

        assertEquals(Token(soon, 0, at(7, 11)), cards.getValue(soon).upcoming)
        assertNull(cards.getValue(later).upcoming)
        presenter.dismiss(cards.getValue(soon))
        assertEquals(listOf(Token(soon, 0, at(7, 11))), skipped)
    }

    @Test
    fun weekStart_comesFromTheSettings() = runTest {
        assertEquals(java.time.DayOfWeek.SUNDAY, presenter.weekStart.first())
        store.saveSettings(Settings(weekStart = MONDAY))
        assertEquals(MONDAY, presenter.weekStart.first())
    }

    private suspend fun waitFor(condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Thread.sleep(10) }
        }
        error("timed out")
    }

    @Test
    fun card_saysTheDaysOrTheDate_andHasTimeNameAndSwitch() = runTest {
        store.save(weekly(7, "Gym"))
        store.save(once(23, today, "Late"))
        store.save(once(6, today.plusDays(1), "Early"))
        store.save(once(9, today.plusDays(8), "Trip"))
        store.save(once(9, today.minusDays(2), "Old", enabled = false))

        val cards = presenter.cards.first().associateBy { it.alarm.label }

        assertEquals(Day.Weekly(setOf(MONDAY, WEDNESDAY, FRIDAY)), cards.getValue("Gym").day)
        assertEquals(LocalTime.of(7, 0), cards.getValue("Gym").time)
        assertTrue(cards.getValue("Gym").on)
        assertEquals(Day.Today, cards.getValue("Late").day)
        assertEquals(Day.Tomorrow, cards.getValue("Early").day)
        assertEquals(Day.On(today.plusDays(8)), cards.getValue("Trip").day)
        assertEquals(Day.NotScheduled, cards.getValue("Old").day)
        assertFalse(cards.getValue("Old").on)
    }

    @Test
    fun cards_sortByNextRing_andOffOnesSinkToTheBottomByTimeOfDay() = runTest {
        store.save(once(9, today.plusDays(1), "Tomorrow 9"))
        store.save(once(23, today, "Tonight"))
        store.save(weekly(7, "Gym"))
        store.save(once(5, today, "Off early", enabled = false))
        store.save(once(8, today, "Off late", enabled = false))
        store.save(once(11, today, "Today 11"))

        val labels = presenter.cards.first().map { it.alarm.label }

        // Now is 10:00 on Dec 7, a Monday: Gym rings 7:00 on Wednesday.
        assertEquals(listOf("Today 11", "Tonight", "Tomorrow 9", "Gym", "Off early", "Off late"), labels)
    }

    @Test
    fun eventCard_saysTheTitleAndMinutesBefore() = runTest {
        store.save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        val card = presenter.cards.first().single()
        assertEquals(Day.Event("Standup", 10, Day.Tomorrow), card.day)
        assertEquals(LocalTime.of(8, 50), card.time)
    }

    @Test
    fun eventCard_withAPickedTime_saysTheTitleAndThatTime() = runTest {
        store.save(Alarm(0, Rule.EventFixed(at(8, 7, 15), link), "Standup", enabled = true))
        val card = presenter.cards.first().single()
        assertEquals(Day.EventAt("Standup", Day.Tomorrow), card.day)
        assertEquals(LocalTime.of(7, 15), card.time)
    }

    @Test
    fun snoozedCard_saysUntilWhen() = runTest {
        seed(once(9, today), Phase.SNOOZED, now.plus(Duration.ofMinutes(5)))
        assertEquals(now.plus(Duration.ofMinutes(5)), presenter.cards.first().single().snoozedUntil)
    }

    // The silence deadline is only the ring's backstop; showing it as "the next alarm" is wrong.
    @Test
    fun nextAlarm_whileOneRings_isTheNextRealRing_notTheSilenceDeadline() = runTest {
        seed(weekly(10), Phase.RINGING, now, deadline = now.plus(Duration.ofMinutes(5)))
        // Wednesday 10:00, the weekly alarm's next day.
        assertEquals(at(9, 10), presenter.nextAlarm())
    }

    @Test
    fun nextAlarm_isTheSoonestRing_orASnooze() = runTest {
        store.save(once(23, today))
        seed(once(9, today), Phase.SNOOZED, now.plus(Duration.ofMinutes(5)))
        assertEquals(now.plus(Duration.ofMinutes(5)), presenter.nextAlarm())
    }

    // ---- the switch ----

    @Test
    fun toggle_savesAndCallsReconcile() = runTest {
        val id = store.save(weekly(7))
        assertEquals(ToggleResult.Done, presenter.toggle(id, on = false))

        assertFalse(only().first.enabled)
        assertEquals(1, reconciles)
    }

    // Ruling R4: re-enabling a one-off that is past must not hand the engine a past date, which it reports as Missed.
    @Test
    fun toggle_onAPastOneOff_movesItToTheNextSuchTime() = runTest {
        val id = store.save(once(7, today.minusDays(3), enabled = false))
        presenter.toggle(id, on = true)

        val saved = only().first
        assertTrue(saved.enabled)
        assertEquals(Rule.Once(LocalTime.of(7, 0), today.plusDays(1)), saved.rule)
    }

    @Test
    fun toggle_onADatedAlarmStillAhead_keepsItsDate() = runTest {
        val id = store.save(once(7, today.plusDays(9), enabled = false))
        presenter.toggle(id, on = true)
        assertEquals(Rule.Once(LocalTime.of(7, 0), today.plusDays(9)), only().first.rule)
    }

    // The engine stops a ring for an alarm switched off; the switch only writes the alarm, never the occurrence.
    @Test
    fun toggle_offWhileRinging_leavesTheOccurrenceToTheEngine() = runTest {
        val id = seed(weekly(10), Phase.RINGING, now)
        presenter.toggle(id, on = false)

        val (alarm, occ) = only()
        assertFalse(alarm.enabled)
        assertEquals(1, alarm.revision)
        assertEquals(Phase.RINGING, occ?.phase)
    }

    @Test
    fun toggle_ofAnAlarmDeletedMeanwhile_addsNothing() = runTest {
        val id = store.save(weekly(7))
        store.delete(id)
        assertEquals(ToggleResult.Gone, presenter.toggle(id, on = true))
        assertEquals(0, store.readAll().size)
    }

    // The alarm process wrote in between: the switch reads again rather than overwriting its change.
    @Test
    fun toggle_racingTheAlarmProcess_triesAgainOnTheNewState() = runTest {
        val id = store.save(weekly(7))
        var raced = false
        val racing = object : AlarmStore by store {
            override suspend fun replace(id: Long, expected: Pair<Int, Occurrence?>, alarm: Alarm): Boolean {
                if (!raced) {
                    raced = true
                    store.apply(id, expected, me.jhot.swiftcurrent.clock.Outcome(alarm.copy(enabled = true), Occurrence(id, expected.first, at(9, 7), Phase.WAITING, at(9, 7)), emptyList()))
                }
                return store.replace(id, expected, alarm)
            }
        }
        val presenter = AlarmsPresenter(racing, { reconciles++ }, { now }, { zone })
        assertEquals(ToggleResult.Done, presenter.toggle(id, on = false))

        val (alarm, occ) = only()
        assertFalse(alarm.enabled)
        assertEquals(at(9, 7), occ?.scheduledFor)
    }

    @Test
    fun toggle_onAnEventAlarmWhoseTimeHasPassed_isRefused() = runTest {
        val id = store.save(Alarm(0, Rule.EventFixed(now.minusSeconds(60), link), "Standup", enabled = false))
        assertEquals(ToggleResult.CannotRing, presenter.toggle(id, on = true))
        assertFalse(only().first.enabled)
    }

    // ---- the editor ----

    @Test
    fun newAlarm_fromThePicker_isAnEnabledOneOffWithClocksDefaults() = runTest {
        val result = presenter.create(LocalTime.of(7, 30))

        val saved = only().first
        assertEquals(Rule.Once(LocalTime.of(7, 30), today.plusDays(1)), saved.rule)
        assertTrue(saved.enabled)
        assertTrue(saved.vibrate)
        assertNull(saved.ringtone)
        assertEquals("", saved.label)
        assertEquals(SaveResult.Saved(saved.id, at(8, 7, 30)), result)
        assertEquals(1, reconciles)
    }

    @Test
    fun create_beyondTheCap_isRefused() = runTest {
        repeat(MAX_ALARMS) { store.save(weekly(7, "a$it")) }
        assertEquals(SaveResult.TooMany, presenter.create(LocalTime.of(7, 30)))
        assertEquals(SaveResult.TooMany, presenter.save(AlarmDraft(time = LocalTime.of(8, 0))))
        assertEquals(MAX_ALARMS, store.readAll().size)
    }

    @Test
    fun save_writesTheDraftAndReconciles() = runTest {
        val id = store.save(weekly(7, "Gym", enabled = false))
        val draft = presenter.draftFor(id)!!.copy(time = LocalTime.of(6, 15), label = "Run", vibrate = false)
        val result = presenter.save(draft)

        val saved = only().first
        assertEquals(Rule.Weekly(LocalTime.of(6, 15), setOf(MONDAY, WEDNESDAY, FRIDAY)), saved.rule)
        assertEquals("Run", saved.label)
        assertFalse(saved.vibrate)
        assertTrue(saved.enabled)
        assertEquals(SaveResult.Saved(id, at(9, 6, 15)), result)
        assertEquals(1, reconciles)
    }

    @Test
    fun delete_removesTheAlarmAndReconciles() = runTest {
        val id = store.save(weekly(7))
        presenter.delete(id)
        assertEquals(0, store.readAll().size)
        assertEquals(1, reconciles)
    }

    @Test
    fun save_pastDate_isRefused() = runTest {
        val draft = AlarmDraft(time = LocalTime.of(9, 0), date = today)
        assertEquals(SaveResult.PastDate, presenter.save(draft))
        assertEquals(0, store.readAll().size)
    }

    @Test
    fun scheduleDate_inThePast_isRefused() {
        val draft = AlarmDraft(time = LocalTime.of(9, 0), days = setOf(MONDAY))
        assertNull(presenter.scheduleDate(draft, today.minusDays(1)))
        val dated = presenter.scheduleDate(draft, today.plusDays(2))!!
        assertEquals(today.plusDays(2), dated.date)
        // A date is one ring: the days go.
        assertEquals(emptySet<java.time.DayOfWeek>(), dated.days)
    }

    @Test
    fun clearingAllDays_makesAOneOff() = runTest {
        val id = store.save(weekly(7).copy(rule = Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY), today.plusDays(1)..today.plusDays(3))))
        var draft = presenter.draftFor(id)!!
        draft = draft.withDay(MONDAY, on = false)
        assertNull(draft.pause)
        presenter.save(draft)

        assertEquals(Rule.Once(LocalTime.of(7, 0), today.plusDays(1)), only().first.rule)
    }

    @Test
    fun pause_endBeforeStart_isRefused() {
        val draft = AlarmDraft(time = LocalTime.of(7, 0), days = setOf(MONDAY))
        assertNull(presenter.pause(draft, today.plusDays(3), today.plusDays(1)))
        assertNull(presenter.pause(AlarmDraft(time = LocalTime.of(7, 0)), today, today.plusDays(1)))
        assertEquals(today..today.plusDays(1), presenter.pause(draft, today, today.plusDays(1))?.pause)
    }

    // A one-off seen in the editor is re-derived from its time, so a changed time is never a "past date" and switches
    // it on; saved unchanged, a switched-off past one-off stays as it was.
    @Test
    fun draft_ofAPastOneOff_savesAtTheNextSuchTime() = runTest {
        val id = store.save(once(7, today.minusDays(3), enabled = false))
        val draft = presenter.draftFor(id)!!
        assertNull(draft.date)
        assertTrue(presenter.save(draft.copy(label = "x")) is SaveResult.Saved)
        assertEquals(Rule.Once(LocalTime.of(7, 0), today.minusDays(3)), only().first.rule)
        assertFalse(only().first.enabled)

        assertTrue(presenter.save(presenter.draftFor(id)!!.copy(time = LocalTime.of(7, 30))) is SaveResult.Saved)
        assertEquals(Rule.Once(LocalTime.of(7, 30), today.plusDays(1)), only().first.rule)
        assertTrue(only().first.enabled)
    }

    /** What the engine makes of the stored alarm now: the edited-revision path a save leads to. */
    private suspend fun engineAfterSave() = only().let { (alarm, occ) -> Lifecycle.step(alarm, occ, Event.Recompute, now, zone, Settings()) }

    // Review C1: a name change must not re-date a snoozed one-off, which would end the snooze.
    @Test
    fun save_nameOnly_ofASnoozedOneOff_keepsTheSnooze() = runTest {
        // It rang at 9:00 and was snoozed until 10:05.
        val id = store.importAlarm(legacy++, once(9, today, "Gym"), Occurrence(0, 0, at(7, 9), Phase.SNOOZED, now.plus(Duration.ofMinutes(5))))
        presenter.save(presenter.draftFor(id)!!.copy(label = "Run"))

        assertEquals(Rule.Once(LocalTime.of(9, 0), today), only().first.rule)
        val out = engineAfterSave()
        assertEquals(Phase.SNOOZED, out.occurrence?.phase)
        assertEquals("Run", out.alarm?.label)
    }

    @Test
    fun save_nameOnly_ofARingingOneOff_keepsItRinging() = runTest {
        val id = seed(once(10, today, "Gym"), Phase.RINGING, now, deadline = now.plus(Duration.ofMinutes(5)))
        presenter.save(presenter.draftFor(id)!!.copy(label = "Run"))

        val out = engineAfterSave()
        assertEquals(Phase.RINGING, out.occurrence?.phase)
        assertTrue(out.effects.none { it is Effect.StopRinging })
    }

    // Review I2: the calendar moved the event while the editor was open; a name change must not move it back.
    @Test
    fun save_ofAnEventAlarm_keepsACalendarFollowMadeMeanwhile() = runTest {
        val id = store.save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        val draft = presenter.draftFor(id)!!
        val moved = Rule.EventOffset(10, link.copy(start = at(8, 11)))
        store.replace(id, store.alarm(id)!!.revision to null, store.alarm(id)!!.copy(rule = moved))

        presenter.save(draft.copy(label = "Daily"))

        assertEquals(moved, only().first.rule)
        assertEquals("Daily", only().first.label)
    }

    // Review I3: Save switches nothing on unless the time, days or date changed.
    @Test
    fun save_nameOnly_ofASwitchedOffAlarm_leavesItOff() = runTest {
        val id = store.save(weekly(5, "Gym", enabled = false))
        presenter.save(presenter.draftFor(id)!!.copy(label = "Run"))
        assertEquals("Run", only().first.label)
        assertFalse(only().first.enabled)
    }

    @Test
    fun save_ofAnEventAlarmThatCanNoLongerRing_leavesItOff() = runTest {
        val id = store.save(Alarm(0, Rule.EventFixed(now.minusSeconds(60), link), "Standup", enabled = false))
        presenter.save(presenter.draftFor(id)!!.copy(label = "Daily"))
        assertFalse(only().first.enabled)
    }

    // Review M6: the alarm process kept writing; the owner's edits are not lost as if the alarm were gone.
    @Test
    fun saveAndToggle_alwaysRacing_areBusy_notGone() = runTest {
        val id = store.save(weekly(7))
        val busy = object : AlarmStore by store {
            override suspend fun replace(id: Long, expected: Pair<Int, Occurrence?>, alarm: Alarm) = false
        }
        val presenter = AlarmsPresenter(busy, { reconciles++ }, { now }, { zone })
        assertEquals(SaveResult.Busy, presenter.save(presenter.draftFor(id)!!.copy(label = "x")))
        assertEquals(ToggleResult.Busy, presenter.toggle(id, on = false))
    }

    @Test
    fun toggleOff_ofAnAlarmGone_isGone_notCannotRing() = runTest {
        val id = store.save(weekly(7))
        store.delete(id)
        assertEquals(ToggleResult.Gone, presenter.toggle(id, on = false))
    }

    // Review M7.
    @Test
    fun pause_startingInThePast_isRefused_todayIsFine() {
        val draft = AlarmDraft(time = LocalTime.of(7, 0), days = setOf(MONDAY))
        assertNull(presenter.pause(draft, today.minusDays(1), today.plusDays(1)))
        assertEquals(today..today, presenter.pause(draft, today, today)?.pause)
    }

    // A pause already under way started in the past: moving only its end must not be refused for that start.
    @Test
    fun pause_inProgress_canHaveOnlyItsEndMoved() {
        val draft = AlarmDraft(time = LocalTime.of(7, 0), days = setOf(MONDAY), pause = today.minusDays(2)..today.plusDays(1))
        assertEquals(today.minusDays(2)..today.plusDays(5), presenter.pause(draft, today.minusDays(2), today.plusDays(5))?.pause)
        // Another start in the past is still refused, and so is an end already past.
        assertNull(presenter.pause(draft, today.minusDays(3), today.plusDays(5)))
        assertNull(presenter.pause(draft, today.minusDays(2), today.minusDays(1)))
    }

    // ---- delete and Undo ----

    @Test
    fun undo_ofADeletedAlarm_addsItBackAsItWas() = runTest {
        val id = store.save(weekly(7, "Gym").copy(vibrate = false, ringtone = "content://x"))
        val deleted = presenter.delete(id)!!
        assertEquals(0, store.readAll().size)

        assertTrue(presenter.restore(deleted))
        val back = only().first
        assertEquals(Rule.Weekly(LocalTime.of(7, 0), setOf(MONDAY, WEDNESDAY, FRIDAY)), back.rule)
        assertEquals("Gym", back.label)
        assertTrue(back.enabled)
        assertFalse(back.vibrate)
        assertEquals("content://x", back.ringtone)
        assertEquals(2, reconciles)
    }

    private suspend fun engineNow(at: Instant = now.plusSeconds(30)) =
        only().let { (alarm, occ) -> Lifecycle.step(alarm, occ, Event.Recompute, at, zone, Settings()) }

    // A one-off is due within the silence time: added back plainly, the engine would ring it again.
    @Test
    fun undo_ofAOneOffDeletedWhileRinging_neverRingsItAgain() = runTest {
        val id = seed(Alarm(0, Rule.Once(LocalTime.of(10, 0), today), "", true), Phase.RINGING, now, now.plusSeconds(300))
        presenter.restore(presenter.delete(id)!!)

        val out = engineNow()
        assertTrue(out.effects.none { it is Effect.StartRinging || it is Effect.Missed })
        // It stays, switched off, as Clock leaves a one-off that has rung.
        assertFalse(out.alarm!!.enabled)
        assertNull(out.occurrence)
    }

    @Test
    fun undo_ofAWeeklyDeletedWhileRinging_waitsForItsNextDay() = runTest {
        val id = seed(weekly(10), Phase.RINGING, now, now.plusSeconds(300))
        presenter.restore(presenter.delete(id)!!)

        val out = engineNow()
        assertTrue(out.effects.none { it is Effect.StartRinging || it is Effect.Missed })
        assertEquals(at(9, 10), out.occurrence?.ringsAt)
    }

    @Test
    fun undo_ofASnoozedWeekly_doesNotRingTheSnoozeAgain() = runTest {
        val id = store.importAlarm(legacy++, weekly(10), Occurrence(0, 0, now, Phase.SNOOZED, now.plusSeconds(60)))
        presenter.restore(presenter.delete(id)!!)

        val out = engineNow(now.plusSeconds(120))
        assertTrue(out.effects.none { it is Effect.StartRinging || it is Effect.Missed })
        assertEquals(at(9, 10), out.occurrence?.ringsAt)
    }

    // Review 10b: renaming an alarm whose upcoming ring was dismissed keeps that ring dismissed, so "Alarm set for"
    // must name the next one (Wed 11:00), not the dismissed Monday 11:00 the rule alone would give.
    @Test
    fun save_ofANameOnly_reportsTheNextRingAfterADismissedOne() = runTest {
        val id = store.importAlarm(legacy++, weekly(11), Occurrence(0, 0, at(9, 11), Phase.WAITING, at(9, 11), lastDone = at(7, 11)))
        val draft = presenter.draftFor(id)!!.copy(label = "Gym")

        val result = presenter.save(draft) as SaveResult.Saved

        assertEquals(at(9, 11), result.ringsAt)
    }

    // Its upcoming ring was dismissed (Mon 11:00 done, Wed 11:00 next): Undo must not bring Monday's ring back.
    @Test
    fun undo_keepsADismissedUpcomingRingDismissed() = runTest {
        val id = store.importAlarm(legacy++, weekly(11), Occurrence(0, 0, at(9, 11), Phase.WAITING, at(9, 11), lastDone = at(7, 11)))
        presenter.restore(presenter.delete(id)!!)

        assertEquals(at(9, 11), engineNow().occurrence?.ringsAt)
    }

    // If the alarm process writes the new row first, the alarm is left off rather than risking a ring already done.
    @Test
    fun undo_racingTheAlarmProcess_leavesItOff() = runTest {
        val id = seed(weekly(10), Phase.RINGING, now, now.plusSeconds(300))
        val racing = object : AlarmStore by store {
            override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: me.jhot.swiftcurrent.clock.Outcome) = false
        }
        val presenter = AlarmsPresenter(racing, { }, { now }, { zone })
        presenter.restore(presenter.delete(id)!!)

        val out = engineNow()
        assertTrue(out.effects.none { it is Effect.StartRinging })
        assertFalse(only().first.enabled)
    }

    @Test
    fun undo_ofASwitchedOffAlarm_leavesItOff() = runTest {
        val id = store.save(weekly(7, enabled = false))
        presenter.restore(presenter.delete(id)!!)
        assertFalse(only().first.enabled)
    }

    @Test
    fun delete_ofAnAlarmAlreadyGone_hasNothingToUndo() = runTest {
        val id = store.save(weekly(7))
        store.delete(id)
        assertNull(presenter.delete(id))
    }

    // ---- "Alarm set for ... from now." ----

    @Test
    fun alarmSetText_matchesClocksWording() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        fun text(d: Long, h: Long, m: Long, s: Long = 0) =
            alarmSetText(res, now, now.plus(Duration.ofDays(d).plusHours(h).plusMinutes(m).plusSeconds(s)))
        assertEquals("Alarm set for 5 hours and 21 minutes from now.", text(0, 5, 21))
        assertEquals("Alarm set for 5 days, 5 hours, and 19 minutes from now.", text(5, 5, 19))
        assertEquals("Alarm set for 1 day, 5 hours, and 18 minutes from now.", text(1, 5, 18))
        assertEquals("Alarm set for 23 hours and 48 minutes from now.", text(0, 23, 48))
        assertEquals("Alarm set for 4 minutes from now.", text(0, 0, 4))
        // Part of a minute counts as a whole one, so it never says less than is left.
        assertEquals("Alarm set for 4 minutes from now.", text(0, 0, 3, 10))
        assertEquals("Alarm set for 1 hour from now.", text(0, 1, 0))
        assertEquals("Alarm set for 2 days from now.", text(2, 0, 0))
        assertEquals("Alarm set for 1 day and 1 minute from now.", text(1, 0, 1))
        assertEquals("Alarm set for less than 1 minute from now.", text(0, 0, 0, 0))
    }

    // ---- days ----

    @Test
    fun daysText_runsOfThreeOrMoreAreARange_inTheWeekStartedBySettings() {
        val us = java.util.Locale.US
        val sun = java.time.DayOfWeek.SUNDAY
        val sat = java.time.DayOfWeek.SATURDAY
        val weekdays = setOf(MONDAY, java.time.DayOfWeek.TUESDAY, WEDNESDAY, java.time.DayOfWeek.THURSDAY, FRIDAY)
        assertEquals("Mon-Fri", daysText(weekdays, sun, us))
        assertEquals("Sun Sat", daysText(setOf(sun, sat), sun, us))
        assertEquals("Sat Sun", daysText(setOf(sun, sat), MONDAY, us))
        assertEquals("Mon Wed Fri", daysText(setOf(MONDAY, WEDNESDAY, FRIDAY), sun, us))
        assertEquals("Sun-Fri", daysText(weekdays + sun, sun, us))
        assertEquals("Mon Tue", daysText(setOf(MONDAY, java.time.DayOfWeek.TUESDAY), sun, us))
    }

    // Editing a ringing alarm never takes over its occurrence: the engine decides (Lifecycle.edited) whether it carries on.
    @Test
    fun save_ofARingingAlarm_leavesItsOccurrence() = runTest {
        val id = seed(weekly(10, "Gym"), Phase.RINGING, now)
        presenter.save(presenter.draftFor(id)!!.copy(label = "Run"))

        val (alarm, occ) = only()
        assertEquals("Run", alarm.label)
        assertEquals(Phase.RINGING, occ?.phase)
        assertEquals(0, occ?.revision)
    }

    @Test
    fun save_ofAnEventAlarm_keepsItsRule() = runTest {
        val rule = Rule.EventOffset(10, link)
        val id = store.save(Alarm(0, rule, "Standup", enabled = true))
        presenter.save(presenter.draftFor(id)!!.copy(label = "Daily", vibrate = false))

        val saved = only().first
        assertEquals(rule, saved.rule)
        assertEquals("Daily", saved.label)
    }

    // #117: a one-off that rings and is dismissed while its editor is open is deleted; the owner's Save wins.
    @Test
    fun save_ofAOneOffDismissedMeanwhile_addsItBackWithTheEdit() = runTest {
        val id = store.save(once(11, today, label = "Tea"))
        val draft = presenter.draftFor(id)!!
        store.delete(id)

        val result = presenter.save(draft.withDay(WEDNESDAY, on = true))

        val saved = only().first
        assertEquals(SaveResult.Saved(saved.id, at(9, 11)), result)
        assertEquals(Rule.Weekly(LocalTime.of(11, 0), setOf(WEDNESDAY)), saved.rule)
        assertEquals("Tea", saved.label)
        assertTrue(saved.enabled)
        assertEquals(1, reconciles)
    }

    // An event alarm goes when its event is cancelled: Save must not bring it back.
    @Test
    fun save_ofAnEventAlarmDeletedMeanwhile_isGone() = runTest {
        val id = store.save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        val draft = presenter.draftFor(id)!!
        store.delete(id)
        assertEquals(SaveResult.Gone, presenter.save(draft))
        assertEquals(0, store.readAll().size)
    }

    @Test
    fun settings_defaultsUntilSaved_thenRoundTrip_withoutSettingAlarmsAgain() = runTest {
        // The Global Constraint defaults.
        assertEquals(
            Settings(Duration.ofMinutes(5), Duration.ofMinutes(10), Duration.ofSeconds(30), VolumeButtons.CONTROL, java.time.DayOfWeek.SUNDAY),
            presenter.settings.first(),
        )
        presenter.changeSettings { it.copy(silenceAfter = Duration.ofMinutes(20)) }
        presenter.changeSettings { it.copy(weekStart = java.time.DayOfWeek.MONDAY, volumeButtons = VolumeButtons.NOTHING) }
        assertEquals(
            Settings(Duration.ofMinutes(20), Duration.ofMinutes(10), Duration.ofSeconds(30), VolumeButtons.NOTHING, java.time.DayOfWeek.MONDAY),
            presenter.settings.first(),
        )
        assertEquals(java.time.DayOfWeek.MONDAY, presenter.weekStart.first())
        assertEquals(0, reconciles)
    }

    /** Two changes at once, each reading before the other wrote: both fields are kept, neither write is lost. */
    @Test
    fun changeSettings_concurrentChanges_keepBoth() = runTest {
        // A slow read, so without the lock the second change reads before the first one writes.
        val slow = object : AlarmStore by store {
            override val settings = kotlinx.coroutines.flow.flow {
                kotlinx.coroutines.delay(10)
                emitAll(store.settings)
            }
        }
        val subject = AlarmsPresenter(slow, { reconciles++ }, { now }, { zone })
        val a = launch { subject.changeSettings { it.copy(silenceAfter = Duration.ofMinutes(20)) } }
        val b = launch { subject.changeSettings { it.copy(snooze = Duration.ofMinutes(3)) } }
        a.join()
        b.join()
        val saved = store.settings.first()
        assertEquals(Duration.ofMinutes(20), saved.silenceAfter)
        assertEquals(Duration.ofMinutes(3), saved.snooze)
    }

    @Test
    fun anyEnabled() = runTest {
        assertFalse(presenter.anyEnabled())
        store.save(once(7, enabled = false))
        assertFalse(presenter.anyEnabled())
        store.save(once(8))
        assertTrue(presenter.anyEnabled())
    }
}
