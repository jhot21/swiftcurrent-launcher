package me.jhot.swiftcurrent.clock.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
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

    @Test
    fun cards_areSortedByNextRing_disabledLast() = runTest {
        val off = store.save(weekly(6, "off", enabled = false))
        val later = store.save(once(9, today.plusDays(3), "later"))
        val sooner = store.save(once(23, today, "sooner"))
        val weekly = store.save(weekly(7, "weekly"))

        val ids = presenter.cards.first().map { it.alarm.id }

        // Tonight 23:00, Wednesday 7:00, Thursday 9:00, then the switched-off one.
        assertEquals(listOf(sooner, weekly, later, off), ids)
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
    fun eventCard_saysTheTitleAndMinutesBefore() = runTest {
        store.save(Alarm(0, Rule.EventOffset(10, link), "Standup", enabled = true))
        val card = presenter.cards.first().single()
        assertEquals(Day.Event("Standup", 10), card.day)
        assertEquals(LocalTime.of(8, 50), card.time)
    }

    @Test
    fun eventCard_withAPickedTime_saysTheTitleAndThatTime() = runTest {
        store.save(Alarm(0, Rule.EventFixed(at(8, 7, 15), link), "Standup", enabled = true))
        val card = presenter.cards.first().single()
        assertEquals(Day.EventAt("Standup"), card.day)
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

    @Test
    fun save_ofAnAlarmDeletedMeanwhile_isGone() = runTest {
        val id = store.save(weekly(7))
        val draft = presenter.draftFor(id)!!
        store.delete(id)
        assertEquals(SaveResult.Gone, presenter.save(draft))
        assertEquals(0, store.readAll().size)
    }
}
