package me.jhot.swiftcurrent.clock.store

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [AlarmRow::class, OccurrenceRow::class, SettingsRow::class], version = 1, exportSchema = true)
abstract class ClockDatabase : RoomDatabase() {
    abstract fun alarms(): AlarmDao

    companion object {
        /**
         * Device-protected, so alarms can be read and rung after a reboot before the first unlock. Shared by two
         * processes, hence the multi-instance invalidation.
         */
        fun open(context: Context): ClockDatabase =
            // Not applicationContext on the result: that would lead back to credential-protected storage.
            Room.databaseBuilder(context.createDeviceProtectedStorageContext(), ClockDatabase::class.java, "clock.db")
                .enableMultiInstanceInvalidation()
                .build()
    }
}
