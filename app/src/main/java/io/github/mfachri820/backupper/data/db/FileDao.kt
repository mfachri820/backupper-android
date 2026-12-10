package io.github.mfachri820.backupper.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.mfachri820.backupper.domain.FileKind
import kotlinx.coroutines.flow.Flow

/** Sort orders understood by the list queries (passed as an int to keep SQL static). */
object FileSortSql {
    const val DATE = 0
    const val SIZE = 1
    const val NAME = 2
}

private const val ORDER_BY = """
    ORDER BY
        CASE WHEN :sort = 0 THEN modifiedAt END DESC,
        CASE WHEN :sort = 1 THEN sizeBytes END DESC,
        CASE WHEN :sort = 2 THEN name END COLLATE NOCASE ASC,
        id ASC
"""

@Dao
interface FileDao {

    @Query("SELECT COUNT(*) FROM files WHERE volumeId = :volumeId")
    fun observeCount(volumeId: String): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM files WHERE volumeId = :volumeId")
    fun observeTotalBytes(volumeId: String): Flow<Long>

    @Query(
        """
        SELECT kind, COUNT(*) AS fileCount, COALESCE(SUM(sizeBytes), 0) AS totalBytes
        FROM files WHERE volumeId = :volumeId GROUP BY kind ORDER BY totalBytes DESC
        """,
    )
    fun observeKindTotals(volumeId: String): Flow<List<KindTotal>>

    // ---- Scanner ----

    @Query(
        """
        SELECT id, relativePath, sizeBytes, modifiedAt, firstSeenAt, isLocked
        FROM files WHERE volumeId = :volumeId
        """,
    )
    suspend fun snapshot(volumeId: String): List<FileSnapshot>

    @Upsert
    suspend fun upsert(files: List<FileEntity>)

    @Query("UPDATE files SET lastSeenScanId = :scanId WHERE id IN (:ids)")
    suspend fun markSeen(ids: List<Long>, scanId: Long)

    @Query("DELETE FROM files WHERE volumeId = :volumeId AND lastSeenScanId != :scanId")
    suspend fun deleteNotSeenIn(volumeId: String, scanId: Long): Int

    // ---- Browsing ----

    /**
     * Immediate sub-folders of a folder with their recursive totals.
     * [prefix] is "" for the root or "<parent>/"; [prefixEnd] is its exclusive upper bound
     * (see FolderPaths), which lets SQLite use the (volumeId, parentPath) index.
     */
    @Query(
        """
        SELECT
            CASE WHEN instr(rest, '/') > 0 THEN substr(rest, 1, instr(rest, '/') - 1) ELSE rest END AS name,
            COUNT(*) AS fileCount,
            COALESCE(SUM(sizeBytes), 0) AS totalBytes
        FROM (
            SELECT substr(parentPath, length(:prefix) + 1) AS rest, sizeBytes
            FROM files
            WHERE volumeId = :volumeId
              AND parentPath >= :prefix AND parentPath < :prefixEnd
              AND parentPath != :parent
        )
        GROUP BY name
        ORDER BY totalBytes DESC
        """,
    )
    fun observeSubfolders(
        volumeId: String,
        parent: String,
        prefix: String,
        prefixEnd: String,
    ): Flow<List<FolderTotal>>

    @Query("SELECT * FROM files WHERE volumeId = :volumeId AND parentPath = :parent $ORDER_BY")
    fun observeFilesIn(volumeId: String, parent: String, sort: Int): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE volumeId = :volumeId AND kind = :kind $ORDER_BY")
    fun observeFilesOfKind(volumeId: String, kind: FileKind, sort: Int): Flow<List<FileEntity>>

    /** [pattern] must already be a LIKE pattern with '\' as the escape character. */
    @Query("SELECT * FROM files WHERE volumeId = :volumeId AND name LIKE :pattern ESCAPE '\\' $ORDER_BY LIMIT :limit")
    fun search(volumeId: String, pattern: String, sort: Int, limit: Int): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE id = :id")
    suspend fun byId(id: Long): FileEntity?

    @Query("SELECT * FROM files WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<FileEntity>

    @Query("SELECT id FROM files WHERE id IN (:ids) AND isLocked = 1")
    suspend fun lockedAmong(ids: List<Long>): List<Long>

    /** Files among [ids] that are not on the phone (they can't be sent to a backup drive). */
    @Query("SELECT id FROM files WHERE id IN (:ids) AND volumeId != 'primary'")
    suspend fun notOnPhoneAmong(ids: List<Long>): List<Long>

    @Query("UPDATE files SET isLocked = :locked WHERE id = :id")
    suspend fun setLocked(id: Long, locked: Boolean)

    @Query("DELETE FROM files WHERE id = :id")
    suspend fun deleteById(id: Long)
}
