package io.github.mfachri820.backupper.backup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.data.db.ManifestRecordEntity
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The manifest (brief 7.3 step 5): Room on the phone is the live copy the engine checkpoints
 * into; after each run it is exported to `/Backupper/.backupper/manifest.db` (SQLite) on the
 * drive, and imported back when a drive is paired (e.g. after resetting the phone).
 */
@Singleton
class ManifestRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BackupDao,
) : ManifestStore {

    override suspend fun find(driveId: String, sourceVolumeId: String, sourcePath: String): ManifestEntry? =
        dao.manifestEntry(driveId, sourceVolumeId, sourcePath)?.toEntry()

    override suspend fun record(entry: ManifestEntry) {
        val existing = dao.manifestEntry(entry.driveId, entry.sourceVolumeId, entry.sourcePath)
        dao.upsertManifest(listOf(entry.toEntity(existing?.id ?: 0)))
    }

    /** Writes the drive's manifest to the drive: temp file → .part → fsync → swap. */
    suspend fun exportTo(target: BackupTarget, driveId: String) {
        val rows = dao.manifestFor(driveId)
        val tmp = File(context.cacheDir, "manifest-export.db")
        tmp.delete()
        SQLiteDatabase.openOrCreateDatabase(tmp, null).use { db ->
            db.execSQL(CREATE_SQL)
            db.beginTransaction()
            try {
                for (r in rows) {
                    db.insert(
                        "manifest",
                        null,
                        ContentValues().apply {
                            put("driveId", r.driveId)
                            put("sourceVolumeId", r.sourceVolumeId)
                            put("sourcePath", r.sourcePath)
                            put("destPath", r.destPath)
                            put("sizeBytes", r.sizeBytes)
                            put("modifiedAt", r.modifiedAt)
                            put("hash", r.hash)
                            put("backedUpAt", r.backedUpAt)
                            put("deviceId", r.deviceId)
                        },
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        val path = DriveRepository.MANIFEST_PATH
        val part = FatNames.partPathFor(path)
        val backup = "$path.bak"
        target.mkdirs(path.substringBeforeLast('/'))
        target.delete(part)
        target.openOutput(part).use { out ->
            tmp.inputStream().use { input ->
                val buf = ByteArray(1024 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            out.sync()
        }
        // Our own metadata file: keep the previous one as .bak until the new one is in place.
        target.delete(backup)
        if (target.exists(path)) target.rename(path, backup)
        target.rename(part, path)
        target.delete(backup)
        tmp.delete()
    }

    /** Imports `manifest.db` from a drive (if any) into Room for [driveId]. */
    suspend fun importFrom(target: BackupTarget, driveId: String): Int {
        if (!target.exists(DriveRepository.MANIFEST_PATH)) return 0
        val tmp = File(context.cacheDir, "manifest-import.db")
        target.openInput(DriveRepository.MANIFEST_PATH).use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val rows = ArrayList<ManifestRecordEntity>()
        SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT driveId, sourceVolumeId, sourcePath, destPath, sizeBytes, modifiedAt, hash, backedUpAt, deviceId FROM manifest WHERE driveId = ?",
                arrayOf(driveId),
            ).use { c ->
                while (c.moveToNext()) {
                    rows += ManifestRecordEntity(
                        driveId = c.getString(0),
                        sourceVolumeId = c.getString(1),
                        sourcePath = c.getString(2),
                        destPath = c.getString(3),
                        sizeBytes = c.getLong(4),
                        modifiedAt = c.getLong(5),
                        hash = c.getString(6),
                        backedUpAt = c.getLong(7),
                        deviceId = c.getString(8),
                    )
                }
            }
        }
        tmp.delete()
        for (chunk in rows.chunked(500)) {
            val withIds = chunk.map { r -> r.copy(id = dao.manifestEntry(r.driveId, r.sourceVolumeId, r.sourcePath)?.id ?: 0) }
            dao.upsertManifest(withIds)
        }
        return rows.size
    }

    private fun ManifestRecordEntity.toEntry() =
        ManifestEntry(sourceVolumeId, sourcePath, destPath, sizeBytes, modifiedAt, hash, backedUpAt, deviceId, driveId)

    private fun ManifestEntry.toEntity(id: Long) =
        ManifestRecordEntity(id, driveId, sourceVolumeId, sourcePath, destPath, sizeBytes, modifiedAt, hash, backedUpAt, deviceId)

    private companion object {
        const val CREATE_SQL = """
            CREATE TABLE IF NOT EXISTS manifest (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                driveId TEXT NOT NULL,
                sourceVolumeId TEXT NOT NULL,
                sourcePath TEXT NOT NULL,
                destPath TEXT NOT NULL,
                sizeBytes INTEGER NOT NULL,
                modifiedAt INTEGER NOT NULL,
                hash TEXT NOT NULL,
                backedUpAt INTEGER NOT NULL,
                deviceId TEXT NOT NULL,
                UNIQUE (driveId, sourceVolumeId, sourcePath)
            )
        """
    }
}
