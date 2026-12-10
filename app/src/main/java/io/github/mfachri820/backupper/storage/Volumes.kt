package io.github.mfachri820.backupper.storage

import android.os.Environment
import io.github.mfachri820.backupper.domain.FolderPaths
import java.io.File

/**
 * Volumes the index covers: the phone's shared storage ([PRIMARY]) and every mounted external
 * drive the user can switch to, identified by its volume UUID (e.g. "1A2B-3C4D").
 * Drive roots are registered by DriveRepository whenever volumes are mounted or removed.
 */
object Volumes {
    const val PRIMARY = "primary"

    /** Instrumented tests point the primary volume at an app-private folder. Never set in the app. */
    @androidx.annotation.VisibleForTesting
    @Volatile
    var overrideRoot: File? = null

    @Volatile
    private var drives: Map<String, File> = emptyMap()

    /** Mounted external drives (uuid → root directory). Unmounted drives resolve to null. */
    fun setDrives(roots: Map<String, File>) {
        drives = roots
    }

    fun rootOf(volumeId: String): File? = when (volumeId) {
        PRIMARY -> overrideRoot ?: Environment.getExternalStorageDirectory()
        else -> drives[volumeId]
    }

    fun fileOf(volumeId: String, relativePath: String): File? =
        rootOf(volumeId)?.let { File(it, relativePath) }

    fun isPhone(volumeId: String): Boolean = volumeId == PRIMARY

    /**
     * Files Backupper must never change or delete: on a drive, everything inside its
     * `/Backupper/` folder (the backup copies). Checked again right before every file operation.
     */
    fun isProtected(volumeId: String, relativePath: String): Boolean =
        !isPhone(volumeId) && FolderPaths.isInBackupFolder(relativePath)
}
