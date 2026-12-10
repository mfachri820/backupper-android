package io.github.mfachri820.backupper.storage

import io.github.mfachri820.backupper.data.di.IoDispatcher
import io.github.mfachri820.backupper.domain.FolderPaths
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Removes empty folders after the user confirms (brief 5.4). Each folder is re-checked right
 * before removal; java.io's delete() only removes a directory that is still empty, so nothing
 * that gained a file in the meantime can be lost.
 */
@Singleton
class EmptyFolderCleaner @Inject constructor(
    private val scanner: FileScanner,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun removeAll(volumeId: String, dirs: List<String>): Int = withContext(io) {
        val root = Volumes.rootOf(volumeId) ?: return@withContext 0
        var removed = 0
        // Deepest first, so a parent emptied by removing its children can go in a later scan.
        for (rel in dirs.sortedByDescending { it.count { c -> c == '/' } }) {
            if (!FolderPaths.isRemovableEmptyDir(rel) || Volumes.isProtected(volumeId, rel)) continue
            val dir = File(root, rel)
            if (dir.isDirectory && dir.list()?.isEmpty() == true && dir.delete()) removed++
        }
        scanner.requestScan(volumeId)
        removed
    }
}
