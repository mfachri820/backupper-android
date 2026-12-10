package io.github.mfachri820.backupper.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import io.github.mfachri820.backupper.importance.Label
import io.github.mfachri820.backupper.importance.VerdictSource
import kotlinx.coroutines.flow.Flow

/**
 * Cached importance verdict (brief 6.4). Valid while the file's size/mtime and the engine
 * version match; otherwise it is recomputed.
 */
@Entity(
    tableName = "verdicts",
    foreignKeys = [
        ForeignKey(entity = FileEntity::class, parentColumns = ["id"], childColumns = ["fileId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["label"])],
)
data class VerdictEntity(
    @PrimaryKey val fileId: Long,
    val label: Label,
    val importance: Float,
    val category: String?,
    val confidence: Float,
    /** Encoded [io.github.mfachri820.backupper.importance.Reason] list. */
    val reasons: String,
    val source: VerdictSource,
    val engineVersion: String,
    val fileSize: Long,
    val fileModifiedAt: Long,
    val computedAt: Long,
)

data class VerdictKey(
    val fileId: Long,
    val source: VerdictSource,
    val engineVersion: String,
    val fileSize: Long,
    val fileModifiedAt: Long,
)

data class PhotoTodo(val id: Long, val volumeId: String, val relativePath: String)

data class GroupTotal(
    val itemCount: Int,
    val totalBytes: Long,
)

data class HashCandidate(
    val id: Long,
    val volumeId: String,
    val relativePath: String,
    val sizeBytes: Long,
    val partialHash: String?,
    val fullHash: String?,
)

@Dao
interface VerdictDao {
    @Upsert
    suspend fun upsert(items: List<VerdictEntity>)

    @Query("SELECT fileId, source, engineVersion, fileSize, fileModifiedAt FROM verdicts")
    suspend fun keys(): List<VerdictKey>

    @Query("SELECT * FROM verdicts WHERE fileId = :fileId")
    fun observe(fileId: Long): Flow<VerdictEntity?>

    @Query("SELECT * FROM verdicts WHERE fileId = :fileId")
    suspend fun get(fileId: Long): VerdictEntity?

    @Query("DELETE FROM verdicts WHERE source = :source")
    suspend fun deleteBySource(source: VerdictSource)

    @Query("DELETE FROM verdicts WHERE fileId IN (SELECT id FROM files WHERE parentPath = :parentPath AND kind = :kind)")
    suspend fun deleteFor(parentPath: String, kind: io.github.mfachri820.backupper.domain.FileKind)

    @Query("DELETE FROM verdicts WHERE reasons LIKE '%USER_PATTERN_KEEP%'")
    suspend fun deleteLearned()

    /** Files the rules aren't sure about (brief 6.2: Jev is asked only then). */
    @Query(
        """
        SELECT f.* FROM files f JOIN verdicts v ON v.fileId = f.id
        WHERE f.reviewedAt IS NULL AND f.isLocked = 0 AND f.isFavorite = 0 AND v.source = 'RULES'
        AND (v.confidence < :belowConfidence OR v.label = 'UNSURE')
        ORDER BY f.sizeBytes DESC
        """,
    )
    suspend fun uncertainFiles(belowConfidence: Float): List<FileEntity>

    @Query("SELECT label, COUNT(*) AS n FROM verdicts GROUP BY label")
    fun observeLabelCounts(): Flow<List<LabelCount>>
}

data class LabelCount(val label: Label, val n: Int)

@Dao
interface AnalysisDao {
    /**
     * Files on [volumeId] that share their size with another file on the same volume (duplicate
     * candidates). Duplicates are only ever looked for within one volume.
     */
    @Query(
        """
        SELECT id, volumeId, relativePath, sizeBytes, partialHash, fullHash FROM files
        WHERE volumeId = :volumeId AND sizeBytes >= :minSize AND sizeBytes IN (
            SELECT sizeBytes FROM files WHERE volumeId = :volumeId AND sizeBytes >= :minSize GROUP BY sizeBytes HAVING COUNT(*) > 1
        )
        ORDER BY sizeBytes
        """,
    )
    suspend fun sameSizeCandidates(volumeId: String, minSize: Long): List<HashCandidate>

    @Query("UPDATE files SET partialHash = :hash WHERE id = :id")
    suspend fun setPartialHash(id: Long, hash: String)

    @Query("UPDATE files SET fullHash = :hash WHERE id = :id")
    suspend fun setFullHash(id: Long, hash: String)

    @Query("SELECT COUNT(*) FROM files WHERE fullHash = :hash")
    suspend fun countWithHash(hash: String): Int

    @Query("SELECT * FROM files WHERE fullHash = :hash")
    fun observeWithHash(hash: String): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE fullHash IS NOT NULL AND fullHash IN (SELECT fullHash FROM files WHERE fullHash IS NOT NULL GROUP BY fullHash HAVING COUNT(*) > 1)")
    suspend fun allDuplicates(): List<FileEntity>

    @Query("SELECT * FROM files WHERE volumeId = :volumeId")
    suspend fun allFiles(volumeId: String): List<FileEntity>

    @Query("SELECT id, volumeId, relativePath FROM files WHERE volumeId = :volumeId AND kind = 'IMAGE' AND isHidden = 0 AND sharpness IS NULL AND sizeBytes > 0")
    suspend fun imagesToAnalyze(volumeId: String): List<PhotoTodo>

    @Query("UPDATE files SET perceptualHash = :hash, sharpness = :sharpness, brightness = :brightness WHERE id = :id")
    suspend fun setPhotoMetrics(id: Long, hash: Long?, sharpness: Double, brightness: Double?)

    @Query("UPDATE files SET reviewedAt = :at WHERE id IN (:ids)")
    suspend fun setReviewed(ids: List<Long>, at: Long?)

    @RawQuery(observedEntities = [FileEntity::class, TrayItemEntity::class, VerdictEntity::class, ManifestRecordEntity::class])
    fun observeFiles(query: SupportSQLiteQuery): Flow<List<FileEntity>>

    @RawQuery(observedEntities = [FileEntity::class, TrayItemEntity::class, VerdictEntity::class, ManifestRecordEntity::class])
    fun observeTotal(query: SupportSQLiteQuery): Flow<GroupTotal>

    @RawQuery
    suspend fun files(query: SupportSQLiteQuery): List<FileEntity>
}
