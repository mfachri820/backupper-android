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
    entities = [
        FileEntity::class,
        TrayItemEntity::class,
        TrashItemEntity::class,
        VerdictEntity::class,
        DriveEntity::class,
        ManifestRecordEntity::class,
        BackupRunEntity::class,
        DecisionEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao
    abstract fun trayDao(): TrayDao
    abstract fun trashDao(): TrashDao
    abstract fun verdictDao(): VerdictDao
    abstract fun analysisDao(): AnalysisDao
    abstract fun backupDao(): BackupDao
    abstract fun decisionDao(): DecisionDao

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

        /** v5 (Phase 4): paired drives, backup manifest mirror, run history. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `drives` (
                        `driveId` TEXT NOT NULL,
                        `volumeUuid` TEXT,
                        `label` TEXT NOT NULL,
                        `treeUri` TEXT,
                        `deviceFolder` TEXT NOT NULL,
                        `pairedAt` INTEGER NOT NULL,
                        `lastBackupAt` INTEGER,
                        PRIMARY KEY(`driveId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `manifest` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `driveId` TEXT NOT NULL,
                        `sourceVolumeId` TEXT NOT NULL,
                        `sourcePath` TEXT NOT NULL,
                        `destPath` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        `hash` TEXT NOT NULL,
                        `backedUpAt` INTEGER NOT NULL,
                        `deviceId` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_manifest_driveId_sourceVolumeId_sourcePath` ON `manifest` (`driveId`, `sourceVolumeId`, `sourcePath`)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_manifest_sourceVolumeId_sourcePath` ON `manifest` (`sourceVolumeId`, `sourcePath`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backup_runs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `driveId` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `finishedAt` INTEGER,
                        `outcome` TEXT,
                        `totalItems` INTEGER NOT NULL,
                        `copied` INTEGER NOT NULL,
                        `copiedBytes` INTEGER NOT NULL,
                        `skipped` INTEGER NOT NULL,
                        `verified` INTEGER NOT NULL,
                        `removed` INTEGER NOT NULL,
                        `failed` INTEGER NOT NULL,
                        `failures` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /** v6 (Phase 5): decision log for learning and stats. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `decisions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `fileId` INTEGER,
                        `parentPath` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `suggested` TEXT,
                        `decision` TEXT NOT NULL,
                        `decidedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_decisions_parentPath_kind` ON `decisions` (`parentPath`, `kind`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_decisions_fileId` ON `decisions` (`fileId`)")
            }
        }

        /** v7 (Phase 6): photo sharpness and brightness for the blurry/dark group. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE files ADD COLUMN sharpness REAL")
                db.execSQL("ALTER TABLE files ADD COLUMN brightness REAL")
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
    }
}
