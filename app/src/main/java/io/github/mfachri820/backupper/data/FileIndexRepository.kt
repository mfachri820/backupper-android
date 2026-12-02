package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.data.db.KindTotal
import io.github.mfachri820.backupper.data.db.TrayDao
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.FolderPaths
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class IndexSummary(
    val fileCount: Int,
    val totalBytes: Long,
)

/** Read access to the on-device file index (the scanner writes it). */
@Singleton
class FileIndexRepository @Inject constructor(
    private val fileDao: FileDao,
    private val trayDao: TrayDao,
) {
    fun observeSummary(): Flow<IndexSummary> =
        combine(fileDao.observeCount(), fileDao.observeTotalBytes()) { count, bytes ->
            IndexSummary(fileCount = count, totalBytes = bytes)
        }

    fun observeKindTotals(): Flow<List<KindTotal>> = fileDao.observeKindTotals()

    fun observeSubfolders(volumeId: String, parent: String): Flow<List<FolderTotal>> {
        val prefix = FolderPaths.childPrefix(parent)
        return fileDao.observeSubfolders(volumeId, parent, prefix, FolderPaths.prefixEnd(prefix))
    }

    fun observeFilesIn(volumeId: String, parent: String, sort: FileSort): Flow<List<FileEntity>> =
        fileDao.observeFilesIn(volumeId, parent, sort.sql)

    fun observeFilesOfKind(kind: FileKind, sort: FileSort): Flow<List<FileEntity>> =
        fileDao.observeFilesOfKind(kind, sort.sql)

    fun search(query: String, sort: FileSort, limit: Int = SEARCH_LIMIT): Flow<List<FileEntity>> =
        fileDao.search(FolderPaths.containsLikePattern(query), sort.sql, limit)

    /** Locking also pulls the file out of any destructive Tray action (brief 5.5). */
    suspend fun setLocked(fileId: Long, locked: Boolean) {
        fileDao.setLocked(fileId, locked)
        if (locked) trayDao.removeDestructive(fileId)
    }

    companion object {
        const val SEARCH_LIMIT = 500
    }
}
