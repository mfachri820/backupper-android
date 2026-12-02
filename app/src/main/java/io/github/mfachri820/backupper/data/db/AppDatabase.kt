package io.github.mfachri820.backupper.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The phone-side database. Schema changes MUST ship with a migration
 * (never fallbackToDestructiveMigration): the Tray and the Trash restore index live here.
 */
@Database(
    entities = [FileEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao

    companion object {
        const val NAME = "backupper.db"

        /** v2 (Phase 1): parentPath for folder browsing, isFavorite from MediaStore. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE files ADD COLUMN parentPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE files ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_files_volumeId_parentPath ON files (volumeId, parentPath)",
                )
                // Phase 0 never wrote rows, but backfill anyway so the column is always correct.
                db.execSQL(
                    """
                    UPDATE files SET parentPath = CASE
                        WHEN instr(relativePath, '/') = 0 THEN ''
                        ELSE substr(relativePath, 1, length(relativePath) - length(name) - 1)
                    END
                    """.trimIndent(),
                )
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2)
    }
}
