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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest

data class IndexSummary(
    val fileCount: Int,
    val totalBytes: Long,
)

/**
 * Read access to the on-device file index (the scanner writes it). Lists follow the volume the
 * user is working on (phone or a drive, see [ActiveVolumeRepository]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FileIndexRepository @Inject constructor(
    private val fileDao: FileDao,
    private val trayDao: TrayDao,
    private val activeVolume: ActiveVolumeRepository,
) {
    private fun <T> onActive(block: (String) -> Flow<T>): Flow<T> = activeVolume.active.flatMapLatest(block)

    fun observeSummary(): Flow<IndexSummary> = onActive { v ->
        combine(fileDao.observeCount(v), fileDao.observeTotalBytes(v)) { count, bytes ->
            IndexSummary(fileCount = count, totalBytes = bytes)
        }
    }

    fun observeKindTotals(): Flow<List<KindTotal>> = onActive { fileDao.observeKindTotals(it) }

    /** Sub-folders of [parent] ("" = root) on the active volume. */
    fun observeSubfolders(parent: String): Flow<List<FolderTotal>> = onActive { v ->
        val prefix = FolderPaths.childPrefix(parent)
        fileDao.observeSubfolders(v, parent, prefix, FolderPaths.prefixEnd(prefix))
    }

    /** Files directly in [parent] on the active volume. */
    fun observeFilesIn(parent: String, sort: FileSort): Flow<List<FileEntity>> =
        onActive { fileDao.observeFilesIn(it, parent, sort.sql) }

    fun observeFilesOfKind(kind: FileKind, sort: FileSort): Flow<List<FileEntity>> =
        onActive { fileDao.observeFilesOfKind(it, kind, sort.sql) }

    fun search(query: String, sort: FileSort, limit: Int = SEARCH_LIMIT): Flow<List<FileEntity>> =
        onActive { fileDao.search(it, FolderPaths.containsLikePattern(query), sort.sql, limit) }

    /** Locking also pulls the file out of any destructive Tray action (brief 5.5). */
    suspend fun setLocked(fileId: Long, locked: Boolean) {
        fileDao.setLocked(fileId, locked)
        if (locked) trayDao.removeDestructive(fileId)
    }

    companion object {
        const val SEARCH_LIMIT = 500
    }
}
