package me.jhot.swiftcurrent.clock.store

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Event
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Lifecycle
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Outcome
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.SILENT
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.VolumeButtons
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AlarmStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: ClockDatabase
    private lateinit var store: AlarmStore

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, ClockDatabase::class.java).build()
        store = RoomAlarmStore(db)
    }

    @After
    fun close() = db.close()

    private val time = LocalTime.of(7, 30)
    private val date = LocalDate.of(2026, 12, 7)

    // Sub-millisecond on purpose: a snooze is "now plus", and the comparison in apply is exact.
    private val at = Instant.parse("2026-12-07T07:30:00.123456789Z")
    private val link = EventLink(OccurrenceKey(5, 1_000), calendarId = 2, title = "Dentist", start = at)

    private fun alarm(rule: Rule = Rule.Once(time, date)) = Alarm(0, rule, "Up", enabled = true)

    private fun occurrence(id: Long, revision: Int = 0) =
        Occurrence(id, revision, at, Phase.WAITING, ringsAt = at)

    private suspend fun saved(rule: Rule = Rule.Once(time, date)): Alarm = store.alarm(store.save(alarm(rule)))!!

    /** An alarm with a stored occurrence. */
    private suspend fun scheduled(): Pair<Alarm, Occurrence> {
        val alarm = saved()
        val occurrence = occurrence(alarm.id)
        assertTrue(store.apply(alarm.id, 0 to null, Outcome(alarm, occurrence, emptyList())))
        return alarm to occurrence
    }

    private suspend fun assertRoundTrip(rule: Rule) {
        val alarm = alarm(rule).copy(vibrate = false, ringtone = SILENT, dropped = true, enabled = false)
        val id = store.save(alarm)
        assertEquals(alarm.copy(id = id), store.alarm(id))
    }

    @Test
    fun roundTrip_once() = runTest { assertRoundTrip(Rule.Once(time, date)) }

    @Test
    fun roundTrip_weekly() = runTest {
        assertRoundTrip(Rule.Weekly(time, setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)))
        assertRoundTrip(Rule.Weekly(time, DayOfWeek.entries.toSet(), pause = date..date.plusDays(3)))
        assertRoundTrip(Rule.Weekly(time, emptySet()))
    }

    @Test
    fun roundTrip_eventOffset() = runTest {
        assertRoundTrip(Rule.EventOffset(15, link))
        assertRoundTrip(Rule.EventOffset(0, link.copy(key = OccurrenceKey(5, null), title = null)))
    }

    @Test
    fun roundTrip_eventFixed() = runTest { assertRoundTrip(Rule.EventFixed(at, link)) }

    @Test
    fun roundTrip_occurrence() = runTest {
        val alarm = saved()
        val occurrence = Occurrence(alarm.id, 0, at, Phase.SNOOZED, at.plusSeconds(60), at.plusSeconds(90), at.minusSeconds(90))
        assertTrue(store.apply(alarm.id, 0 to null, Outcome(alarm, occurrence, emptyList())))

        assertEquals(listOf(alarm to occurrence), store.readAll())
        assertEquals(listOf(occurrence), store.occurrences.first())
        assertEquals(listOf(alarm), store.alarms.first())
    }

    @Test
    fun settings_defaultUntilSaved() = runTest {
        assertEquals(Settings(), store.settings.first())
        val settings = Settings(
            Duration.ofMinutes(1), Duration.ofMinutes(2), Duration.ZERO, VolumeButtons.STOP, DayOfWeek.MONDAY,
        )
        store.saveSettings(settings)
        assertEquals(settings, store.settings.first())
    }

    @Test
    fun save_bumpsRevision() = runTest {
        val (alarm, occurrence) = scheduled()
        assertEquals(0, alarm.revision)

        assertEquals(alarm.id, store.save(alarm.copy(label = "Later")))
        // A second save from the same stale copy still moves forward.
        store.save(alarm.copy(label = "Latest"))

        assertEquals(alarm.copy(label = "Latest", revision = 2), store.alarm(alarm.id))
        assertEquals(listOf(occurrence), store.occurrences.first())
    }

    @Test
    fun save_ofADeletedAlarm_addsItUnderANewId() = runTest {
        val alarm = saved()
        store.delete(alarm.id)

        val id = store.save(alarm.copy(label = "Kept"))

        assertTrue(id != alarm.id)
        assertEquals(listOf(alarm.copy(id = id, label = "Kept")), store.alarms.first())
    }

    @Test
    fun save_keepsTheLegacyId_whichIsUnique() = runTest {
        val row = alarm().toRow(legacyId = 9)
        val id = db.alarms().insert(row)

        store.save(store.alarm(id)!!.copy(label = "Edited"))
        assertTrue(store.apply(id, 1 to null, Outcome(store.alarm(id), occurrence(id, 1), emptyList())))

        assertEquals(9L, db.alarms().row(id)!!.legacyId)
        assertTrue(runCatching { db.alarms().insert(row) }.isFailure)
    }

    @Test
    fun delete_removesOccurrence() = runTest {
        val (alarm, _) = scheduled()

        store.delete(alarm.id)

        assertNull(store.alarm(alarm.id))
        assertEquals(emptyList<Occurrence>(), store.occurrences.first())
    }

    @Test
    fun apply_writesTheOccurrence_withoutBumpingTheRevision() = runTest {
        val (alarm, occurrence) = scheduled()
        val ringing = occurrence.copy(phase = Phase.RINGING, deadline = at.plusSeconds(300))

        assertTrue(store.apply(alarm.id, 0 to occurrence, Outcome(alarm, ringing, emptyList())))
        assertEquals(listOf(alarm to ringing), store.readAll())

        assertTrue(store.apply(alarm.id, 0 to ringing, Outcome(alarm, null, emptyList())))
        assertEquals(listOf(alarm to null), store.readAll())
    }

    @Test
    fun apply_withNoAlarm_deletesBoth() = runTest {
        val (alarm, occurrence) = scheduled()

        assertTrue(store.apply(alarm.id, 0 to occurrence, Outcome(null, null, emptyList())))

        assertEquals(emptyList<Pair<Alarm, Occurrence?>>(), store.readAll())
        assertEquals(emptyList<Occurrence>(), store.occurrences.first())
    }

    @Test
    fun apply_afterInterleavedSave_returnsFalse_andKeepsNewAlarm() = runTest {
        val (alarm, occurrence) = scheduled()
        store.save(alarm.copy(label = "New"))

        assertFalse(store.apply(alarm.id, 0 to occurrence, Outcome(null, null, emptyList())))
        assertFalse(store.apply(alarm.id, 0 to occurrence, Outcome(alarm, null, emptyList())))

        assertEquals(listOf(alarm.copy(label = "New", revision = 1) to occurrence), store.readAll())
    }

    @Test
    fun importAlarm_isOncePerLegacyId_withItsOccurrence() = runTest {
        val first = store.importAlarm(4, alarm(), occurrence(0))
        val again = store.importAlarm(4, alarm().copy(label = "Other"), null)

        assertEquals(first, again)
        assertEquals(listOf(alarm().copy(id = first) to occurrence(first)), store.readAll())
        assertEquals(4L, db.alarms().row(first)!!.legacyId)
    }

    @Test
    fun replace_bumpsRevision_andKeepsTheOccurrence() = runTest {
        val (alarm, occurrence) = scheduled()

        assertTrue(store.replace(alarm.id, 0 to occurrence, alarm.copy(label = "Followed")))

        assertEquals(listOf(alarm.copy(label = "Followed", revision = 1) to occurrence), store.readAll())
    }

    @Test
    fun replace_afterInterleavedSave_returnsFalse_andKeepsTheSave() = runTest {
        val (alarm, occurrence) = scheduled()
        store.save(alarm.copy(label = "Mine"))

        assertFalse(store.replace(alarm.id, 0 to occurrence, alarm.copy(label = "Followed")))
        assertFalse(store.replace(alarm.id + 1, 0 to null, alarm.copy(label = "Followed")))

        assertEquals(listOf(alarm.copy(label = "Mine", revision = 1) to occurrence), store.readAll())
    }

    @Test
    fun apply_afterInterleavedDisable_doesNotReenable() = runTest {
        val (alarm, occurrence) = scheduled()
        store.save(alarm.copy(enabled = false))

        assertFalse(store.apply(alarm.id, 0 to occurrence, Outcome(alarm, occurrence, emptyList())))

        assertFalse(store.alarm(alarm.id)!!.enabled)
    }

    @Test
    fun apply_afterTheOccurrenceMoved_returnsFalse() = runTest {
        val (alarm, occurrence) = scheduled()
        val snoozed = occurrence.copy(phase = Phase.SNOOZED, ringsAt = at.plusNanos(1))
        assertTrue(store.apply(alarm.id, 0 to occurrence, Outcome(alarm, snoozed, emptyList())))

        assertFalse(store.apply(alarm.id, 0 to occurrence, Outcome(null, null, emptyList())))
        assertFalse(store.apply(alarm.id, 0 to null, Outcome(alarm, occurrence, emptyList())))

        assertEquals(listOf(alarm to snoozed), store.readAll())
    }

    @Test
    fun apply_toADeletedAlarm_returnsFalse_andDoesNotRestoreIt() = runTest {
        val alarm = saved()
        store.delete(alarm.id)

        assertFalse(store.apply(alarm.id, 0 to null, Outcome(alarm, occurrence(alarm.id), emptyList())))

        assertEquals(emptyList<Pair<Alarm, Occurrence?>>(), store.readAll())
        assertEquals(emptyList<Occurrence>(), store.occurrences.first())
    }

    @Test
    fun apply_rejectsAnOccurrenceOfAnotherAlarmOrRevision() = runTest {
        val (alarm, occurrence) = scheduled()

        for (wrong in listOf(occurrence.copy(alarmId = alarm.id + 1), occurrence.copy(revision = 1))) {
            val result = runCatching { store.apply(alarm.id, 0 to occurrence, Outcome(alarm, wrong, emptyList())) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }

        assertEquals(listOf(alarm to occurrence), store.readAll())
        assertEquals(listOf(occurrence), store.occurrences.first())
    }

    // Between a save and the next Recompute the stored occurrence is a revision behind, and a stale event passes it
    // through unchanged.
    @Test
    fun apply_acceptsTheStoredOccurrenceUnchanged_afterASave() = runTest {
        val (alarm, occurrence) = scheduled()
        store.save(alarm.copy(label = "New"))
        val edited = store.alarm(alarm.id)!!
        val outcome = Lifecycle.step(
            edited, occurrence, Event.Stop(occurrence.token), at, ZoneOffset.UTC, Settings(),
        )
        assertEquals(Outcome(edited, occurrence, emptyList()), outcome)

        assertTrue(store.apply(alarm.id, 1 to occurrence, outcome))

        assertEquals(listOf(edited to occurrence), store.readAll())
    }

    @Test
    fun database_livesInDeviceProtectedStorage() = runTest {
        val onDisk = ClockDatabase.open(context)
        try {
            RoomAlarmStore(onDisk).save(alarm())

            val path = onDisk.openHelper.writableDatabase.path
            val protected = context.createDeviceProtectedStorageContext().getDatabasePath("clock.db")
            assertEquals(protected.absolutePath, path)
            assertTrue(protected.absolutePath != context.getDatabasePath("clock.db").absolutePath)
        } finally {
            onDisk.close()
        }
    }
}
