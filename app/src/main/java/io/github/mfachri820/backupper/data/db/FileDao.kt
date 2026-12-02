package io.github.mfachri820.backupper.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface FileDao {

    @Query("SELECT COUNT(*) FROM files")
    fun observeCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM files")
    fun observeTotalBytes(): Flow<Long>

    @Upsert
    suspend fun upsert(files: List<FileEntity>)
}
