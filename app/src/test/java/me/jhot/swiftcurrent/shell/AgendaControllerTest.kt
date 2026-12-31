package me.jhot.swiftcurrent.shell

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.core.LauncherData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AgendaControllerTest {
    private val fake = FakeDependencies(LauncherData(), emptyList()).apply { nowMillis = 1_000L }

    private fun controller(deps: LauncherDependencies = fake) = AgendaController(deps, Dispatchers.Unconfined)

    private fun event(title: String, calendar: Long = 1, start: Instant = Instant.ofEpochMilli(60_000)) =
        AgendaEvent(title, start, start.plusSeconds(3600), false, null, 0, calendar, eventId = calendar)

    // Far enough past the hand-over lead that creating it only stores it.
    private val later = event("Later", start = Instant.parse("2026-12-12T18:00:00Z"))

    /** The fake with a hook run on every calendar permission read. */
    private fun hooked(hook: () -> Unit) = object : LauncherDependencies by fake {
        override val permissions = object : Permissions by fake.permissions {
            override fun calendarGranted(): Boolean {
                hook()
                return fake.permissions.calendarGranted()
            }
        }
    }

    @Test
    fun before_any_refresh_contacts_are_assumed_and_the_calendar_is_not() {
        val state = controller().state.value
        assertTrue(state.contactsGranted)
        assertFalse(state.calendarGranted)
        assertEquals(emptyList<AgendaEvent>(), state.events)
        assertEquals(Instant.ofEpochMilli(1_000), state.now)
        assertEquals(ZoneId.of("UTC"), state.zone)
    }

    @Test
    fun a_refresh_reads_permissions_events_and_the_time() = runBlocking {
        val agenda = controller()
        fake.contactsGranted = false
        fake.fakeCalendar.events = listOf(event("Standup"))
        fake.nowMillis = 2_000
        agenda.refreshOnTicks(null)
        val state = agenda.state.value
        assertFalse(state.contactsGranted)
        assertTrue(state.calendarGranted)
        assertEquals(listOf("Standup"), state.events.map { it.title })
        assertEquals(Instant.ofEpochMilli(2_000), state.now)
    }

    @Test
    fun without_calendar_access_there_are_no_events() = runBlocking {
        val agenda = controller()
        fake.fakeCalendar.events = listOf(event("Standup"))
        agenda.refreshOnTicks(null)
        fake.calendarGranted = false
        agenda.refreshOnTicks(null)
        assertFalse(agenda.state.value.calendarGranted)
        assertEquals(emptyList<AgendaEvent>(), agenda.state.value.events)
    }

    @Test
    fun a_read_that_throws_leaves_the_state_as_it_was() = runBlocking {
        var fail = false
        val agenda = controller(hooked { if (fail) error("binder died") })
        fake.fakeCalendar.events = listOf(event("Standup"))
        agenda.refreshOnTicks(null)
        val before = agenda.state.value
        fail = true
        fake.nowMillis = 5_000
        fake.contactsGranted = false
        agenda.refreshOnTicks(null)
        assertEquals(before, agenda.state.value)
    }

    @Test
    fun cancellation_is_not_swallowed() = runBlocking {
        val agenda = controller(hooked { throw CancellationException("stopped") })
        val thrown = try {
            agenda.refreshOnTicks(null)
            null
        } catch (e: CancellationException) {
            e
        }
        assertEquals("stopped", thrown?.message)
    }

    @Test
    fun only_the_chosen_calendars_are_read() = runBlocking {
        val agenda = controller()
        fake.fakeCalendar.events = listOf(event("One", 1), event("Two", 2))
        agenda.refreshOnTicks(setOf(2L))
        assertEquals(listOf("Two"), agenda.state.value.events.map { it.title })
    }

    @Test
    fun fourteen_days_are_read() = runBlocking {
        var asked = 0
        val recording = object : CalendarRepository by fake.fakeCalendar {
            override fun load(now: Instant, days: Int, enabled: Set<Long>?) =
                fake.fakeCalendar.load(now, days, enabled).also { asked = days }
        }
        controller(object : LauncherDependencies by fake {
            override val calendar: CalendarRepository = recording
        }).refreshOnTicks(null)
        assertEquals(14, asked)
    }

    @Test
    fun each_tick_refreshes() = runBlocking {
        val ticks = MutableSharedFlow<Long>()
        fake.minutes = ticks
        val agenda = controller()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { agenda.refreshOnTicks(null) }
        fake.nowMillis = 7_000
        ticks.emit(7_000)
        withTimeout(5_000) { agenda.state.first { it.now == Instant.ofEpochMilli(7_000) } }
        job.cancelAndJoin()
    }

    @Test
    fun restarting_keeps_the_events_until_the_next_tick() = runBlocking {
        val agenda = controller()
        fake.fakeCalendar.events = listOf(event("Standup"))
        agenda.refreshOnTicks(null)
        fake.minutes = emptyFlow()
        agenda.refreshOnTicks(setOf(9L))
        assertEquals(listOf("Standup"), agenda.state.value.events.map { it.title })
    }

    @Test
    fun stored_alarms_are_followed() = runBlocking {
        val agenda = controller()
        val job = launch(Dispatchers.IO) { agenda.followAlarms() }
        fake.eventAlarms.save(later, EventTiming.BeforeStart(10))
        withTimeout(5_000) { agenda.state.first { it.storedAlarms.isNotEmpty() } }
        job.cancelAndJoin()
    }

    @Test
    fun a_refresh_does_not_overwrite_alarms_that_arrived_during_it() = runBlocking {
        lateinit var agenda: AgendaController
        agenda = controller(
            hooked {
                runBlocking {
                    fake.eventAlarms.save(later, EventTiming.BeforeStart(10))
                    withTimeout(5_000) { agenda.state.first { it.storedAlarms.isNotEmpty() } }
                }
            },
        )
        val job = launch(Dispatchers.IO) { agenda.followAlarms() }
        agenda.refreshOnTicks(null)
        assertEquals(1, agenda.state.value.storedAlarms.size)
        job.cancelAndJoin()
    }

    @Test
    fun a_rung_alarm_is_left_out_and_a_switched_off_or_dropped_one_still_to_come_kept() {
        fun alarm(id: Long, atMs: Long, startMs: Long = atMs, dropped: Boolean = false, enabled: Boolean = true) = Alarm(
            id,
            Rule.EventFixed(Instant.ofEpochMilli(atMs), EventLink(OccurrenceKey(id, null), 1, "t", Instant.ofEpochMilli(startMs))),
            "l",
            enabled = enabled,
            dropped = dropped,
        )
        val state = AgendaState(
            now = Instant.ofEpochMilli(1_000),
            zone = ZoneId.of("UTC"),
            storedAlarms = listOf(
                alarm(1, 500),
                alarm(2, 2_000),
                alarm(3, 500, startMs = 3_000, dropped = true),
                alarm(4, 500, startMs = 900, dropped = true),
                alarm(5, 2_000, enabled = false),
                alarm(6, 500, enabled = false),
            ),
        )
        assertEquals(listOf(2L, 3L, 5L), state.alarmRows.map { it.id })
    }

    @Test
    fun without_event_alarms_following_does_nothing() = runBlocking {
        val agenda = controller(object : LauncherDependencies by fake {
            override val eventAlarms: EventAlarms? = null
        })
        withTimeout(5_000) { agenda.followAlarms() }
        assertEquals(emptyList<Alarm>(), agenda.state.value.storedAlarms)
    }
}
