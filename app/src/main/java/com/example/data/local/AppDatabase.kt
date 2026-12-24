package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [NoteEntity::class, PageEntity::class],
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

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

        /**
         * v5: guarantee at most one daily note per date. Older builds could create duplicates
         * on rapid taps; keep the most recently updated one as the day's note and demote the
         * rest to regular notes (nothing is deleted), then add the unique index.
         * Avoids window functions: minSdk 24 ships SQLite 3.9, which lacks them.
         */
        private fun ensureUniqueDailyIndex(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                UPDATE notes SET dailyDateKey = NULL
                WHERE dailyDateKey IS NOT NULL AND EXISTS (
                    SELECT 1 FROM notes AS newer
                    WHERE newer.dailyDateKey = notes.dailyDateKey
                      AND (newer.updatedAt > notes.updatedAt
                        OR (newer.updatedAt = notes.updatedAt AND newer.id > notes.id))
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_notes_dailyDateKey` ON `notes` (`dailyDateKey`)",
            )
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureCalligraphyColumn(db)
                ensureDailyDateColumn(db)
                ensureUniqueDailyIndex(db)
            }
        }

        private fun addColumnIfMissing(db: SupportSQLiteDatabase, table: String, column: String, definition: String) {
            db.query("PRAGMA table_info($table)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIndex) == column) return
                }
            }
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
        }

        /** v6 (app 8.0): compact ink, trash, pinned notes, last-open page and text search. Nothing is rewritten. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "notes", "isPinned", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "notes", "lastPageIndex", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "notes", "deletedAt", "INTEGER")
                addColumnIfMissing(db, "notes", "trashedDailyKey", "TEXT")
                addColumnIfMissing(db, "note_pages", "ink", "BLOB")
                addColumnIfMissing(db, "note_pages", "coordSpace", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "note_pages", "searchText", "TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Every supported upgrade path; Room chains them (e.g. 1 -> 4 -> 5 -> 6). */
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_1_3,
            MIGRATION_3_4,
            MIGRATION_2_4,
            MIGRATION_1_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
        )

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "livemaths_notes.db",
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
