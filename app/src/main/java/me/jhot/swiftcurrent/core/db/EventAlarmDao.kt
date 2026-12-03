package me.jhot.swiftcurrent.core.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface EventAlarmDao {
    @Query("SELECT * FROM event_alarm ORDER BY id")
    fun all(): Flow<List<EventAlarmRow>>

    @Query("SELECT * FROM event_alarm ORDER BY id")
    suspend fun read(): List<EventAlarmRow>

    /** The new row's id, or -1 when an existing row was updated. */
    @Upsert
    suspend fun upsert(row: EventAlarmRow): Long

    @Query("DELETE FROM event_alarm WHERE id = :id")
    suspend fun delete(id: Long)
}
