package me.jhot.swiftcurrent.core.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SelectionRow::class, LaunchCountRow::class, EventAlarmRow::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class SwiftcurrentDatabase : RoomDatabase() {
    abstract fun usage(): UsageDao
    abstract fun eventAlarms(): EventAlarmDao

    companion object {
        fun open(context: Context): SwiftcurrentDatabase =
            Room.databaseBuilder(context.applicationContext, SwiftcurrentDatabase::class.java, "swiftcurrent.db").build()
    }
}
