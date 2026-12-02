package io.github.mfachri820.backupper.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import io.github.mfachri820.backupper.backup.BackupMode
import io.github.mfachri820.backupper.backup.RunOutcome
import kotlinx.coroutines.flow.Flow

/** A paired backup drive (brief 7.1). Recognised by [driveId] in drive.json, or by [volumeUuid]. */
@Entity(tableName = "drives")
data class DriveEntity(
    @PrimaryKey val driveId: String,
    val volumeUuid: String?,
    val label: String,
    /** Persisted SAF tree URI for the drive root (fallback path). */
    val treeUri: String?,
    /** Folder under /Backupper/ for this phone, e.g. "Galaxy S24". */
    val deviceFolder: String,
    val pairedAt: Long,
    val lastBackupAt: Long?,
)

/** Phone mirror of the on-drive manifest (brief 7.3 step 5). */
@Entity(
    tableName = "manifest",
    indices = [
        Index(value = ["driveId", "sourceVolumeId", "sourcePath"], unique = true),
        Index(value = ["sourceVolumeId", "sourcePath"]),
    ],
)
data class ManifestRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val driveId: String,
    val sourceVolumeId: String,
    val sourcePath: String,
    val destPath: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val hash: String,
    val backedUpAt: Long,
    val deviceId: String,
)

/** Run history and reports (brief 7.3 step 11). */
@Entity(tableName = "backup_runs")
data class BackupRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val driveId: String,
    val mode: BackupMode,
    val startedAt: Long,
    val finishedAt: Long?,
    val outcome: RunOutcome?,
    val totalItems: Int,
    val copied: Int,
    val copiedBytes: Long,
    val skipped: Int,
    val verified: Int,
    val removed: Int,
    val failed: Int,
    /** One failure per line: "path\treason\tdetail". */
    val failures: String,
    val durationMs: Long,
)

@Dao
interface BackupDao {
    // ---- Drives ----
    @Query("SELECT * FROM drives ORDER BY pairedAt")
    fun observeDrives(): Flow<List<DriveEntity>>

    @Query("SELECT * FROM drives")
    suspend fun drives(): List<DriveEntity>

    @Query("SELECT * FROM drives WHERE driveId = :driveId")
    suspend fun drive(driveId: String): DriveEntity?

    @Upsert
    suspend fun upsertDrive(drive: DriveEntity)

    @Query("UPDATE drives SET lastBackupAt = :at WHERE driveId = :driveId")
    suspend fun setLastBackup(driveId: String, at: Long)

    @Query("DELETE FROM drives WHERE driveId = :driveId")
    suspend fun deleteDrive(driveId: String)

    // ---- Manifest ----
    @Query("SELECT * FROM manifest WHERE driveId = :driveId AND sourceVolumeId = :volumeId AND sourcePath = :path")
    suspend fun manifestEntry(driveId: String, volumeId: String, path: String): ManifestRecordEntity?

    @Upsert
    suspend fun upsertManifest(entries: List<ManifestRecordEntity>)

    @Query("SELECT * FROM manifest WHERE driveId = :driveId AND destPath = :destPath LIMIT 1")
    suspend fun manifestByDest(driveId: String, destPath: String): ManifestRecordEntity?

    @Query("SELECT * FROM manifest WHERE driveId = :driveId")
    suspend fun manifestFor(driveId: String): List<ManifestRecordEntity>

    @Query(
        """
        SELECT m.* FROM manifest m JOIN drives d ON d.driveId = m.driveId
        WHERE m.sourcePath LIKE :pattern ESCAPE '\' OR m.destPath LIKE :pattern ESCAPE '\'
        ORDER BY m.backedUpAt DESC LIMIT 300
        """,
    )
    fun searchManifest(pattern: String): Flow<List<ManifestRecordEntity>>

    /** Ids of indexed files with an up-to-date copy on any paired drive ("Backed up ✓"). */
    @Query(
        """
        SELECT f.id FROM files f WHERE EXISTS (
            SELECT 1 FROM manifest m WHERE m.sourceVolumeId = f.volumeId AND m.sourcePath = f.relativePath
            AND m.sizeBytes = f.sizeBytes AND m.modifiedAt = f.modifiedAt)
        """,
    )
    fun observeBackedUpIds(): Flow<List<Long>>

    @Query(
        """
        SELECT f.id FROM files f WHERE EXISTS (
            SELECT 1 FROM manifest m WHERE m.sourceVolumeId = f.volumeId AND m.sourcePath = f.relativePath
            AND m.sizeBytes = f.sizeBytes AND m.modifiedAt = f.modifiedAt)
        """,
    )
    suspend fun backedUpIds(): List<Long>

    @RawQuery(observedEntities = [FileEntity::class, ManifestRecordEntity::class])
    fun observePending(query: SupportSQLiteQuery): Flow<GroupTotal>

    @RawQuery
    suspend fun pendingFiles(query: SupportSQLiteQuery): List<FileEntity>

    // ---- Runs ----
    @Insert
    suspend fun insertRun(run: BackupRunEntity): Long

    @Update
    suspend fun updateRun(run: BackupRunEntity)

    @Query("SELECT * FROM backup_runs ORDER BY startedAt DESC LIMIT 50")
    fun observeRuns(): Flow<List<BackupRunEntity>>

    @Query("SELECT * FROM backup_runs WHERE driveId = :driveId AND outcome = 'COMPLETED' AND copiedBytes > 0 ORDER BY startedAt DESC LIMIT 1")
    suspend fun lastCompleted(driveId: String): BackupRunEntity?
}
