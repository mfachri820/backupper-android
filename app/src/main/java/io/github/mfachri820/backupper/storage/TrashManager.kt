package io.github.mfachri820.backupper.storage

import android.content.Context
import android.media.MediaScannerConnection
import io.github.mfachri820.backupper.data.AppLog
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.TrashDao
import io.github.mfachri820.backupper.data.db.TrashItemEntity
import io.github.mfachri820.backupper.data.di.IoDispatcher
import io.github.mfachri820.backupper.domain.FolderPaths
import io.github.mfachri820.backupper.domain.TrashNaming
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

data class TrashResult(val trashedIds: List<Long>, val bytes: Long, val failures: List<String>)
data class RestoreResult(val restored: Int, val renamed: Int, val failures: List<String>)
data class PurgeResult(val deleted: Int, val bytes: Long, val failures: List<String>)

/**
 * The app's Trash (brief 5.5). Files are moved by rename into `<volume>/.backupper-trash/`
 * (instant on the same volume, hidden from galleries by `.nomedia`), and a row records the
 * original path so they can be restored.
 *
 * Safety ordering: the trash row is written BEFORE the rename, so a crash can at worst leave a
 * row whose file is still at its original place; [reconcile] cleans those up. A file is never
 * deleted from disk here except by [deletePermanently]/[purgeOlderThan], which only touch files
 * inside the trash folder, and [deleteWithoutTrash], which the UI guards with a strong confirmation.
 *
 * On an external drive the trash folder is on that drive, and Backupper's own backup folder
 * (`/Backupper/`) is refused outright ([Volumes.isProtected]): those are the phone's backup copies.
 */
