package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [QuietZoneEntity::class, ZoneEventEntity::class],
    version = 3,
    exportSchema = false
)
abstract class QuietZoneDatabase : RoomDatabase() {
    abstract fun quietZoneDao(): QuietZoneDao
    abstract fun zoneEventDao(): ZoneEventDao

    companion object {
        @Volatile
        private var instance: QuietZoneDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE quiet_zones ADD COLUMN scheduleEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE quiet_zones ADD COLUMN activeDaysMask INTEGER NOT NULL DEFAULT 127")
                db.execSQL("ALTER TABLE quiet_zones ADD COLUMN startMinutes INTEGER NOT NULL DEFAULT 540")
                db.execSQL("ALTER TABLE quiet_zones ADD COLUMN endMinutes INTEGER NOT NULL DEFAULT 1020")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE quiet_zones ADD COLUMN muteMediaVolume INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE quiet_zones ADD COLUMN vibrateMode INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): QuietZoneDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    QuietZoneDatabase::class.java,
                    "quiet_zone.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
