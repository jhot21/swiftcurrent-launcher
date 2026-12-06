package me.jhot.swiftcurrent.clock.store

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarm ORDER BY id")
    fun rows(): Flow<List<AlarmRow>>

    @Query("SELECT * FROM alarm ORDER BY id")
    suspend fun readRows(): List<AlarmRow>

    @Query("SELECT * FROM alarm WHERE id = :id")
    suspend fun row(id: Long): AlarmRow?

    @Query("SELECT * FROM alarm WHERE legacyId = :legacyId")
    suspend fun rowByLegacyId(legacyId: Long): AlarmRow?

    @Insert
    suspend fun insert(row: AlarmRow): Long

    @Update
    suspend fun update(row: AlarmRow)

    @Query("DELETE FROM alarm WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM occurrence ORDER BY alarmId")
    fun occurrences(): Flow<List<OccurrenceRow>>

    @Query("SELECT * FROM occurrence ORDER BY alarmId")
    suspend fun readOccurrences(): List<OccurrenceRow>

    @Query("SELECT * FROM occurrence WHERE alarmId = :alarmId")
    suspend fun occurrence(alarmId: Long): OccurrenceRow?

    @Upsert
    suspend fun putOccurrence(row: OccurrenceRow)

    @Query("DELETE FROM occurrence WHERE alarmId = :alarmId")
    suspend fun deleteOccurrence(alarmId: Long)

    @Query("SELECT * FROM settings WHERE id = 0")
    fun settings(): Flow<SettingsRow?>

    @Upsert
    suspend fun putSettings(row: SettingsRow)
}
