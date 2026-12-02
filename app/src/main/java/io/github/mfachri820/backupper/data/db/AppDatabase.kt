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
    entities = [FileEntity::class, TrayItemEntity::class, TrashItemEntity::class, VerdictEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao
    abstract fun trayDao(): TrayDao
    abstract fun trashDao(): TrashDao
    abstract fun verdictDao(): VerdictDao
    abstract fun analysisDao(): AnalysisDao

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

        /** v3 (Phase 2): the Tray and the Trash. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tray_items` (
                        `fileId` INTEGER NOT NULL,
                        `action` TEXT NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`fileId`),
                        FOREIGN KEY(`fileId`) REFERENCES `files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trash_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `volumeId` TEXT NOT NULL,
                        `originalPath` TEXT NOT NULL,
                        `trashPath` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        `trashedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_trash_items_trashedAt` ON `trash_items` (`trashedAt`)")
            }
        }

        /** v4 (Phase 3): "reviewed" state and cached importance verdicts. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE files ADD COLUMN reviewedAt INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `verdicts` (
                        `fileId` INTEGER NOT NULL,
                        `label` TEXT NOT NULL,
                        `importance` REAL NOT NULL,
                        `category` TEXT,
                        `confidence` REAL NOT NULL,
                        `reasons` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `engineVersion` TEXT NOT NULL,
                        `fileSize` INTEGER NOT NULL,
                        `fileModifiedAt` INTEGER NOT NULL,
                        `computedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`fileId`),
                        FOREIGN KEY(`fileId`) REFERENCES `files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verdicts_label` ON `verdicts` (`label`)")
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
    }
}