@Singleton
class TrashManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileDao: FileDao,
    private val trashDao: TrashDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun moveToTrash(files: List<FileEntity>): TrashResult = withContext(io) {
        val trashed = ArrayList<Long>()
        val failures = ArrayList<String>()
        var bytes = 0L
        val scanPaths = ArrayList<String>()
        for (file in files) {
            if (file.isLocked) {
                failures += "${file.name}: locked"
                continue
            }
            if (Volumes.isProtected(file.volumeId, file.relativePath)) {
                failures += "${file.name}: in Backupper's backup folder"
                continue
            }
            val root = Volumes.rootOf(file.volumeId)
            if (root == null) {
                failures += "${file.name}: storage not available"
                continue
            }
            val source = File(root, file.relativePath)
            if (!source.isFile) {
                // Already gone: just drop it from the index.
                fileDao.deleteById(file.id)
                continue
            }
            val trashDir = ensureTrashDir(root)
            if (trashDir == null) {
                failures += "${file.name}: can't create the Trash folder"
                continue
            }
            val now = System.currentTimeMillis()
            val target = File(trashDir, TrashNaming.trashFileName(file.id, now, file.name))
            val trashRelative = FolderPaths.join(FolderPaths.TRASH_DIR_NAME, target.name)
            val rowId = trashDao.insert(
                TrashItemEntity(
                    volumeId = file.volumeId,
                    originalPath = file.relativePath,
                    trashPath = trashRelative,
                    name = file.name,
                    sizeBytes = source.length(),
                    kind = file.kind,
                    modifiedAt = file.modifiedAt,
                    trashedAt = now,
                ),
            )
            try {
                Files.move(source.toPath(), target.toPath()) // fails rather than overwrite
                fileDao.deleteById(file.id) // also removes its Tray entry (cascade)
                trashed += rowId
                bytes += target.length()
                scanPaths += source.absolutePath
                scanPaths += target.absolutePath
            } catch (e: IOException) {
                trashDao.delete(rowId)
                failures += "${file.name}: ${e.message ?: e.javaClass.simpleName}"
            } catch (e: SecurityException) {
                trashDao.delete(rowId)
                failures += "${file.name}: ${e.message ?: "permission denied"}"
            }
        }
        notifyMediaStore(scanPaths)
        TrashResult(trashed, bytes, failures)
    }

    suspend fun restore(trashIds: List<Long>): RestoreResult = withContext(io) {
        var restored = 0
        var renamed = 0
        val failures = ArrayList<String>()
        val scanPaths = ArrayList<String>()
        for (item in trashIds.chunked(900).flatMap { trashDao.byIds(it) }) {
            val root = Volumes.rootOf(item.volumeId)
            if (root == null) {
                failures += "${item.name}: storage not available"
                continue
            }
            val source = File(root, item.trashPath)
            if (!source.isFile) {
                failures += "${item.name}: missing from the Trash folder"
                continue
            }
            val original = File(root, item.originalPath)
            val parent = original.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                failures += "${item.name}: can't recreate folder ${item.originalPath.substringBeforeLast('/', "")}"
                continue
            }
            var target = original
            var attempt = 1
            while (target.exists() && attempt < 100) {
                target = File(original.parentFile, TrashNaming.restoredName(item.name, attempt++))
            }
            try {
                Files.move(source.toPath(), target.toPath())
                trashDao.delete(item.id)
                restored++
                if (target != original) renamed++
                scanPaths += target.absolutePath
            } catch (e: IOException) {
                failures += "${item.name}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        notifyMediaStore(scanPaths)
        RestoreResult(restored, renamed, failures)
    }

    /** Permanently deletes trashed files. Only ever touches files inside the trash folder. */
    suspend fun deletePermanently(trashIds: List<Long>): PurgeResult = withContext(io) {
        purge(trashIds.chunked(900).flatMap { trashDao.byIds(it) })
    }

    suspend fun purgeOlderThan(cutoffMillis: Long): PurgeResult = withContext(io) {
        purge(trashDao.olderThan(cutoffMillis))
    }

    suspend fun emptyTrash(): PurgeResult = withContext(io) { purge(trashDao.all()) }

    /**
     * Deletes indexed files directly, skipping the Trash. Only reachable from Apply with the
     * "Delete permanently" option and its stronger confirmation (brief 5.5).
     */
    suspend fun deleteWithoutTrash(files: List<FileEntity>): PurgeResult = withContext(io) {
        var deleted = 0
        var bytes = 0L
        val failures = ArrayList<String>()
        val scanPaths = ArrayList<String>()
        for (file in files) {
            if (file.isLocked) {
                failures += "${file.name}: locked"
                continue
            }
            if (Volumes.isProtected(file.volumeId, file.relativePath)) {
                failures += "${file.name}: in Backupper's backup folder"
                continue
            }
            val target = Volumes.fileOf(file.volumeId, file.relativePath)
            if (target == null) {
                failures += "${file.name}: storage not available"
                continue
            }
            val size = target.length()
            if (!target.exists() || target.delete()) {
                fileDao.deleteById(file.id)
                deleted++
                bytes += size
                scanPaths += target.absolutePath
            } else {
                failures += "${file.name}: couldn't delete"
            }
        }
        notifyMediaStore(scanPaths)
        PurgeResult(deleted, bytes, failures)
    }

    /** Removes rows whose file never made it into the trash folder (crash mid-move). */
    suspend fun reconcile() = withContext(io) {
        for (item in trashDao.all()) {
            val root = Volumes.rootOf(item.volumeId) ?: continue
            val inTrash = File(root, item.trashPath).exists()
            val atOriginal = File(root, item.originalPath).exists()
            if (!inTrash && atOriginal) trashDao.delete(item.id)
        }
    }

    private suspend fun purge(items: List<TrashItemEntity>): PurgeResult {
        var deleted = 0
        var bytes = 0L
        val failures = ArrayList<String>()
        for (item in items) {
            val root = Volumes.rootOf(item.volumeId) ?: continue
            val file = File(root, item.trashPath)
            // Defence in depth: refuse anything that isn't inside the trash folder.
            if (!file.canonicalPath.startsWith(File(root, FolderPaths.TRASH_DIR_NAME).canonicalPath + File.separator)) {
                failures += "${item.name}: not in the Trash folder"
                continue
            }
            if (!file.exists() || file.delete()) {
                bytes += item.sizeBytes
                deleted++
                // Row is removed only once the file is really gone.
                trashDao.delete(item.id)
            } else {
                failures += "${item.name}: couldn't delete"
            }
        }
        return PurgeResult(deleted, bytes, failures)
    }

    private fun ensureTrashDir(root: File): File? {
        val dir = File(root, FolderPaths.TRASH_DIR_NAME)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            try {
                nomedia.createNewFile()
            } catch (e: IOException) {
                AppLog.w(TAG, "Couldn't create .nomedia in trash", e)
            }
        }
        return dir
    }

    /** Lets gallery apps drop moved/deleted files (brief 5.5). */
    private fun notifyMediaStore(paths: List<String>) {
        if (paths.isEmpty()) return
        MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
    }

    private companion object {
        const val TAG = "TrashManager"
    }
}
