package me.jhot.swiftcurrent.clock.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.database.sqlite.SQLiteDatabaseLockedException
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Outcome
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class AlarmEngineTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("America/Denver")
    private lateinit var db: ClockDatabase
    private lateinit var store: AlarmStore
    private val scheduler = FakeScheduler()
    private val effects = CopyOnWriteArrayList<Effect>()

    // Monday 2026-12-07 10:00 in Denver.
    @Volatile private var now = Instant.parse("2026-12-07T17:00:00Z")
    private val tuesday = Instant.parse("2026-12-08T14:30:00Z")
    private val wednesday = Instant.parse("2026-12-09T14:30:00Z")

    private fun engine(store: AlarmStore = this.store, scheduler: Scheduler = this.scheduler) =
        AlarmEngine(store, scheduler, { effects += it }, { now }, { zone }, me.jhot.swiftcurrent.clock.events.FakeAlarmCalendar(), { true }, "Event")

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java).build()
        store = RoomAlarmStore(db)
    }

    @After
    fun close() = db.close()

    private val weekdays = Rule.Weekly(LocalTime.of(7, 30), DayOfWeek.entries.take(5).toSet())

    private suspend fun save(rule: Rule = weekdays, enabled: Boolean = true): Long =
        store.save(Alarm(0, rule, "Up", enabled = enabled))

    private suspend fun occurrence(id: Long): Occurrence? = store.readAll().single { it.first.id == id }.second

    @Test
    fun save_thenRecompute_schedulesRing() = runTest {
        val id = save()
        engine().handle(id, Event.Recompute)

        val token = Token(id, 0, tuesday)
        assertEquals(listOf(token to tuesday), scheduler.rings)
        assertEquals(listOf(token to tuesday.minus(Duration.ofHours(2))), scheduler.notices)
        assertEquals(Occurrence(id, 0, tuesday, Phase.WAITING, tuesday), occurrence(id))
        // Checks belong to event alarms only.
        assertTrue(scheduler.checks.isEmpty())
    }

    @Test
    fun schedulingFailure_marksNotScheduled_andRetriesNextRecompute() = runTest {
        val id = save()
        val engine = engine()
        scheduler.fail = true
        engine.recomputeAll()
        assertEquals(Phase.NOT_SCHEDULED, occurrence(id)!!.phase)

        // Lifecycle proposes WAITING again; a second failure must keep it NOT_SCHEDULED.
        engine.recomputeAll()
        assertEquals(Phase.NOT_SCHEDULED, occurrence(id)!!.phase)
        assertTrue(scheduler.rings.isEmpty())

        scheduler.fail = false
        engine.recomputeAll()
        assertEquals(listOf(Token(id, 0, tuesday) to tuesday), scheduler.rings)
        assertEquals(Phase.WAITING, occurrence(id)!!.phase)
    }

    @Test
    fun noEnabledAlarms_schedulesNothing() = runTest {
        val id = save(enabled = false)
        engine().recomputeAll()

        assertTrue(scheduler.rings.isEmpty())
        assertTrue(scheduler.notices.isEmpty())
        assertTrue(scheduler.checks.isEmpty())
        assertNull(occurrence(id))
    }

    @Test
    fun staleStopIntent_ignored() = runTest {
        val id = save()
        val engine = engine()
        engine.handle(id, Event.Recompute)
        val first = Token(id, 0, tuesday)

        now = tuesday
        engine.handle(id, Event.Fired(first))
        engine.handle(id, Event.Stop(first))
        val next = Occurrence(id, 0, wednesday, Phase.WAITING, wednesday, lastDone = tuesday)
        assertEquals(next, occurrence(id))
        val ringsBefore = scheduler.rings.toList()
        effects.clear()

        // The notification's Stop is tapped again after the alarm moved on.
        engine.handle(id, Event.Stop(first))
        engine.handle(id, Event.Snooze(first))

        assertEquals(next, occurrence(id))
        assertTrue(effects.isEmpty())
        assertEquals(ringsBefore, scheduler.rings)
        assertEquals(Token(id, 0, wednesday) to wednesday, scheduler.rings.last())
    }

    @Test
    fun concurrentRecomputes_scheduleOnce() = runTest {
        val id = save()
        val engine = engine()
        withContext(Dispatchers.Default) {
            List(8) { async { engine.recomputeAll() } }.awaitAll()
        }
        assertEquals(listOf(Token(id, 0, tuesday) to tuesday), scheduler.rings)
        assertEquals(1, scheduler.notices.size)
    }

    // A Fired that arrives before a snooze ends changes nothing, but its intent is used up: the snooze must be re-armed.
    @Test
    fun earlyFireOnSnoozed_rearmsTheSnooze() = runTest {
        val id = save()
        val engine = engine()
        engine.handle(id, Event.Recompute)
        val token = Token(id, 0, tuesday)
        now = tuesday
        engine.handle(id, Event.Fired(token))
        now = tuesday.plusSeconds(30)
        engine.handle(id, Event.Snooze(token))
        val until = now.plus(Duration.ofMinutes(10))
        assertEquals(token to until, scheduler.rings.last())
        val count = scheduler.rings.size

        now = until.minusSeconds(5)
        engine.handle(id, Event.Fired(token))

        assertEquals(Phase.SNOOZED, occurrence(id)!!.phase)
        assertEquals(count + 1, scheduler.rings.size)
        assertEquals(token to until, scheduler.rings.last())
    }

    @Test
    fun lockedDatabase_retriesInsteadOfDropping() = runTest {
        val id = save()
        var locks = 2
        val locked = object : AlarmStore by store {
            override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean {
                if (locks-- > 0) throw SQLiteDatabaseLockedException("busy")
                return store.apply(id, expected, outcome)
            }
        }
        engine(store = locked).handle(id, Event.Recompute)

        assertEquals(Phase.WAITING, occurrence(id)!!.phase)
        assertEquals(listOf(Token(id, 0, tuesday) to tuesday), scheduler.rings)
    }

    // The launcher saves an edit between the engine's read and its write: the write is refused, and the engine starts over.
    @Test
    fun editDuringStep_rereadsAndSchedulesTheEdit() = runTest {
        val id = save()
        var edited = false
        val racing = object : AlarmStore by store {
            override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean {
                if (!edited) {
                    edited = true
                    store.save(store.alarm(id)!!.copy(rule = weekdays.copy(time = LocalTime.of(8, 0))))
                }
                return store.apply(id, expected, outcome)
            }
        }
        engine(store = racing).handle(id, Event.Recompute)

        val eight = tuesday.plus(Duration.ofMinutes(30))
        assertEquals(Occurrence(id, 1, eight, Phase.WAITING, eight), occurrence(id))
        // The refused pass had set its own ring; the pass that was written cancelled it.
        assertEquals(Token(id, 1, eight) to eight, scheduler.rings.last())
        assertEquals(
            setOf(Request.Ring(Token(id, 1, eight), eight)),
            scheduler.live[id].orEmpty().filterIsInstance<Request.Ring>().toSet(),
        )
    }

    // A scheduler that throws (binder gone, a bug) is a refusal for that alarm, not the end of the recompute.
    @Test
    fun schedulerThrows_marksThatAlarmNotScheduled_andOthersStillScheduled() = runTest {
        val broken = save()
        val fine = save()
        scheduler.throwFor = broken
        engine().recomputeAll()

        assertEquals(Phase.NOT_SCHEDULED, occurrence(broken)!!.phase)
        assertEquals(Phase.WAITING, occurrence(fine)!!.phase)
        assertEquals(listOf(Token(fine, 0, tuesday) to tuesday), scheduler.rings)
    }

    /** Records every occurrence written, and whether its ring was set by then. */
    private inner class Watching : AlarmStore by store {
        val written = CopyOnWriteArrayList<Pair<Occurrence?, Boolean>>()
        override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean {
            val occ = outcome.occurrence
            written += occ to (occ != null && scheduler.live[id].orEmpty().any { it is Request.Ring && it.token == occ.token })
            return store.apply(id, expected, outcome)
        }
    }

    // Written WAITING with no ring yet, a crash before the ring is set would leave an alarm that never rings.
    @Test
    fun ringIsSetBeforeWaitingIsWritten() = runTest {
        val id = save()
        val watching = Watching()
        engine(store = watching).handle(id, Event.Recompute)

        assertEquals(listOf(Occurrence(id, 0, tuesday, Phase.WAITING, tuesday) to true), watching.written)
    }

    @Test
    fun notScheduled_isWrittenOnce_neverThroughWaiting() = runTest {
        val id = save()
        val watching = Watching()
        val engine = engine(store = watching)
        scheduler.fail = true
        engine.recomputeAll()
        engine.recomputeAll()

        assertTrue(watching.written.isNotEmpty())
        assertTrue(watching.written.all { it.first!!.phase == Phase.NOT_SCHEDULED })
        assertEquals(Phase.NOT_SCHEDULED, occurrence(id)!!.phase)
    }

    @Test
    fun failingNotice_leavesTheRingAlone() = runTest {
        val id = save()
        val engine = engine()
        scheduler.failNotices = true
        engine.recomputeAll()
        val cancels = scheduler.cancels.size

        engine.recomputeAll()

        assertEquals(listOf(Token(id, 0, tuesday) to tuesday), scheduler.rings)
        assertEquals(cancels, scheduler.cancels.size)
        assertEquals(Phase.WAITING, occurrence(id)!!.phase)
    }

    @Test
    fun oneOffStopped_isDeleted_andItsRequestsCancelled() = runTest {
        val id = save(Rule.Once(LocalTime.of(7, 30), LocalDate.of(2026, 12, 8)))
        val engine = engine()
        engine.handle(id, Event.Recompute)
        assertTrue(id in scheduler.scheduledAlarms())

        now = tuesday
        engine.handle(id, Event.Fired(Token(id, 0, tuesday)))
        engine.handle(id, Event.Stop(Token(id, 0, tuesday)))

        assertNull(store.alarm(id))
        assertFalse(id in scheduler.scheduledAlarms())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun receiverWork_isCutOffBeforeTheBroadcastLimit() = runTest {
        // Returns instead of hanging or throwing, and before the limit.
        withinBroadcastLimit { awaitCancellation() }
        assertTrue(currentTime in 1..BROADCAST_WORK_LIMIT.toMillis())
    }

    @Test
    fun deletedAlarm_isCancelled() = runTest {
        val id = save()
        val engine = engine()
        engine.recomputeAll()
        store.delete(id)

        engine.recomputeAll()

        assertTrue(id in scheduler.cancels)
        assertTrue(scheduler.scheduledAlarms().isEmpty())
    }

    // An intent set by an earlier process for an alarm since deleted is still cancelled.
    @Test
    fun alarmScheduledByAnEarlierProcess_andSinceDeleted_isCancelled() = runTest {
        val id = save()
        engine().recomputeAll()
        store.delete(id)

        engine().recomputeAll()

        assertTrue(id in scheduler.cancels)
    }

    @Test
    fun eventAlarm_schedulesBothChecks() = runTest {
        val at = Instant.parse("2026-12-08T20:00:00Z")
        val link = EventLink(
            OccurrenceKey(1, null), 2, "Dentist", at,
        )
        val id = save(Rule.EventFixed(at, link))
        engine().handle(id, Event.Recompute)

        val token = Token(id, 0, at)
        assertEquals(
            setOf(
                Triple(token, CheckKind.LEAD, at.minus(Duration.ofHours(2))),
                Triple(token, CheckKind.LAST, at.minus(Duration.ofMinutes(10))),
            ),
            scheduler.checks.toSet(),
        )
    }

    @Test
    fun pendingIntents_differByRevisionOccurrenceAndAction() = runTest {
        // USE_EXACT_ALARM grants this on the phone; Robolectric starts with it off.
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val shadow = shadowOf(alarms)
        val android = AndroidScheduler(context)
        val engine = engine(scheduler = android)
        val id = save()

        fun ringIntent(): PendingIntent {
            val clocks = shadow.scheduledAlarms.filter { it.alarmClockInfo != null }
            assertEquals("one ring set at a time", 1, clocks.size)
            return clocks.single().operation!!
        }
        val seen = mutableListOf<PendingIntent>()

        engine.handle(id, Event.Recompute)
        seen += ringIntent()
        assertEquals(tuesday.toEpochMilli(), shadow.scheduledAlarms.single { it.alarmClockInfo != null }.triggerAtMs)
        val notice = shadow.scheduledAlarms.single { it.alarmClockInfo == null }
        assertTrue(notice.isAllowWhileIdle)

        // Weekly advance.
        now = tuesday
        engine.handle(id, Event.Fired(Token(id, 0, tuesday)))
        engine.handle(id, Event.Stop(Token(id, 0, tuesday)))
        seen += ringIntent()

        // Edit: same occurrence, new revision.
        store.save(store.alarm(id)!!.copy(label = "Later"))
        engine.handle(id, Event.Recompute)
        seen += ringIntent()

        // Snooze: same token, another action.
        now = wednesday
        engine.handle(id, Event.Fired(Token(id, 1, wednesday)))
        engine.handle(id, Event.Snooze(Token(id, 1, wednesday)))
        seen += ringIntent()

        assertEquals(4, seen.toSet().size)
        assertEquals(4, seen.map { shadowOf(it).savedIntent.data }.toSet().size)
        assertEquals(
            listOf("ring", "ring", "ring", "snooze"),
            seen.map { shadowOf(it).savedIntent.data!!.lastPathSegment },
        )
        assertTrue(seen.all { shadowOf(it).isImmutable })
        // The same identity built again is the same intent, so cancel reaches it.
        val again = AndroidScheduler.pendingIntent(context, shadowOf(seen.last()).savedIntent.data!!, create = false)
        assertEquals(seen.last(), again)

        engine.handle(id, Event.Stop(Token(id, 1, wednesday)))
        store.delete(id)
        engine.recomputeAll()
        assertTrue(shadow.scheduledAlarms.isEmpty())
        assertTrue(android.scheduledAlarms().isEmpty())
    }

    @Test
    fun androidScheduler_refusesWhenExactAlarmsAreNotAllowed() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        run {
            val android = AndroidScheduler(context)
            val token = Token(1, 0, tuesday)
            assertFalse(android.ring(token, tuesday))
            assertFalse(android.notice(token, tuesday))
            assertFalse(android.check(token, CheckKind.LAST, tuesday))
            assertTrue(shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
        }
    }

    // While ringing only the service's timer would end it: if the service dies, this wake-up still re-rings or reports.
    @Test
    fun ringing_armsABackstopAtTheDeadline_cancelledWhenItEnds() = runTest {
        val id = save()
        val engine = engine()
        engine.handle(id, Event.Recompute)
        val token = Token(id, 0, tuesday)
        now = tuesday

        engine.handle(id, Event.Fired(token))
        val deadline = tuesday.plus(Duration.ofMinutes(5))
        assertEquals(Phase.RINGING, occurrence(id)!!.phase)
        assertEquals(setOf(Request.Backstop(token, deadline)), scheduler.live[id])

        now = deadline
        engine.handle(id, Event.TimedOut(token))
        assertTrue(scheduler.live[id].orEmpty().none { it is Request.Backstop })
        assertEquals(Phase.WAITING, occurrence(id)!!.phase)
    }

    // A backstop that fires after the deadline, with the service gone, reports the alarm missed.
    @Test
    fun backstopAfterTheDeadline_reportsMissed() = runTest {
        val id = save()
        val engine = engine()
        engine.handle(id, Event.Recompute)
        val token = Token(id, 0, tuesday)
        now = tuesday
        engine.handle(id, Event.Fired(token))
        effects.clear()

        now = tuesday.plus(Duration.ofMinutes(5))
        engine().handle(id, Event.Fired(token))

        assertTrue(effects.any { it is Effect.Missed && it.alarmId == id })
        assertTrue(effects.none { it is Effect.StartRinging })
        assertEquals(Occurrence(id, 0, wednesday, Phase.WAITING, wednesday, lastDone = tuesday), occurrence(id))
    }

    // Too late for a notice request (one already due would fire at once), so the recompute that makes the token says so.
    @Test
    fun alarmCreatedInsideTwoHours_postsUpcomingOnce() = runTest {
        val soon = Rule.Once(LocalTime.of(11, 0), LocalDate.of(2026, 12, 7))
        val id = save(soon)
        val engine = engine()
        engine.handle(id, Event.Recompute)

        val token = Token(id, 0, Instant.parse("2026-12-07T18:00:00Z"))
        assertEquals(listOf(Effect.Upcoming(token)), effects.filterIsInstance<Effect.Upcoming>())
        assertTrue(scheduler.notices.isEmpty())

        // The user dismissed it by swiping: later recomputes, even by a new process, do not bring it back.
        engine.recomputeAll()
        engine().recomputeAll()
        assertEquals(1, effects.filterIsInstance<Effect.Upcoming>().size)
    }

    @Test
    fun alarmFurtherAhead_getsANoticeRequestNotAnUpcomingEffect() = runTest {
        val id = save()
        engine().handle(id, Event.Recompute)
        assertTrue(effects.none { it is Effect.Upcoming })
        assertEquals(1, scheduler.notices.size)
    }

    @Test
    fun alarmDeletedWhileRinging_stopsTheRing() = runTest {
        val id = save()
        val engine = engine()
        engine.handle(id, Event.Recompute)
        now = tuesday
        engine.handle(id, Event.Fired(Token(id, 0, tuesday)))
        effects.clear()

        store.delete(id)
        engine.recomputeAll()

        assertTrue(Effect.StopRinging(id) in effects)
        assertTrue(Effect.ClearNotices(id) in effects)
        assertTrue(scheduler.scheduledAlarms().isEmpty())
    }

    @Test
    fun fireIntent_parsesBackToItsEvent() {
        val token = Token(7, 3, tuesday)
        val ring = AndroidScheduler.uri(token, AndroidScheduler.ACTION_RING)
        assertEquals("swiftcurrent-alarm", ring.scheme)
        assertEquals(Event.Fired(token), AndroidScheduler.event(ring))
        assertEquals(Event.Fired(token), AndroidScheduler.event(AndroidScheduler.uri(token, AndroidScheduler.ACTION_SNOOZE)))
        assertEquals(Event.Notice(token), AndroidScheduler.event(AndroidScheduler.uri(token, AndroidScheduler.ACTION_NOTICE)))
        assertEquals(Event.Fired(token), AndroidScheduler.event(AndroidScheduler.uri(Request.Backstop(token, wednesday))))
        assertEquals(token, AndroidScheduler.token(AndroidScheduler.uri(token, "anything")))
        assertEquals(Event.CalendarCheck(token), AndroidScheduler.event(AndroidScheduler.uri(token, AndroidScheduler.checkAction(CheckKind.LEAD))))
        assertNull(AndroidScheduler.event(Uri.parse("swiftcurrent-alarm://x/1/2/ring")))
    }
}
