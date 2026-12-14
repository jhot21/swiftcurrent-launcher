package me.jhot.swiftcurrent.core.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteTable
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec

@Database(
    entities = [SelectionRow::class, LaunchCountRow::class],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = DropEventAlarm::class),
    ],
)
abstract class SwiftcurrentDatabase : RoomDatabase() {
    abstract fun usage(): UsageDao

    companion object {
        fun open(context: Context): SwiftcurrentDatabase =
            Room.databaseBuilder(context.applicationContext, SwiftcurrentDatabase::class.java, "swiftcurrent.db").build()
    }
}

@DeleteTable(tableName = "event_alarm")
class DropEventAlarm : AutoMigrationSpec
