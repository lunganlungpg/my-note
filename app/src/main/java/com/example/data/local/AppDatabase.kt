package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [NoteEntity::class, PageEntity::class, CalendarItemEntity::class],
    version = 5,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun calendarItemDao(): CalendarItemDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private fun ensureCalligraphyColumn(db: SupportSQLiteDatabase) {
            var hasColumn = false
            db.query("PRAGMA table_info(note_pages)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0 && cursor.getString(nameIdx) == "calligraphyJson") {
                        hasColumn = true
                        break
                    }
                }
            }
            if (!hasColumn) {
                db.execSQL(
                    "ALTER TABLE note_pages ADD COLUMN calligraphyJson TEXT NOT NULL DEFAULT '[]'",
                )
            }
        }

        private fun ensureDailyDateColumn(db: SupportSQLiteDatabase) {
            var hasColumn = false
            db.query("PRAGMA table_info(notes)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0 && cursor.getString(nameIdx) == "dailyDateKey") {
                        hasColumn = true
                        break
                    }
                }
            }
            if (!hasColumn) {
                db.execSQL(
                    "ALTER TABLE notes ADD COLUMN dailyDateKey TEXT",
                )
            }
        }

        private fun ensureCalendarItemsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `calendar_items` (
                    `id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `dateKey` TEXT NOT NULL,
                    `timeMinutes` INTEGER,
                    `endTimeMinutes` INTEGER,
                    `kind` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `priority` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `reminderEnabled` INTEGER NOT NULL,
                    `reminderMinutesBefore` INTEGER NOT NULL,
                    `reminderAtMillis` INTEGER,
                    `linkedNoteId` TEXT,
                    `isCompleted` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_calendar_items_dateKey` ON `calendar_items` (`dateKey`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_calendar_items_linkedNoteId` ON `calendar_items` (`linkedNoteId`)",
            )
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
            }
        }

        private val MIGRATION_1_3 = object : Migration(1, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureDailyDateColumn(db)
            }
        }

        private val MIGRATION_2_4 = object : Migration(2, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
                ensureDailyDateColumn(db)
            }
        }

        private val MIGRATION_1_4 = object : Migration(1, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
                ensureDailyDateColumn(db)
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalendarItemsTable(db)
            }
        }

        private val MIGRATION_3_5 = object : Migration(3, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureDailyDateColumn(db)
                ensureCalendarItemsTable(db)
            }
        }

        private val MIGRATION_2_5 = object : Migration(2, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
                ensureDailyDateColumn(db)
                ensureCalendarItemsTable(db)
            }
        }

        private val MIGRATION_1_5 = object : Migration(1, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
                ensureDailyDateColumn(db)
                ensureCalendarItemsTable(db)
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "livemaths_notes.db",
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_1_3,
                        MIGRATION_3_4,
                        MIGRATION_2_4,
                        MIGRATION_1_4,
                        MIGRATION_4_5,
                        MIGRATION_3_5,
                        MIGRATION_2_5,
                        MIGRATION_1_5,
                    )
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
