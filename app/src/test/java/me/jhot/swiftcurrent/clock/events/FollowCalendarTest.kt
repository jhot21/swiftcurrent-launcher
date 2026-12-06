package me.jhot.swiftcurrent.clock.events

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.agenda.CalendarAccess
import me.jhot.swiftcurrent.agenda.CalendarInfo
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.AlarmEngine
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.CheckKind
import me.jhot.swiftcurrent.clock.engine.FakeScheduler
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList

/** The pure matching and follow rules, then the engine's calendar check built on them. */
@RunWith(RobolectricTestRunner::class)
class FollowCalendarTest {
    private val zone = ZoneId.of("America/Denver")

    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone).toInstant()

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

    private fun link(
        key: OccurrenceKey = OccurrenceKey(7, null),
        calendarId: Long = 1,
        title: String? = "Standup",
        start: Instant = at(12, 9),
    ) = EventLink(key, calendarId, title, start)

    private fun offset(link: EventLink = link(), minutes: Int = 60, dropped: Boolean = false) =
        Alarm(1, Rule.EventOffset(minutes, link), link.title ?: "Event", enabled = true, dropped = dropped)

    private fun fixed(at: Instant, link: EventLink = link()) = Alarm(1, Rule.EventFixed(at, link), link.title ?: "Event", enabled = true)

    // --- match, ported from the Clock handoff ---

    @Test
    fun an_exact_key_matches_a_moved_one_off() {
        val moved = event(start = at(12, 11))
        assertEquals(moved, FollowCalendar.match(link(), listOf(moved), zone))
    }

    @Test
    fun a_series_occurrence_matches_by_local_date_when_the_key_changed() {
        val oldStart = at(12, 9)
        val stored = link(key = OccurrenceKey(7, oldStart.toEpochMilli()))
        val moved = event(start = at(12, 14), key = OccurrenceKey(7, at(12, 14).toEpochMilli()))
        assertEquals(moved, FollowCalendar.match(stored, listOf(moved), zone))
    }

    @Test
    fun the_nearest_start_wins_among_the_series_on_that_date() {
        val stored = link(key = OccurrenceKey(7, at(12, 9).toEpochMilli()))
        val near = event(start = at(12, 10), key = OccurrenceKey(7, at(12, 10).toEpochMilli()))
        val far = event(start = at(12, 20), key = OccurrenceKey(7, at(12, 20).toEpochMilli()))
        val anotherDay = event(start = at(13, 9), key = OccurrenceKey(7, at(13, 9).toEpochMilli()))
        assertEquals(near, FollowCalendar.match(stored, listOf(far, anotherDay, near), zone))
    }

    @Test
    fun calendar_title_and_start_match_after_an_id_change() {
        val recreated = event(key = OccurrenceKey(9, null))
        assertEquals(recreated, FollowCalendar.match(link(), listOf(recreated), zone))
    }

    @Test
    fun an_unknown_event_does_not_match() {
        assertNull(FollowCalendar.match(link(), emptyList(), zone))
        assertNull(FollowCalendar.match(link(), listOf(event(start = at(12, 11), key = OccurrenceKey(9, null), calendarId = 2)), zone))
    }

    @Test
    fun a_series_split_by_this_and_following_is_found_by_calendar_title_and_date() {
        val stored = link(key = OccurrenceKey(7, at(12, 9).toEpochMilli()))
        val moved = event(start = at(12, 10), key = OccurrenceKey(8, at(12, 10).toEpochMilli()))
        assertEquals(moved, FollowCalendar.match(stored, listOf(moved), zone))
    }

    @Test
    fun the_series_split_rule_ignores_other_calendars_titles_dates_and_one_offs() {
        val stored = link(key = OccurrenceKey(7, at(12, 9).toEpochMilli()))
        val key = OccurrenceKey(8, 1)
        val others = listOf(
            event(start = at(12, 10), key = key, calendarId = 2),
            event(start = at(12, 10), key = key, title = "Retro"),
            event(start = at(13, 10), key = key),
            event(start = at(12, 10), key = OccurrenceKey(9, null)),
        )
        assertNull(FollowCalendar.match(stored, others, zone))
        // A deleted one-off must not adopt a namesake.
        assertNull(FollowCalendar.match(link(), listOf(event(start = at(12, 10), key = key)), zone))
    }

    // --- apply ---

    @Test
    fun a_matched_event_replaces_the_stored_key() {
        val recreated = event(key = OccurrenceKey(9, null))
        val alarm = offset()
        assertEquals(
            FollowResult.Keep(alarm.copy(rule = Rule.EventOffset(60, link(key = recreated.key)))),
            FollowCalendar.apply(alarm, recreated, at(10, 9), "Event"),
        )
    }

    @Test
    fun movedOffsetAlarm_follows() {
        val moved = event(start = at(12, 11))
        val result = FollowCalendar.apply(offset(), moved, at(10, 9), "Event")
        assertEquals(FollowResult.Keep(offset(link(start = moved.start))), result)
    }

    @Test
    fun movedIntoPast_dropped() {
        val moved = event(start = at(12, 10))
        val result = FollowCalendar.apply(offset(), moved, at(12, 9, 30), "Event")
        assertEquals(FollowResult.Keep(offset(link(start = moved.start), dropped = true)), result)
    }

    @Test
    fun movedFixed_stays() {
        val moved = event(start = at(12, 11))
        val result = FollowCalendar.apply(fixed(at(12, 8)), moved, at(10, 9), "Event")
        assertEquals(FollowResult.Keep(fixed(at(12, 8), link(start = moved.start))), result)
    }

    @Test
    fun cancelled_isRemoved() {
        assertEquals(FollowResult.Removed(offset()), FollowCalendar.apply(offset(), null, at(10, 9), "Event"))
        assertEquals(FollowResult.Removed(fixed(at(12, 8))), FollowCalendar.apply(fixed(at(12, 8)), null, at(10, 9), "Event"))
    }

    @Test
    fun declined_stays() {
        // Declined events are still read, so a decline is the same event, unchanged.
        assertEquals(FollowResult.Keep(offset()), FollowCalendar.apply(offset(), event(), at(10, 9), "Event"))
    }

    @Test
    fun dropped_moved_staysDropped() {
        val moved = event(start = at(12, 11))
        val result = FollowCalendar.apply(offset(dropped = true), moved, at(12, 10), "Event")
        assertEquals(FollowResult.Keep(offset(link(start = moved.start), dropped = true)), result)
    }

    @Test
    fun a_title_change_follows_into_the_label_unless_it_was_renamed() {
        val renamed = event(title = "Renamed")
        assertEquals(
            FollowResult.Keep(offset(link(title = "Renamed")).copy(label = "Renamed")),
            FollowCalendar.apply(offset(), renamed, at(10, 9), "Event"),
        )
        val own = offset().copy(label = "Leave now")
        assertEquals(
            FollowResult.Keep(own.copy(rule = Rule.EventOffset(60, link(title = "Renamed")))),
            FollowCalendar.apply(own, renamed, at(10, 9), "Event"),
        )
    }

    @Test
    fun an_untitled_events_label_follows_a_title_it_gets_later() {
        val untitled = offset(link(title = null)).copy(label = "Event")
        val named = event(title = "Dentist")
        assertEquals(
            FollowResult.Keep(untitled.copy(rule = Rule.EventOffset(60, link(title = "Dentist")), label = "Dentist")),
            FollowCalendar.apply(untitled, named, at(10, 9), "Event"),
        )
    }

    @Test
    fun otherKinds_areLeftAlone() {
        val once = Alarm(1, Rule.Once(java.time.LocalTime.of(7, 0), java.time.LocalDate.of(2026, 12, 12)), "Up", true)
        assertEquals(FollowResult.Keep(once), FollowCalendar.apply(once, null, at(10, 9), "Event"))
    }

    // --- the engine's calendar check ---

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: ClockDatabase
    private lateinit var store: AlarmStore
    private val scheduler = FakeScheduler()
    private val effects = CopyOnWriteArrayList<Effect>()
    private val calendar = FakeAlarmCalendar()

    @Volatile private var now = at(12, 6)

    @Volatile private var unlocked = true

    private fun engine() = AlarmEngine(store, scheduler, { effects += it }, { now }, { zone }, calendar, { unlocked }, "Event")

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java).build()
        store = RoomAlarmStore(db)
    }

    @After
    fun close() = db.close()

    private suspend fun stored(id: Long): Pair<Alarm, Occurrence?>? = store.readAll().firstOrNull { it.first.id == id }

    /** An alarm 60 minutes before a 9:00 standup, set and armed. */
    private suspend fun armed(engine: AlarmEngine): Long {
        val id = store.save(offset().copy(id = 0))
        engine.handle(id, Event.Recompute)
        return id
    }

    @Test
    fun movedOffsetAlarm_isRescheduled_withANewRevision() = runTest {
        val engine = engine()
        val id = armed(engine)
        calendar.events = listOf(event(start = at(12, 11)))

        engine.reconcile()

        val (alarm, occ) = stored(id)!!
        assertEquals(link(start = at(12, 11)), (alarm.rule as Rule.EventOffset).event)
        assertEquals(1, alarm.revision)
        assertEquals(Occurrence(id, 1, at(12, 10), Phase.WAITING, at(12, 10)), occ)
        assertEquals(Token(id, 1, at(12, 10)) to at(12, 10), scheduler.rings.last())
    }

    @Test
    fun unchangedEvent_savesNothing() = runTest {
        val engine = engine()
        val id = armed(engine)
        calendar.events = listOf(event())
        val before = stored(id)

        engine.reconcile()

        assertEquals(before, stored(id))
        assertEquals(1, calendar.reads)
    }

    @Test
    fun cancelled_removed_andNotifies() = runTest {
        val engine = engine()
        val id = armed(engine)
        calendar.events = listOf(event(key = OccurrenceKey(99, null), title = "Other", start = at(12, 15)))
        effects.clear()

        engine.reconcile()

        assertNull(stored(id))
        assertTrue(Effect.Cancelled(id, "Standup", at(12, 8)) in effects)
        assertTrue(Effect.ClearNotices(id) in effects)
        assertTrue(scheduler.live[id].isNullOrEmpty())
    }

    @Test
    fun genuineEmpty_removes() = runTest {
        val engine = engine()
        val id = armed(engine)
        calendar.events = emptyList()

        engine.reconcile()

        assertNull(stored(id))
    }

    @Test
    fun declined_stays_inTheEngineToo() = runTest {
        val engine = engine()
        val id = armed(engine)
        val before = stored(id)
        // The repository keeps declined rows, so a declined event is simply still there.
        calendar.events = listOf(event())
        engine.reconcile()
        assertEquals(before, stored(id))
    }

    @Test
    fun nullCursor_thrownQuery_midCursorFailure_locked_changeNothing() = runTest {
        val engine = engine()
        val id = armed(engine)
        val before = stored(id)
        val ringsBefore = scheduler.rings.toList()

        // A null cursor and a broken read both come back from the repository as null.
        calendar.events = null
        engine.reconcile()
        assertEquals(before, stored(id))

        // A repository that throws anyway is treated the same.
        calendar.events = emptyList()
        calendar.fail = IllegalStateException("cursor died")
        engine.reconcile()
        assertEquals(before, stored(id))
        calendar.fail = null

        // Locked: the calendar is not even read.
        unlocked = false
        val reads = calendar.reads
        engine.reconcile()
        assertEquals(reads, calendar.reads)
        assertEquals(before, stored(id))
        assertEquals(ringsBefore, scheduler.rings.toList())
        assertTrue(effects.none { it is Effect.Cancelled })
    }

    @Test
    fun ringingOrSnoozed_isNeverTouched() = runTest {
        val engine = engine()
        val id = armed(engine)
        val token = Token(id, 0, at(12, 8))
        now = at(12, 8)
        engine.handle(id, Event.Fired(token))
        assertEquals(Phase.RINGING, stored(id)!!.second!!.phase)

        calendar.events = emptyList()
        engine.reconcile()
        assertEquals(Phase.RINGING, stored(id)!!.second!!.phase)

        engine.handle(id, Event.Snooze(token))
        calendar.events = listOf(event(start = at(12, 12)))
        engine.reconcile()
        val (alarm, occ) = stored(id)!!
        assertEquals(0, alarm.revision)
        assertEquals(Phase.SNOOZED, occ!!.phase)
    }

    @Test
    fun concurrentUserEdit_isNotClobbered() = runTest {
        val engine = engine()
        val id = armed(engine)
        calendar.events = listOf(event(start = at(12, 11)))
        // The owner saves between the calendar read and the follow's write.
        calendar.onRead = { kotlinx.coroutines.runBlocking { store.save(offset(minutes = 15).copy(id = id, label = "Mine")) } }

        engine.reconcile()

        val alarm = stored(id)!!.first
        assertEquals("Mine", alarm.label)
        assertEquals(15, (alarm.rule as Rule.EventOffset).minutes)
    }

    @Test
    fun noEventAlarms_noCalendarRead() = runTest {
        store.save(Alarm(0, Rule.Once(java.time.LocalTime.of(7, 0), java.time.LocalDate.of(2026, 12, 13)), "Up", true))
        calendar.events = emptyList()
        engine().reconcile()
        assertEquals(0, calendar.reads)
    }

    /** So a test that fails never leaves a thread blocked in the read. */
    private fun releaseLater(gate: java.util.concurrent.CountDownLatch) {
        kotlin.concurrent.thread(isDaemon = true) {
            Thread.sleep(5_000)
            gate.countDown()
        }
    }

    // No calendar read may hold up a ring: the read is made outside the engine's lock.
    @Test
    fun aSlowCalendarRead_doesNotDelayARing() = kotlinx.coroutines.runBlocking {
        val engine = engine()
        val id = armed(engine)
        val token = Token(id, 0, at(12, 8))
        calendar.events = listOf(event())
        val release = java.util.concurrent.CountDownLatch(1)
        calendar.gate = release
        releaseLater(release)
        val check = launch(kotlinx.coroutines.Dispatchers.IO) { engine.reconcile() }
        assertTrue(calendar.started.await(5, java.util.concurrent.TimeUnit.SECONDS))

        now = at(12, 8)
        kotlinx.coroutines.withTimeout(2_000) { engine.handle(id, Event.Fired(token)) }
        assertEquals(Phase.RINGING, stored(id)!!.second!!.phase)

        release.countDown()
        check.join()
        // The read began before the ring; its stale snapshot must not touch the ringing alarm.
        assertEquals(Phase.RINGING, stored(id)!!.second!!.phase)
    }

    // The broadcast limit can cut a reconcile off during the read: what was saved is armed by then.
    @Test
    fun aReconcileCutOffDuringTheRead_stillArmsANewAlarm() = kotlinx.coroutines.runBlocking {
        val engine = engine()
        val id = store.save(offset().copy(id = 0))
        calendar.gate = java.util.concurrent.CountDownLatch(1).also(::releaseLater)

        val finished = kotlinx.coroutines.withTimeoutOrNull(1_000) { engine.reconcile() }

        assertNull(finished)
        assertTrue(calendar.started.count == 0L)
        assertEquals(Token(id, 0, at(12, 8)) to at(12, 8), scheduler.rings.single())
        calendar.gate!!.countDown()
    }

    @Test
    fun twoHourAndTenMinuteWakeups_runFollowCalendar() = runTest {
        val engine = engine()
        val id = armed(engine)
        val token = Token(id, 0, at(12, 8))
        // The check wake-ups parse back to a calendar check for their occurrence.
        for (kind in CheckKind.entries) {
            val uri = AndroidScheduler.uri(token, AndroidScheduler.checkAction(kind))
            assertEquals(Event.CalendarCheck(token), AndroidScheduler.event(uri))
        }

        now = at(12, 6)
        calendar.events = listOf(event(start = at(12, 9, 30)))
        engine.handle(id, Event.CalendarCheck(token))
        assertEquals(at(12, 8, 30), stored(id)!!.second!!.scheduledFor)

        now = at(12, 8, 20)
        val next = stored(id)!!.second!!.token
        calendar.events = emptyList()
        engine.handle(id, Event.CalendarCheck(next))
        assertNull(stored(id))
        assertEquals(2, calendar.reads)
    }
}

/** A calendar that answers the alarm read with [events] (null: the read failed), or throws [fail]. */
internal class FakeAlarmCalendar : CalendarRepository {
    @Volatile var events: List<AgendaEvent>? = emptyList()

    @Volatile var fail: RuntimeException? = null

    @Volatile var reads = 0

    @Volatile var onRead: () -> Unit = {}

    /** Holds the read until counted down, as a slow provider would. */
    @Volatile var gate: java.util.concurrent.CountDownLatch? = null
    val started = java.util.concurrent.CountDownLatch(1)

    override fun load(now: Instant, days: Int, enabled: Set<Long>?): CalendarAccess = CalendarAccess.Denied

    override fun calendars(): List<CalendarInfo> = emptyList()

    override fun alarmEvents(from: Instant, to: Instant): List<AgendaEvent>? {
        reads++
        started.countDown()
        gate?.await()
        fail?.let { throw it }
        return events.also {
            val hook = onRead
            onRead = {}
            hook()
        }
    }
}
