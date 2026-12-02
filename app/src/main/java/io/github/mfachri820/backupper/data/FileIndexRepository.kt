package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.data.db.FileDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class IndexSummary(
    val fileCount: Int,
    val totalBytes: Long,
)

/** Read/write access to the on-device file index. The scanner arrives in Phase 1. */
@Singleton
class FileIndexRepository @Inject constructor(
    private val fileDao: FileDao,
) {
    fun observeSummary(): Flow<IndexSummary> =
        combine(fileDao.observeCount(), fileDao.observeTotalBytes()) { count, bytes ->
            IndexSummary(fileCount = count, totalBytes = bytes)
        }
}
