package io.github.mfachri820.backupper.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import io.github.mfachri820.backupper.domain.TrayAction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrayDao {

    @Query(
        """
        SELECT f.*, t.`action` AS trayAction, t.addedAt AS trayAddedAt
        FROM tray_items t JOIN files f ON f.id = t.fileId
        ORDER BY t.`action`, f.sizeBytes DESC
        """,
    )
    fun observeEntries(): Flow<List<TrayEntry>>

    @Query(
        """
        SELECT f.*, t.`action` AS trayAction, t.addedAt AS trayAddedAt
        FROM tray_items t JOIN files f ON f.id = t.fileId
        WHERE t.`action` = :action
        """,
    )
    suspend fun entriesWithAction(action: TrayAction): List<TrayEntry>

    @Query(
        """
        SELECT t.`action` AS `action`, COUNT(*) AS itemCount, COALESCE(SUM(f.sizeBytes), 0) AS totalBytes
        FROM tray_items t JOIN files f ON f.id = t.fileId
        GROUP BY t.`action`
        """,
    )
    fun observeTotals(): Flow<List<TrayActionTotal>>

    @Query("SELECT fileId, `action` FROM tray_items")
    fun observeActions(): Flow<List<TrayIdAction>>

    @Upsert
    suspend fun upsert(items: List<TrayItemEntity>)

    @Query("SELECT * FROM tray_items WHERE fileId IN (:fileIds)")
    suspend fun itemsFor(fileIds: List<Long>): List<TrayItemEntity>

    @Query("UPDATE tray_items SET `action` = :action WHERE fileId IN (:fileIds)")
    suspend fun setAction(fileIds: List<Long>, action: TrayAction)

    @Query("DELETE FROM tray_items WHERE fileId IN (:fileIds)")
    suspend fun remove(fileIds: List<Long>)

    @Query("DELETE FROM tray_items WHERE fileId = :fileId AND `action` IN ('DELETE', 'MOVE_TO_SSD')")
    suspend fun removeDestructive(fileId: Long)

    @Query("DELETE FROM tray_items WHERE `action` = :action")
    suspend fun clearAction(action: TrayAction)

    @Query("DELETE FROM tray_items")
    suspend fun clearAll()
}

@Dao
interface TrashDao {

    @Query("SELECT * FROM trash_items ORDER BY trashedAt DESC")
    fun observeAll(): Flow<List<TrashItemEntity>>

    @Query("SELECT COUNT(*) AS itemCount, COALESCE(SUM(sizeBytes), 0) AS totalBytes FROM trash_items")
    fun observeTotal(): Flow<TrashTotal>

    @Query("SELECT * FROM trash_items")
    suspend fun all(): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE trashedAt < :cutoff")
    suspend fun olderThan(cutoff: Long): List<TrashItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: TrashItemEntity): Long

    @Query("DELETE FROM trash_items WHERE id = :id")
    suspend fun delete(id: Long)
}
