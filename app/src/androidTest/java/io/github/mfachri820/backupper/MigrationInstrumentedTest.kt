package io.github.mfachri820.backupper

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.mfachri820.backupper.data.db.AppDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every schema version migrates to the latest without losing the Tray or Trash (CLAUDE.md:
 * migrations are mandatory). Uses the exported schema JSON from app/schemas.
 */
@RunWith(AndroidJUnit4::class)
class MigrationInstrumentedTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migrateFromEveryVersionToLatest() {
        for (start in 1 until LATEST) {
            val name = "migration-test-$start"
            helper.createDatabase(name, start).close()
            helper.runMigrationsAndValidate(name, LATEST, true, *AppDatabase.ALL_MIGRATIONS).close()
        }
    }

    @Test
    fun trayAndTrashSurviveLaterMigrations() {
        val name = "migration-data"
        helper.createDatabase(name, 3).apply {
            execSQL(
                "INSERT INTO files (id, volumeId, relativePath, parentPath, name, extension, mimeType, kind, sizeBytes, modifiedAt, " +
                    "isHidden, isLocked, isFavorite, firstSeenAt, lastSeenScanId) VALUES (1, 'primary', 'a/b.jpg', 'a', 'b.jpg', 'jpg', " +
                    "NULL, 'IMAGE', 10, 1, 0, 0, 0, 1, 1)",
            )
            execSQL("INSERT INTO tray_items (fileId, `action`, addedAt) VALUES (1, 'DELETE', 5)")
            execSQL(
                "INSERT INTO trash_items (volumeId, originalPath, trashPath, name, sizeBytes, kind, modifiedAt, trashedAt) " +
                    "VALUES ('primary', 'x/y.png', '.backupper-trash/1-1-y.png', 'y.png', 3, 'IMAGE', 1, 2)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, LATEST, true, *AppDatabase.ALL_MIGRATIONS)
        db.query("SELECT COUNT(*) FROM tray_items").use { c -> c.moveToFirst(); check(c.getInt(0) == 1) }
        db.query("SELECT originalPath FROM trash_items").use { c -> c.moveToFirst(); check(c.getString(0) == "x/y.png") }
        db.close()
    }

    private companion object {
        const val LATEST = 7
    }
}
