package me.jhot.swiftcurrent.clock.ring

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Outcome
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.engine.AndroidScheduler
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.clock.engine.ClockGraph
import me.jhot.swiftcurrent.clock.engine.FakeScheduler
import me.jhot.swiftcurrent.clock.engine.FireReceiver
import me.jhot.swiftcurrent.clock.engine.Request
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Plays nothing; records what it was asked, into [log] too so the order against store writes can be checked. [silent]
 * reports that no sound would play; [throws] makes start throw.
 */
private class FakeKlaxon(private val log: MutableList<String>) : Klaxon {
    var starts = 0
    var playing = false
    var sounds: List<Uri>? = null
    var vibrate: Boolean? = null
    var silent = false
    var throws = false
    var onSilent: (() -> Unit)? = null

    override fun start(sounds: List<Uri>, vibrate: Boolean, crescendo: Duration, onSilent: () -> Unit) {
        if (throws) throw IllegalStateException("audio service gone")
        starts++
        this.onSilent = onSilent
        if (silent) onSilent()
        playing = true
        this.sounds = sounds
        this.vibrate = vibrate
        log += "play"
    }

    override fun stop() {
        if (playing) log += "stop"
        playing = false
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RingingServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val dispatcher = StandardTestDispatcher()
    private val zone = ZoneId.of("America/Denver")
    private val bundled = Uri.parse("android.resource://me.jhot.swiftcurrent/raw/alarm_fallback")

    // Tuesday 07:30 in Denver, and the 07:31 after it.
    private val tuesday = Instant.parse("2026-12-08T14:30:00Z")
    private val wednesday = Instant.parse("2026-12-09T14:30:00Z")

    // The test clock runs with virtual time, so the silence timer and the clock agree.
    @Volatile private var base = Instant.parse("2026-12-07T17:00:00Z")
    private fun now(): Instant = base.plusMillis(dispatcher.scheduler.currentTime)
    private fun jumpTo(at: Instant) {
        base = at.minusMillis(dispatcher.scheduler.currentTime)
    }

    private val log = CopyOnWriteArrayList<String>()
    private var klaxon = FakeKlaxon(log)
    private val scheduler = FakeScheduler()
    private lateinit var db: ClockDatabase
    private lateinit var store: AlarmStore
    private lateinit var graph: ClockGraph

    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java)
            .setQueryCoroutineContext(dispatcher)
            // Room runs on the test dispatcher, which is the test thread: the whole ring is in virtual time.
            .allowMainThreadQueries()
            .build()
        store = RoomAlarmStore(db)
        graph = newGraph()
    }

    @After
    fun close() {
        ClockGraph.install(null)
        db.close()
    }

    /** A new graph is what a new alarm process starts with: same store, nothing in memory. */
    private fun newGraph(
        store: AlarmStore = this.store,
        sounds: SoundSource = SoundSource(bundled) { true },
        defaultSound: Uri? = null,
    ): ClockGraph {
        klaxon = FakeKlaxon(log)
        graph = ClockGraph(
            context,
            store,
            scheduler,
            now = ::now,
            zone = { zone },
            klaxon = klaxon,
            sounds = sounds,
            defaultSound = { defaultSound },
            unlocked = { true },
            dispatcher = dispatcher,
        )
        ClockGraph.install(graph)
        return graph
    }

    private val weekdays = Rule.Weekly(LocalTime.of(7, 30), DayOfWeek.entries.take(5).toSet())

    private suspend fun TestScope.save(rule: Rule = weekdays, label: String = "Up"): Long {
        val id = store.save(Alarm(0, rule, label, enabled = true))
        graph.engine.handle(id, me.jhot.swiftcurrent.clock.Event.Recompute)
        runCurrent()
        return id
    }

    private suspend fun occurrence(id: Long): Occurrence? = store.readAll().singleOrNull { it.first.id == id }?.second

    private fun ringIntent(token: Token) = RingingService.intent(context, RingingService.ACTION_RING, token)

    private fun TestScope.startService(intent: Intent?): ServiceController<RingingService> {
        val controller = Robolectric.buildService(RingingService::class.java, intent).create()
        controller.get().onStartCommand(intent, 0, 1)
        runCurrent()
        return controller
    }

    private fun TestScope.command(controller: ServiceController<RingingService>, intent: Intent, startId: Int) {
        controller.get().onStartCommand(intent, 0, startId)
        runCurrent()
    }

    private fun stoppedBySelf(controller: ServiceController<RingingService>) = shadowOf(controller.get()).isStoppedBySelf

    private fun missed(alarmId: Long): Notification? =
        shadowOf(notifications).getNotification(RingNotifications.tag(alarmId), RingNotifications.MISSED_ID)

    private fun status(alarmId: Long): Notification? =
        shadowOf(notifications).getNotification(RingNotifications.tag(alarmId), RingNotifications.STATUS_ID)

    private fun Notification.actionTitles() = actions.orEmpty().map { it.title.toString() }

    @Test
    fun fireIntent_throughServiceAndStore_persistsRingingThenPlays() = runTest(dispatcher) {
        val watched = object : AlarmStore by store {
            override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean =
                store.apply(id, expected, outcome).also {
                    if (it && outcome.occurrence?.phase == Phase.RINGING) log += "ringing written"
                }
        }
        newGraph(watched)
        val id = save()
        val token = Token(id, 0, tuesday)
        jumpTo(tuesday)

        // What AlarmManager delivers: the receiver only starts the service, which is the one caller of Fired.
        FireReceiver().onReceive(context, Intent(context, FireReceiver::class.java).setData(AndroidScheduler.uri(token, "ring")))
        val started = shadowOf(context).nextStartedService
        assertEquals(RingingService::class.java.name, started.component!!.className)
        assertEquals(RingingService.ACTION_RING, started.action)
        assertEquals(token, AndroidScheduler.token(started.data))

        val controller = startService(started)

        assertEquals(listOf("ringing written", "play"), log.toList())
        assertEquals(Phase.RINGING, occurrence(id)!!.phase)
        assertEquals(token, graph.ringer.current.value?.token)
        assertEquals(listOf(bundled), klaxon.sounds)
        assertEquals(true, klaxon.vibrate)
        val shadow = shadowOf(controller.get())
        assertFalse(shadow.isForegroundStopped)
        assertEquals(RingNotifications.RINGING_ID, shadow.lastForegroundNotificationId)
        val ringing = shadow.lastForegroundNotification
        assertEquals(Notification.CATEGORY_ALARM, ringing.category)
        assertNotNull(ringing.fullScreenIntent)
        assertEquals(listOf("Snooze", "Stop"), ringing.actionTitles())
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED, controller.get().foregroundServiceType)
        // The silence deadline is backed by a wake-up of its own while ringing.
        assertEquals(setOf(Request.Backstop(token, tuesday.plus(Duration.ofMinutes(5)))), scheduler.live[id])
    }

    @Test
    fun soundPlays_withoutNotificationPermission() = runTest(dispatcher) {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(false)
        val id = save()
        jumpTo(tuesday)

        startService(ringIntent(Token(id, 0, tuesday)))

        assertTrue(klaxon.playing)
        assertEquals(Phase.RINGING, occurrence(id)!!.phase)
    }

    @Test
    fun secondAlarm_takesOver_firstReportedMissed() = runTest(dispatcher) {
        val first = save(label = "First")
        val sameMinute = save(label = "Same minute")
        val nextMinute = save(weekdays.copy(time = LocalTime.of(7, 31)), label = "Next minute")
        jumpTo(tuesday)
        val controller = startService(ringIntent(Token(first, 0, tuesday)))
        assertEquals(first, graph.ringer.current.value?.token?.alarmId)

        command(controller, ringIntent(Token(sameMinute, 0, tuesday)), 2)

        assertEquals(sameMinute, graph.ringer.current.value?.token?.alarmId)
        assertTrue(klaxon.playing)
        assertNotNull(missed(first))
        assertEquals(Occurrence(first, 0, wednesday, Phase.WAITING, wednesday, lastDone = tuesday), occurrence(first))
        assertEquals(Phase.RINGING, occurrence(sameMinute)!!.phase)

        val later = tuesday.plus(Duration.ofMinutes(1))
        jumpTo(later)
        command(controller, ringIntent(Token(nextMinute, 0, later)), 3)

        assertEquals(nextMinute, graph.ringer.current.value?.token?.alarmId)
        assertNotNull(missed(sameMinute))
        assertEquals(Phase.WAITING, occurrence(sameMinute)!!.phase)
        assertEquals(Phase.RINGING, occurrence(nextMinute)!!.phase)
        assertFalse(stoppedBySelf(controller))
    }

    // The same ring again (the backstop, a repeated intent, a recompute, an edit that keeps the time) carries on.
    @Test
    fun sameRingAgain_orAnEditKeepingItsTime_continuesWithoutRestarting() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        val controller = startService(ringIntent(token))

        command(controller, ringIntent(token), 2)
        graph.engine.recomputeAll()
        runCurrent()
        store.save(store.alarm(id)!!.copy(label = "Edited"))
        graph.engine.recomputeAll()
        runCurrent()

        assertEquals(1, klaxon.starts)
        assertTrue(klaxon.playing)
        assertEquals(Token(id, 1, tuesday), graph.ringer.current.value?.token)
        assertEquals("Edited", graph.ringer.current.value?.label)
        assertNull(missed(id))
        // The notification's buttons now carry the new revision, so they still work.
        val snooze = shadowOf(controller.get()).lastForegroundNotification.actions.first { it.title == "Snooze" }
        assertEquals(Token(id, 1, tuesday), AndroidScheduler.token(shadowOf(snooze.actionIntent).savedIntent.data))
    }

    @Test
    fun restartWithNullIntent_resumesBeforeDeadline_elseMissed() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        startService(ringIntent(Token(id, 0, tuesday)))
        assertTrue(klaxon.playing)

        // The process dies; the system restarts the sticky service with no intent.
        newGraph()
        jumpTo(tuesday.plus(Duration.ofMinutes(4)))
        startService(null)
        assertTrue(klaxon.playing)
        assertEquals(Token(id, 0, tuesday), graph.ringer.current.value?.token)
        assertNull(missed(id))

        newGraph()
        jumpTo(tuesday.plus(Duration.ofMinutes(5)))
        val late = startService(null)
        assertFalse(klaxon.playing)
        assertNotNull(missed(id))
        assertEquals(Occurrence(id, 0, wednesday, Phase.WAITING, wednesday, lastDone = tuesday), occurrence(id))
        assertTrue(stoppedBySelf(late))
    }

    @Test
    fun alarmDeletedWhileRinging_stops() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val controller = startService(ringIntent(Token(id, 0, tuesday)))
        assertTrue(klaxon.playing)

        store.delete(id)
        // What the launcher's save or delete sends.
        graph.engine.recomputeAll()
        runCurrent()

        assertFalse(klaxon.playing)
        assertNull(graph.ringer.current.value)
        assertTrue(stoppedBySelf(controller))
        assertTrue(shadowOf(controller.get()).isForegroundStopped)
    }

    @Test
    fun silenceTimeout_isTheServicesOwn_andReportsMissed() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val controller = startService(ringIntent(Token(id, 0, tuesday)))

        advanceTimeBy(Duration.ofMinutes(5).toMillis() - 1)
        runCurrent()
        assertTrue(klaxon.playing)

        advanceTimeBy(2)
        runCurrent()
        assertFalse(klaxon.playing)
        assertNotNull(missed(id))
        assertEquals(Phase.WAITING, occurrence(id)!!.phase)
        assertTrue(stoppedBySelf(controller))
    }

    @Test
    fun snoozeAction_stopsSound_andPostsTheSnoozedNotice() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        val controller = startService(ringIntent(token))

        command(controller, RingingService.intent(context, RingingService.ACTION_SNOOZE, token), 2)

        assertFalse(klaxon.playing)
        assertEquals(Phase.SNOOZED, occurrence(id)!!.phase)
        val snoozed = status(id)!!
        assertEquals(listOf("Dismiss alarm"), snoozed.actionTitles())
        assertTrue(snoozed.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(stoppedBySelf(controller))
    }

    @Test
    fun stopAction_endsTheRing() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        val controller = startService(ringIntent(token))

        command(controller, RingingService.intent(context, RingingService.ACTION_STOP, token), 2)

        assertFalse(klaxon.playing)
        assertNull(missed(id))
        assertEquals(Occurrence(id, 0, wednesday, Phase.WAITING, wednesday, lastDone = tuesday), occurrence(id))
        assertTrue(stoppedBySelf(controller))
    }

    // Never silence: a store that cannot write still rings, with the default sounds.
    @Test
    fun persistFails_stillRings() = runTest(dispatcher) {
        val id = save()
        newGraph(
            object : AlarmStore by store {
                override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean =
                    throw IllegalStateException("disk full")
            },
        )
        jumpTo(tuesday)

        startService(ringIntent(Token(id, 0, tuesday)))

        assertTrue(klaxon.playing)
        assertEquals(listOf(bundled), klaxon.sounds)
    }

    @Test
    fun persistSlow_ringsAfterTheFallbackDelay() = runTest(dispatcher) {
        val id = save()
        newGraph(
            object : AlarmStore by store {
                override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean =
                    awaitCancellation()
            },
        )
        jumpTo(tuesday)
        startService(ringIntent(Token(id, 0, tuesday)))
        assertFalse(klaxon.playing)

        advanceTimeBy(RingingService.FALLBACK_AFTER.toMillis() + 1)
        runCurrent()

        assertTrue(klaxon.playing)
    }

    // A fire for an occurrence the engine no longer rings (edited, or too late) is not a ring.
    @Test
    fun staleFire_ringsNothing_andStops() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)

        val controller = startService(ringIntent(Token(id, 0, tuesday.minus(Duration.ofDays(1)))))
        advanceTimeBy(RingingService.FALLBACK_AFTER.toMillis() + 1)
        runCurrent()

        assertEquals(0, klaxon.starts)
        assertTrue(stoppedBySelf(controller))
    }

    // An overdue alarm found by a recompute outside the service rings through the service, by its token.
    @Test
    fun overdueRecompute_startsTheServiceWithTheToken() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday.plus(Duration.ofMinutes(2)))

        graph.engine.recomputeAll()
        runCurrent()

        val started = shadowOf(context).nextStartedService
        assertEquals(RingingService.ACTION_RING, started.action)
        assertEquals(Token(id, 0, tuesday), AndroidScheduler.token(started.data))
        startService(started)
        assertTrue(klaxon.playing)
        assertEquals(1, klaxon.starts)
    }

    @Test
    fun refusedForegroundStart_stillAlerts() {
        val refusing = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent) = throw ForegroundServiceStartNotAllowedException("not now")
        }
        val token = Token(3, 0, tuesday)

        assertFalse(RingingService.start(refusing, token))

        val backup = shadowOf(notifications).getNotification(RingNotifications.tag(3), RingNotifications.BACKUP_ID)!!
        assertNotNull(backup.fullScreenIntent)
        assertTrue(backup.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals(Notification.CATEGORY_ALARM, backup.category)
    }

    // After a refusal the ring is written and the backup rings; once its screen starts the service, only the service rings.
    @Test
    fun serviceStartedAfterARefusal_silencesTheBackup() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        // What FireReceiver does when the service is refused: the engine writes RINGING without it.
        graph.engine.handle(id, me.jhot.swiftcurrent.clock.Event.Fired(token))
        graph.notifications.backup(token)
        assertEquals(Phase.RINGING, occurrence(id)!!.phase)

        startService(ringIntent(token))

        assertTrue(klaxon.playing)
        assertNull(shadowOf(notifications).getNotification(RingNotifications.tag(id), RingNotifications.BACKUP_ID))
    }

    /** A store whose writes fail while [broken], hang while [hung], or wait for [gate] for alarm [gated]. */
    private inner class Flaky : AlarmStore by store {
        @Volatile var broken = false

        @Volatile var hung = false

        @Volatile var gated: Long? = null
        val gate = CompletableDeferred<Unit>()
        override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean {
            if (hung) awaitCancellation()
            if (id == gated) gate.await()
            if (broken) throw IllegalStateException("disk full")
            return store.apply(id, expected, outcome)
        }
    }

    private fun backup(alarmId: Long): Notification? =
        shadowOf(notifications).getNotification(RingNotifications.tag(alarmId), RingNotifications.BACKUP_ID)

    // A ring the engine could not write: Stop still silences it, and the recompute that later finds it due does not
    // ring it again.
    @Test
    fun stop_whenTheEngineCannotWrite_silences_andARecomputeDoesNotRingItAgain() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        flaky.broken = true
        val controller = startService(ringIntent(token))
        assertTrue(klaxon.playing)

        command(controller, RingingService.intent(context, RingingService.ACTION_STOP, token), 2)
        assertFalse(klaxon.playing)

        flaky.broken = false
        graph.engine.recomputeAll()
        runCurrent()
        // A new instance, as the ringer would start, must not ring it either.
        shadowOf(context).nextStartedService?.let { startService(it) }

        assertEquals(1, klaxon.starts)
        assertFalse(klaxon.playing)
        assertEquals(Occurrence(id, 0, wednesday, Phase.WAITING, wednesday, lastDone = tuesday), occurrence(id))
        assertNull(missed(id))
    }

    // The deadline comes while a Snooze is being written: the snooze still rings when it is due.
    @Test
    fun snoozeRacingTheDeadline_stillRingsAgain() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        val controller = startService(ringIntent(token))

        advanceTimeBy(Duration.ofMinutes(5).minusSeconds(10).toMillis())
        flaky.gated = id
        command(controller, RingingService.intent(context, RingingService.ACTION_SNOOZE, token), 2)
        // The silence timer fires while the snooze waits on the store.
        advanceTimeBy(Duration.ofSeconds(11).toMillis())
        runCurrent()
        flaky.gate.complete(Unit)
        runCurrent()
        assertEquals(Phase.SNOOZED, occurrence(id)!!.phase)

        advanceTimeBy(Duration.ofMinutes(11).toMillis())
        runCurrent()
        // Snoozed, the service stopped itself; the snooze's ring starts a new one, as the system would.
        assertTrue(stoppedBySelf(controller))
        controller.destroy()
        startService(ringIntent(token))

        assertEquals(2, klaxon.starts)
        assertTrue(klaxon.playing)
        assertEquals(Phase.RINGING, occurrence(id)!!.phase)
    }

    // Another alarm takes over while a Snooze of the first is waiting for the engine: the snooze still rings.
    @Test
    fun snoozeRacingATakeover_stillRingsAgain() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val first = save(label = "First")
        val second = save(label = "Second")
        jumpTo(tuesday)
        val firstToken = Token(first, 0, tuesday)
        val controller = startService(ringIntent(firstToken))

        // The second fires and holds the engine; the first's Snooze queues behind it, ahead of the takeover's end.
        flaky.gated = second
        command(controller, ringIntent(Token(second, 0, tuesday)), 2)
        command(controller, RingingService.intent(context, RingingService.ACTION_SNOOZE, firstToken), 3)
        flaky.gate.complete(Unit)
        runCurrent()
        assertEquals(second, graph.ringer.current.value?.token?.alarmId)
        assertEquals(Phase.SNOOZED, occurrence(first)!!.phase)

        // The second times out and the service stops; then the first's snooze comes due and starts a new one.
        advanceTimeBy(Duration.ofMinutes(11).toMillis())
        runCurrent()
        assertTrue(stoppedBySelf(controller))
        controller.destroy()
        startService(ringIntent(firstToken))

        assertEquals(first, graph.ringer.current.value?.token?.alarmId)
        assertTrue(klaxon.playing)
        assertEquals(Phase.RINGING, occurrence(first)!!.phase)
    }

    // A ring whose klaxon played nothing rings through its backup notification; taken over, that must stop too.
    @Test
    fun takeoverOfASoundlessRing_clearsItsBackup() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val first = save(label = "First")
        val second = save(label = "Second")
        jumpTo(tuesday)
        klaxon.silent = true
        val controller = startService(ringIntent(Token(first, 0, tuesday)))
        assertNotNull(backup(first))

        klaxon.silent = false
        // The first's end is not written yet, so the engine's ClearNotices has not come either.
        flaky.gated = first
        command(controller, ringIntent(Token(second, 0, tuesday)), 2)

        assertEquals(second, graph.ringer.current.value?.token?.alarmId)
        assertNull(backup(first))
    }

    // The klaxon reports silence from its own thread, possibly after the ring has already ended.
    @Test
    fun silenceReportedAfterTheRingEnded_postsNoBackup() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        val controller = startService(ringIntent(token))
        command(controller, RingingService.intent(context, RingingService.ACTION_STOP, token), 2)

        klaxon.onSilent!!()

        assertNull(backup(id))
    }

    // A confirmed ring whose Stop cannot be written is silenced all the same.
    @Test
    fun stop_whenTheEngineFails_silencesAConfirmedRing() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        val controller = startService(ringIntent(token))
        flaky.broken = true

        command(controller, RingingService.intent(context, RingingService.ACTION_STOP, token), 2)

        assertFalse(klaxon.playing)
    }

    // Chosen: a snooze the engine cannot write keeps ringing. A quiet ring with only an in-memory re-ring could be lost
    // with the process; a ring that keeps sounding cannot.
    @Test
    fun snooze_whenTheEngineCannotWrite_keepsRinging() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        flaky.broken = true
        val controller = startService(ringIntent(token))

        command(controller, RingingService.intent(context, RingingService.ACTION_SNOOZE, token), 2)

        assertTrue(klaxon.playing)
        assertFalse(stoppedBySelf(controller))
    }

    @Test
    fun unconfirmedRing_neverTakesOverAConfirmedOne() = runTest(dispatcher) {
        val flaky = Flaky()
        newGraph(flaky)
        val first = save(label = "First")
        val second = save(label = "Second")
        jumpTo(tuesday)
        val controller = startService(ringIntent(Token(first, 0, tuesday)))
        assertEquals(first, graph.ringer.current.value?.token?.alarmId)

        // The engine hangs, and a stale fire for another alarm arrives: its fallback and its give-up both come.
        flaky.hung = true
        command(controller, ringIntent(Token(second, 0, tuesday.minus(Duration.ofDays(1)))), 2)
        advanceTimeBy(Duration.ofMinutes(1).toMillis())
        runCurrent()

        assertEquals(first, graph.ringer.current.value?.token?.alarmId)
        assertEquals(1, klaxon.starts)
        assertNull(missed(first))
    }

    @Test
    fun noSoundPlays_postsTheBackupThatRingsThroughTheSystem() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        klaxon.silent = true

        startService(ringIntent(Token(id, 0, tuesday)))

        assertNotNull(backup(id))
    }

    @Test
    fun klaxonThrows_postsTheBackup() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        klaxon.throws = true

        startService(ringIntent(Token(id, 0, tuesday)))

        assertNotNull(backup(id))
        assertEquals(Phase.RINGING, occurrence(id)!!.phase)
    }

    // A slow sound probe runs outside the service's lock, so a start command meanwhile still goes foreground at once.
    @Test
    fun slowSoundProbe_doesNotHoldUpAStartCommand() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)
        var service: RingingService? = null
        var finished = true
        var probed = false
        val probing = SoundSource(bundled) {
            probed = true
            service?.let { running ->
                val other = thread { running.onStartCommand(ringIntent(token), 0, 7) }
                other.join(2_000)
                finished = !other.isAlive
            }
            true
        }
        newGraph(sounds = probing, defaultSound = Uri.parse("content://settings/system/alarm_alert"))
        val controller = Robolectric.buildService(RingingService::class.java, ringIntent(token)).create()
        service = controller.get()
        controller.get().onStartCommand(ringIntent(token), 0, 1)
        runCurrent()

        assertTrue(klaxon.playing)
        assertTrue(probed)
        assertTrue("start command waited on the probe", finished)
    }

    // The receiver holds the device awake from the alarm until the service has its own lock, then lets go.
    @Test
    fun fireReceiverWakeLock_isHandedToTheService() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)

        FireReceiver().onReceive(context, Intent(context, FireReceiver::class.java).setData(AndroidScheduler.uri(token, "ring")))
        val received = ShadowPowerManager.getLatestWakeLock()
        assertTrue(received.isHeld)
        startService(shadowOf(context).nextStartedService)

        assertFalse(received.isHeld)
        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    @Test
    fun effects_becomeNotifications_andClearingKeepsMissed() = runTest(dispatcher) {
        val id = save(label = "Gym")
        val token = Token(id, 0, tuesday)

        // Clock 9.3's notices (docs/scratch/clock/ref 16, 19): title, "Sun 1:48 AM - Wake", "Dismiss alarm".
        graph.ringer.deliver(Effect.Upcoming(token))
        val upcoming = status(id)!!
        assertEquals(listOf("Dismiss alarm"), upcoming.actionTitles())
        assertEquals(RingNotifications.CHANNEL_UPCOMING, upcoming.channelId)
        assertEquals("Upcoming alarm", upcoming.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Tue 7:30 AM - Gym", upcoming.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        graph.ringer.deliver(Effect.Snoozed(token, tuesday.plus(Duration.ofMinutes(10))))
        val snoozed = status(id)!!
        assertEquals(listOf("Dismiss alarm"), snoozed.actionTitles())
        assertEquals(RingNotifications.CHANNEL_SNOOZED, snoozed.channelId)
        assertEquals("Snoozed alarm", snoozed.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Tue 7:40 AM - Gym", snoozed.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        // Dismissing a snooze is the Stop command, as before.
        assertEquals(ClockCommands.ACTION_STOP, shadowOf(snoozed.actions.single().actionIntent).savedIntent.action)
        graph.ringer.deliver(Effect.Missed(id, "Gym", tuesday))
        assertEquals("Tue 7:30 AM - Gym", missed(id)!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        graph.ringer.deliver(Effect.Missed(id, "", tuesday))
        assertEquals("Tue 7:30 AM", missed(id)!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())

        graph.ringer.deliver(Effect.ClearNotices(id))
        assertNull(status(id))
        assertNotNull(missed(id))
        for (channel in RingNotifications.CHANNELS) assertNotNull(channel, notifications.getNotificationChannel(channel))
        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            notifications.getNotificationChannel(RingNotifications.CHANNEL_RINGING).importance,
        )
        // As Clock's "Upcoming Alarms" and "Snoozed Alarms" (importance 3): shown on the lock screen, not silent-section;
        // without a sound of their own.
        for (channel in listOf(RingNotifications.CHANNEL_UPCOMING, RingNotifications.CHANNEL_SNOOZED)) {
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, notifications.getNotificationChannel(channel).importance)
            assertNull(notifications.getNotificationChannel(channel).sound)
        }
        // The old low-importance channel is gone.
        assertNull(notifications.getNotificationChannel("alarm_status"))
    }

    private fun ringNotice(controller: ServiceController<RingingService>) = shadowOf(controller.get()).lastForegroundNotification

    // Clock's heads-up (ref 18): the name (or "Alarm") as title, "Tue 7:30 AM" as text, Snooze then Stop.
    @Test
    fun ringNotification_looksLikeClocks() = runTest(dispatcher) {
        val id = save(label = "")
        jumpTo(tuesday)
        val controller = startService(ringIntent(Token(id, 0, tuesday)))

        val ring = ringNotice(controller)
        assertEquals("Alarm", ring.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Tue 7:30 AM", ring.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("Snooze", "Stop"), ring.actionTitles())
        assertNotNull(ring.fullScreenIntent)
    }

    // Engine check: a takeover with the ringing screen up showed the heads-up over it too. The screen shows the newer
    // ring by itself, so the notification's update must not alert again; with no screen up it must, to bring one.
    @Test
    fun takeover_alertsAgainOnlyWhenTheScreenIsNotShown() = runTest(dispatcher) {
        val first = save(label = "First")
        val second = save(label = "Second")
        val third = save(weekdays.copy(time = LocalTime.of(7, 31)), label = "Third")
        jumpTo(tuesday)
        val controller = startService(ringIntent(Token(first, 0, tuesday)))
        val onlyOnce = { ringNotice(controller).flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 }

        graph.ringer.screenShown = true
        command(controller, ringIntent(Token(second, 0, tuesday)), 2)
        assertEquals("Second", ringNotice(controller).extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(onlyOnce())

        // The same ring again (a repeated fire, an edit) never alerts again.
        graph.ringer.screenShown = false
        command(controller, ringIntent(Token(second, 0, tuesday)), 3)
        assertTrue(onlyOnce())

        val later = tuesday.plus(Duration.ofMinutes(1))
        jumpTo(later)
        command(controller, ringIntent(Token(third, 0, later)), 4)
        assertEquals("Third", ringNotice(controller).extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertFalse(onlyOnce())
    }

    // With notifications off there is no heads-up and no full-screen intent: the service opens the screen itself
    // (allowed as the home app, see ENGINE-CHECKS "Ring without notification permission"), once per ring.
    @Test
    fun withoutNotificationPermission_theServiceOpensTheScreen() = runTest(dispatcher) {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(false)
        val id = save()
        jumpTo(tuesday)
        val token = Token(id, 0, tuesday)

        val controller = startService(ringIntent(token))

        assertTrue(klaxon.playing)
        val opened = shadowOf(context).nextStartedActivity
        assertEquals(RingingActivity::class.java.name, opened.component?.className)
        assertEquals(token, AndroidScheduler.token(opened.data))
        command(controller, ringIntent(token), 2)
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test
    fun withNotifications_theSystemShowsTheScreen_notTheService() = runTest(dispatcher) {
        val id = save()
        jumpTo(tuesday)

        startService(ringIntent(Token(id, 0, tuesday)))

        assertTrue(klaxon.playing)
        assertNull(shadowOf(context).nextStartedActivity)
    }

    // A refused service start with no notifications to carry the backup: the screen, which starts the service from
    // the foreground, is opened directly.
    @Test
    fun refusedStartWithoutNotifications_opensTheScreenToStartIt() {
        shadowOf(notifications).setNotificationsEnabled(false)
        val refusing = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent) = throw ForegroundServiceStartNotAllowedException("not now")
        }
        val token = Token(3, 0, tuesday)

        assertFalse(RingingService.start(refusing, token))

        val opened = shadowOf(context).nextStartedActivity
        assertEquals(RingingActivity::class.java.name, opened.component?.className)
        assertEquals(RingingActivity.intent(context, token, start = true).data, opened.data)
    }

    // Review 11a: the ringing screen starts the service itself (openScreen = false). A refusal there still leaves the
    // backup ringing, and must not open another screen, which would start the service again in a loop.
    @Test
    fun refusedStartFromTheScreen_postsTheBackup_opensNothing() {
        shadowOf(notifications).setNotificationsEnabled(false)
        val refusing = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent) = throw ForegroundServiceStartNotAllowedException("not now")
        }
        val token = Token(3, 0, tuesday)

        assertFalse(RingingService.start(refusing, token, openScreen = false))

        assertNull(shadowOf(context).nextStartedActivity)
        assertNotNull(backup(3))
    }

    // The old low-importance status channel goes when the notifications are built, not before every post.
    @Test
    fun oldStatusChannel_isDeletedWhenTheNotificationsAreBuilt() {
        notifications.createNotificationChannel(android.app.NotificationChannel("alarm_status", "old", NotificationManager.IMPORTANCE_LOW))

        RingNotifications(context)

        assertNull(notifications.getNotificationChannel("alarm_status"))
    }
}
