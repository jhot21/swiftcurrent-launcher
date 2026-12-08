package me.jhot.swiftcurrent.clock.events

import android.content.Context
import android.database.sqlite.SQLiteCantOpenDatabaseException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Effect
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.engine.AlarmEngine
import me.jhot.swiftcurrent.clock.engine.FakeScheduler
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.clock.store.ClockDatabase
import me.jhot.swiftcurrent.clock.store.RoomAlarmStore
import me.jhot.swiftcurrent.core.db.EventAlarmDao
import me.jhot.swiftcurrent.core.db.EventAlarmRow
import me.jhot.swiftcurrent.core.db.SwiftcurrentDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/** Moving the Clock-handoff rows into the alarm store, once and without losing one. */
@RunWith(RobolectricTestRunner::class)
class ImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("America/Denver")
    private lateinit var oldDb: SwiftcurrentDatabase
    private lateinit var clockDb: ClockDatabase
    private lateinit var old: EventAlarmDao
    private lateinit var store: AlarmStore

    @Volatile private var unlocked = true
    private val notified = CopyOnWriteArrayList<Pair<Long, String>>()

    /** Whether a notification can be shown; when not, the still-in-Clock one is not posted. */
    @Volatile private var canNotify = true
    private var reconciles = 0

    private val now = Instant.parse("2026-12-07T17:00:00Z")
    private val start = now.plus(Duration.ofHours(5))
    private val at = start.minus(Duration.ofMinutes(60))

    @Before
    fun open() {
        oldDb = Room.inMemoryDatabaseBuilder(context, SwiftcurrentDatabase::class.java).build()
        clockDb = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java).build()
        old = oldDb.eventAlarms()
        store = RoomAlarmStore(clockDb)
    }

    @After
    fun close() {
        oldDb.close()
        clockDb.close()
    }

    private fun import(dao: EventAlarmDao = old, store: AlarmStore = this.store) =
        Import(dao, store, { unlocked }, "Event", { id, label -> canNotify.also { if (it) notified += id to label } }, { reconciles++ })

    private suspend fun seed(
        state: String,
        at: Instant = this.at,
        minutes: Int? = 60,
        title: String? = "Standup",
        start: Instant = this.start,
        label: String = "Standup (Mon, Dec 7, 3:00 PM)",
    ): Long = old.upsert(
        EventAlarmRow(
            seriesId = 7, instanceMs = null, calendarId = 1, title = title, eventStart = start.toEpochMilli(),
            ruleMinutes = minutes, ruleAt = if (minutes == null) at.toEpochMilli() else null, at = at.toEpochMilli(),
            label = label, state = state, reason = if (state == "REMOVE") "CANCELLED" else null,
        ),
    )

    private val link = EventLink(OccurrenceKey(7, null), 1, "Standup", start)

    @Test
    fun waitingAndDroppedRows_imported() = runTest {
        seed("WAITING")
        seed("DROPPED", minutes = null, at = now.minusSeconds(600))

        import().run()

        val alarms = store.readAll().map { it.first.copy(id = 0) }
        assertEquals(
            listOf(
                Alarm(0, Rule.EventOffset(60, link), "Standup", enabled = true),
                Alarm(0, Rule.EventFixed(now.minusSeconds(600), link), "Standup", enabled = true, dropped = true),
            ),
            alarms,
        )
        assertEquals(emptyList<EventAlarmRow>(), old.read())
        assertEquals(1, reconciles)
    }

    @Test
    fun waitingRow_getsOccurrenceAtOldTime() = runTest {
        // An untitled event, at a time the new rule would not compute today: the stored instant stands.
        seed("WAITING", title = null)

        import().run()

        val (alarm, occ) = store.readAll().single()
        assertEquals("Event", alarm.label)
        assertEquals(Occurrence(alarm.id, 0, at, Phase.WAITING, at), occ)
    }

    @Test
    fun overdueWithinSilence_ringsAfterImport() = runTest {
        seed("WAITING", at = now.minus(Duration.ofMinutes(2)), start = now.plus(Duration.ofMinutes(58)))
        import().run()

        val effects = engineRecompute()

        assertTrue(effects.any { it is Effect.StartRinging })
        assertEquals(Phase.RINGING, store.readAll().single().second!!.phase)
    }

    @Test
    fun overdueBeyondSilence_reportedMissed() = runTest {
        seed("WAITING", at = now.minus(Duration.ofHours(1)), start = now)
        import().run()

        val effects = engineRecompute()

        assertTrue(effects.any { it is Effect.Missed })
        assertTrue(effects.none { it is Effect.StartRinging })
        assertTrue(store.readAll().isEmpty())
    }

    private suspend fun engineRecompute(): List<Effect> {
        val effects = CopyOnWriteArrayList<Effect>()
        AlarmEngine(store, FakeScheduler(), { effects += it }, { now }, { zone }, FakeAlarmCalendar(), { true }, "Event").recomputeAll()
        return effects
    }

    @Test
    fun inClockRows_notImported() = runTest {
        seed("IN_CLOCK")

        import().run()

        assertTrue(store.readAll().isEmpty())
        assertEquals(emptyList<EventAlarmRow>(), old.read())
        assertTrue(notified.isEmpty())
    }

    @Test
    fun removeRows_notifyUser() = runTest {
        val id = seed("REMOVE")

        import().run()

        assertEquals(listOf(id to "Standup (Mon, Dec 7, 3:00 PM)"), notified.toList())
        assertTrue(store.readAll().isEmpty())
        assertEquals(emptyList<EventAlarmRow>(), old.read())
    }

    @Test
    fun removeRow_keptUntilTheOwnerCanBeTold() = runTest {
        val id = seed("REMOVE")
        canNotify = false

        import().run()
        assertEquals(listOf(id), old.read().map { it.id })
        assertTrue(notified.isEmpty())

        canNotify = true
        import().run()
        assertEquals(listOf(id to "Standup (Mon, Dec 7, 3:00 PM)"), notified.toList())
        assertEquals(emptyList<EventAlarmRow>(), old.read())
    }

    @Test
    fun runTwice_noDuplicates() = runTest {
        val id = seed("WAITING")
        // A first run that saved but died before deleting the old row.
        store.importAlarm(id, Alarm(0, Rule.EventOffset(60, link), "Standup", true), Occurrence(0, 0, at, Phase.WAITING, at))

        import().run()
        import().run()

        assertEquals(1, store.readAll().size)
        assertEquals(emptyList<EventAlarmRow>(), old.read())
    }

    @Test
    fun failedSave_keepsOldRow() = runTest {
        seed("WAITING")
        val failing = object : AlarmStore by store {
            override suspend fun importAlarm(legacyId: Long, alarm: Alarm, occurrence: Occurrence?): Long =
                throw IllegalStateException("disk full")
        }

        import(store = failing).run()

        assertEquals(1, old.read().size)
        assertTrue(store.readAll().isEmpty())

        import().run()
        assertEquals(1, store.readAll().size)
        assertEquals(emptyList<EventAlarmRow>(), old.read())
    }

    @Test
    fun locked_doesNothing() = runTest {
        seed("WAITING")
        unlocked = false
        var touched = false
        val watching = object : EventAlarmDao by old {
            override suspend fun read(): List<EventAlarmRow> {
                touched = true
                return old.read()
            }
        }

        import(dao = watching).run()

        assertTrue(!touched)
        assertTrue(store.readAll().isEmpty())
        assertEquals(0, reconciles)
    }

    @Test
    fun openFailure_retriesNextTrigger() = runTest {
        seed("WAITING")
        var fail = true
        val flaky = object : EventAlarmDao by old {
            override fun all(): Flow<List<EventAlarmRow>> = old.all()
            override suspend fun read(): List<EventAlarmRow> {
                if (fail) throw SQLiteCantOpenDatabaseException("cannot open")
                return old.read()
            }
        }
        val import = import(dao = flaky)

        import.run()
        assertTrue(store.readAll().isEmpty())
        assertEquals(1, old.read().size)

        fail = false
        import.run()
        assertEquals(1, store.readAll().size)
    }

    @Test
    fun updateBeforeUnlock_importsAfterUnlock() = runTest {
        seed("WAITING")
        val import = import()
        unlocked = false
        // MY_PACKAGE_REPLACED arrived before the first unlock.
        import.run()
        assertTrue(store.readAll().isEmpty())

        // BOOT_COMPLETED, or the launcher starting, after the unlock.
        unlocked = true
        import.run()
        assertEquals(1, store.readAll().size)
        assertEquals(emptyList<EventAlarmRow>(), old.read())
    }

    @Test
    fun recomputeAfterImport_keepsTheOldTime() = runTest {
        seed("WAITING")
        import().run()
        engineRecompute()
        val (alarm, occ) = store.readAll().single()
        assertEquals(Occurrence(alarm.id, 0, at, Phase.WAITING, at), occ)
    }
}
