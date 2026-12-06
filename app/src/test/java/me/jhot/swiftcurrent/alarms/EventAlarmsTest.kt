package me.jhot.swiftcurrent.alarms

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.core.db.SwiftcurrentDatabase
import me.jhot.swiftcurrent.shell.FakeCalendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class EventAlarmsTest {
    private val zone = ZoneId.of("America/Denver")
    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, d, h, m, 0, 0, zone).toInstant()

    private var now: Instant = at(10, 8)
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), SwiftcurrentDatabase::class.java).build()
    private val store = RoomEventAlarmStore(db.eventAlarms())
    private val calendar = FakeCalendar()
    private val platform = FakePlatform()
    private val alarms = EventAlarms(store, calendar, platform, { now }, { zone }, { title, _ -> "label:$title" })

    @After fun close() = db.close()

    private inner class FakePlatform : AlarmPlatform {
        val calls = mutableListOf<String>()
        var launch = true
        var screen = true
        var setWorks = true
        var wake: Instant? = null
        var wakeCalls = 0

        /** What the store held at the moment of each set, to prove the state is recorded first. */
        val statesAtSet = mutableListOf<List<AlarmState>>()
        override fun canLaunch() = launch
        override fun screenOn() = screen
        override fun isHome() = launch
        override fun set(at: Instant, label: String): Boolean {
            runBlocking { statesAtSet += store.read().map { it.state } }
            calls += "set $label"
            return setWorks
        }
        override fun dismiss(label: String): Boolean { calls += "dismiss $label"; return true }
        override suspend fun settle() { calls += "settle"; delay(1) }
        override fun returnHome() { calls += "home" }
        override fun schedule(at: Instant?) { wake = at; wakeCalls++ }
    }

    private fun event(id: Long = 7, title: String = "Standup", start: Instant = at(10, 12)) =
        AgendaEvent(title, start, start.plusSeconds(1800), false, null, 0, 1, eventId = id)

    private fun row(
        state: AlarmState = AlarmState.WAITING,
        id: Long = 7,
        start: Instant = at(10, 12),
        at: Instant = start.minus(Duration.ofMinutes(60)),
        label: String = "label:Standup",
    ) = EventAlarm(0, OccurrenceKey(id, null), 1, "Standup", start, AlarmRule.BeforeStart(60), at, label, state)

    private fun seed(vararg rows: EventAlarm) = runBlocking { rows.forEach { store.save(it) } }
    private fun rows() = runBlocking { store.read() }
    private fun reconcile() = runBlocking { alarms.reconcile() }

    @Test
    fun a_row_survives_the_store() {
        val saved = row(AlarmState.REMOVE).copy(
            key = OccurrenceKey(3, 99), title = null, rule = AlarmRule.At(at(10, 11)), at = at(10, 11), reason = RemovalReason.MOVED,
        )
        val id = runBlocking { store.save(saved) }
        assertEquals(listOf(saved.copy(id = id)), rows())
        assertEquals(rows(), runBlocking { alarms.all.first() })
    }

    @Test
    fun no_rows_cancels_the_wake_and_reads_no_calendar() {
        platform.wake = at(10, 9)
        calendar.alarmRows = listOf(event())
        reconcile()
        assertEquals(null, platform.wake)
        assertEquals(1, platform.wakeCalls)
        assertEquals(0, calendar.alarmReads.get())
    }

    @Test
    fun past_rows_are_deleted() {
        seed(row(at = at(10, 8)))
        calendar.alarmRows = listOf(event())
        reconcile()
        assertEquals(emptyList<EventAlarm>(), rows())
    }

    @Test
    fun a_dropped_row_lasts_until_its_event_starts() {
        seed(row(AlarmState.DROPPED, start = at(10, 8, 30), at = at(10, 7, 30)))
        calendar.alarmRows = listOf(event(start = at(10, 8, 30)))
        reconcile()
        assertEquals(1, rows().size)
        now = at(10, 8, 30)
        reconcile()
        assertEquals(0, rows().size)
    }

    @Test
    fun a_move_into_the_past_keeps_the_row_as_dropped() {
        seed(row())
        calendar.alarmRows = listOf(event(start = at(10, 8, 30)))
        reconcile()
        assertEquals(listOf(AlarmState.DROPPED), rows().map { it.state })
        assertEquals(emptyList<String>(), platform.calls)
    }

    @Test
    fun a_failed_calendar_read_changes_nothing_but_still_hands_over() {
        seed(row(at = at(10, 9)))
        calendar.alarmRows = null
        reconcile()
        assertEquals(listOf(AlarmState.IN_CLOCK), rows().map { it.state })
        assertEquals(listOf("set label:Standup", "settle"), platform.calls)
    }

    @Test
    fun a_due_row_is_marked_in_clock_before_set_is_called() {
        seed(row(at = at(10, 10)))
        calendar.alarmRows = listOf(event(start = at(10, 11)))
        reconcile()
        assertEquals(listOf(listOf(AlarmState.IN_CLOCK)), platform.statesAtSet)
    }

    @Test
    fun a_failed_set_goes_back_to_waiting() {
        seed(row(at = at(10, 9)))
        platform.setWorks = false
        reconcile()
        assertEquals(listOf(AlarmState.WAITING), rows().map { it.state })
    }

    @Test
    fun without_permission_to_launch_rows_keep_their_state() {
        seed(row(at = at(10, 9)), row(AlarmState.REMOVE, id = 8, at = at(10, 9), label = "old"))
        platform.launch = false
        platform.screen = false
        reconcile()
        assertEquals(emptyList<String>(), platform.calls)
        assertEquals(listOf(AlarmState.WAITING, AlarmState.REMOVE), rows().map { it.state })
    }

    @Test
    fun removals_wait_for_the_screen_to_be_off() {
        seed(row(AlarmState.REMOVE, at = at(10, 9), label = "a"), row(AlarmState.REMOVE, id = 8, at = at(10, 9), label = "b"))
        reconcile()
        assertEquals(emptyList<String>(), platform.calls)
        platform.screen = false
        reconcile()
        assertEquals(listOf("dismiss a", "settle", "dismiss b", "settle", "home"), platform.calls)
        assertEquals(0, rows().size)
    }

    @Test
    fun no_handover_while_a_removal_with_the_same_label_is_pending() {
        seed(row(at = at(10, 9)), row(AlarmState.REMOVE, id = 8, at = at(10, 9)))
        reconcile()
        assertEquals(emptyList<String>(), platform.calls)
    }

    @Test
    fun a_cancelled_alarm_in_clock_is_dismissed_with_the_screen_off() {
        seed(row(AlarmState.IN_CLOCK))
        calendar.alarmRows = emptyList()
        platform.screen = false
        reconcile()
        assertEquals(listOf("dismiss label:Standup", "settle", "home"), platform.calls)
        assertEquals(0, rows().size)
    }

    @Test
    fun create_far_ahead_waits_and_schedules_two_hours_before() {
        val result = runBlocking { alarms.create(event(), AlarmRule.BeforeStart(60)) }
        assertEquals(CreateResult.SAVED, result)
        assertEquals(listOf(AlarmState.WAITING), rows().map { it.state })
        assertEquals(at(10, 9), platform.wake)
        assertEquals(emptyList<String>(), platform.calls)
    }

    @Test
    fun create_within_two_hours_sets_at_once() {
        runBlocking { alarms.create(event(start = at(10, 10)), AlarmRule.BeforeStart(60)) }
        assertEquals(listOf(AlarmState.IN_CLOCK), rows().map { it.state })
        assertEquals(listOf("set label:Standup", "settle"), platform.calls)
        assertEquals(at(10, 8, 50), platform.wake)
    }

    @Test
    fun create_in_the_past_saves_nothing() {
        val result = runBlocking { alarms.create(event(start = at(10, 8, 30)), AlarmRule.BeforeStart(60)) }
        assertEquals(CreateResult.PAST, result)
        assertEquals(0, rows().size)
    }

    @Test
    fun create_with_no_clock_app_saves_nothing_and_keeps_what_was_there() {
        seed(row())
        platform.setWorks = false
        val result = runBlocking { alarms.create(event(), AlarmRule.At(at(10, 9))) }
        assertEquals(CreateResult.NO_CLOCK, result)
        assertEquals(listOf(at(10, 11)), rows().map { it.at })
    }

    @Test
    fun create_replaces_this_occurrences_waiting_alarm() {
        seed(row())
        runBlocking { alarms.create(event(), AlarmRule.BeforeStart(30)) }
        assertEquals(listOf(at(10, 11, 30)), rows().map { it.at })
        assertEquals(emptyList<String>(), platform.calls)
    }

    @Test
    fun changing_an_alarm_in_clock_dismisses_before_setting() {
        seed(row(AlarmState.IN_CLOCK, start = at(10, 10), at = at(10, 9)))
        runBlocking { alarms.create(event(start = at(10, 10)), AlarmRule.BeforeStart(30)) }
        assertEquals(listOf("dismiss label:Standup", "settle", "set label:Standup", "settle", "home"), platform.calls)
        assertEquals(listOf(at(10, 9, 30)), rows().map { it.at })
    }

    @Test
    fun changing_an_alarm_in_clock_to_a_far_one_only_dismisses() {
        seed(row(AlarmState.IN_CLOCK, at = at(10, 9)))
        runBlocking { alarms.create(event(), AlarmRule.BeforeStart(15)) }
        assertEquals(listOf("dismiss label:Standup", "settle", "home"), platform.calls)
        assertEquals(listOf(AlarmState.WAITING), rows().map { it.state })
    }

    @Test
    fun removing_a_waiting_alarm_never_touches_clock() {
        seed(row())
        runBlocking { alarms.remove(rows().single().id) }
        assertEquals(emptyList<String>(), platform.calls)
        assertEquals(0, rows().size)
    }

    @Test
    fun removing_an_alarm_in_clock_dismisses_even_with_the_screen_on() {
        seed(row(AlarmState.IN_CLOCK))
        runBlocking { alarms.remove(rows().single().id) }
        assertEquals(listOf("dismiss label:Standup", "settle", "home"), platform.calls)
        assertEquals(0, rows().size)
    }

    @Test
    fun two_concurrent_reconciles_set_once() = runBlocking {
        store.save(row(at = at(10, 9)))
        calendar.alarmRows = listOf(event(start = at(10, 10)))
        val a = async { alarms.reconcile() }
        yield()
        val b = async { alarms.reconcile() }
        a.await()
        b.await()
        assertEquals(listOf("set label:Standup", "settle"), platform.calls)
    }

    @Test
    fun a_reconcile_that_fails_still_schedules_the_next_wake() {
        seed(row())
        calendar.alarmFailure = IllegalStateException("provider died")
        val failure = runCatching { reconcile() }.exceptionOrNull()
        assertEquals("provider died", failure?.message)
        assertEquals(at(10, 9), platform.wake)
    }

    @Test
    fun removing_an_events_alarm_takes_every_row_it_has_by_then() {
        // What a move leaves behind: the old clock alarm awaiting removal and its replacement, under new ids.
        seed(row(AlarmState.REMOVE, label = "label:old"), row(AlarmState.WAITING), row(id = 8))
        runBlocking { alarms.removeFor(OccurrenceKey(7, null)) }
        assertEquals(listOf(OccurrenceKey(8, null)), rows().map { it.key })
        assertEquals(listOf("dismiss label:old", "settle", "home"), platform.calls)
    }

    @Test
    fun the_clock_gets_time_to_finish_each_alarm_before_the_next() {
        // Google Clock ignores a second request while its handler is still up with the first.
        seed(row(label = "a"), row(id = 8, label = "b"))
        now = at(10, 9, 30)
        calendar.alarmRows = null
        reconcile()
        assertEquals(listOf("set a", "settle", "set b", "settle"), platform.calls)
    }
}
