package me.jhot.swiftcurrent.clock.store

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Outcome
import me.jhot.swiftcurrent.clock.Settings

interface AlarmStore {
    val alarms: Flow<List<Alarm>>
    val occurrences: Flow<List<Occurrence>>
    val settings: Flow<Settings>

    suspend fun alarm(id: Long): Alarm?

    suspend fun readAll(): List<Pair<Alarm, Occurrence?>>

    /**
     * Adds an alarm with id 0, else updates it and bumps its revision, leaving the occurrence alone. An alarm deleted
     * meanwhile is added again under a new id, so old tokens cannot match it. Returns the id.
     */
    suspend fun save(alarm: Alarm): Long

    /**
     * Writes what the engine decided, in one transaction, if the alarm's revision and occurrence are still [expected].
     * Otherwise, or if the alarm is gone, returns false and writes nothing, deletes included.
     *
     * Throws if the database stays locked by another writer. Nothing was compared then, so retry the call; it is not
     * a false. Also throws IllegalArgumentException if the outcome has a new or changed occurrence for another alarm or
     * revision. The expected one passed through unchanged is accepted, though a save may have left it a revision behind.
     */
    suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean

    /**
     * A save, made only if the alarm's revision and occurrence are still [expected]: so a change the alarm process
     * works out (a calendar follow) never overwrites the owner's edit made meanwhile. Bumps the revision and leaves
     * the occurrence, as [save] does. False, writing nothing, if the alarm changed or is gone. Throws like [apply].
     */
    suspend fun replace(id: Long, expected: Pair<Int, Occurrence?>, alarm: Alarm): Boolean

    /**
     * Adds an alarm from an old event alarm row, with [occurrence] (its alarm id is filled in) if given, in one
     * transaction. Once per [legacyId]: a second call adds nothing and returns the id the first one gave.
     */
    suspend fun importAlarm(legacyId: Long, alarm: Alarm, occurrence: Occurrence?): Long

    suspend fun delete(id: Long)

    suspend fun saveSettings(s: Settings)
}

/**
 * Every write runs in [withTransaction], which takes SQLite's write lock when it begins (immediate or stronger), so
 * another process cannot write between a comparison here and the write that depends on it.
 */
class RoomAlarmStore(private val db: ClockDatabase) : AlarmStore {
    private val dao = db.alarms()

    override val alarms: Flow<List<Alarm>> = dao.rows().map { rows -> rows.map { it.toAlarm() } }
    override val occurrences: Flow<List<Occurrence>> = dao.occurrences().map { rows -> rows.map { it.toOccurrence() } }
    override val settings: Flow<Settings> = dao.settings().map { it?.toSettings() ?: Settings() }

    override suspend fun alarm(id: Long): Alarm? = dao.row(id)?.toAlarm()

    override suspend fun readAll(): List<Pair<Alarm, Occurrence?>> = db.withTransaction {
        val occurrences = dao.readOccurrences().associateBy { it.alarmId }
        dao.readRows().map { it.toAlarm() to occurrences[it.id]?.toOccurrence() }
    }

    override suspend fun save(alarm: Alarm): Long = db.withTransaction {
        val stored = if (alarm.id == 0L) null else dao.row(alarm.id)
        if (stored == null) {
            dao.insert(alarm.copy(id = 0, revision = 0).toRow())
        } else {
            dao.update(alarm.copy(revision = stored.revision + 1).toRow(stored.legacyId))
            alarm.id
        }
    }

    override suspend fun apply(id: Long, expected: Pair<Int, Occurrence?>, outcome: Outcome): Boolean =
        db.withTransaction {
            val stored = dao.row(id)
            if (stored == null || stored.revision != expected.first ||
                dao.occurrence(id)?.toOccurrence() != expected.second
            ) {
                return@withTransaction false
            }
            outcome.occurrence?.takeIf { it != expected.second }?.let {
                require(it.alarmId == id && it.revision == stored.revision) {
                    "occurrence ${it.token} does not belong to alarm $id revision ${stored.revision}"
                }
            }
            val alarm = outcome.alarm
            if (alarm == null) {
                remove(id)
            } else {
                dao.update(alarm.copy(id = id, revision = stored.revision).toRow(stored.legacyId))
                val occurrence = outcome.occurrence
                if (occurrence == null) dao.deleteOccurrence(id) else dao.putOccurrence(occurrence.toRow())
            }
            true
        }

    override suspend fun replace(id: Long, expected: Pair<Int, Occurrence?>, alarm: Alarm): Boolean =
        db.withTransaction {
            val stored = dao.row(id)
            if (stored == null || stored.revision != expected.first ||
                dao.occurrence(id)?.toOccurrence() != expected.second
            ) {
                return@withTransaction false
            }
            dao.update(alarm.copy(id = id, revision = stored.revision + 1).toRow(stored.legacyId))
            true
        }

    override suspend fun importAlarm(legacyId: Long, alarm: Alarm, occurrence: Occurrence?): Long = db.withTransaction {
        dao.rowByLegacyId(legacyId)?.let { return@withTransaction it.id }
        val id = dao.insert(alarm.copy(id = 0, revision = 0).toRow(legacyId))
        occurrence?.let { dao.putOccurrence(it.copy(alarmId = id, revision = 0).toRow()) }
        id
    }

    override suspend fun delete(id: Long) = db.withTransaction { remove(id) }

    override suspend fun saveSettings(s: Settings) = dao.putSettings(s.toRow())

    private suspend fun remove(id: Long) {
        dao.delete(id)
        dao.deleteOccurrence(id)
    }
}
