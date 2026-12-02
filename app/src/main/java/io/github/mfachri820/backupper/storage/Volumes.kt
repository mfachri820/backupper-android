package io.github.mfachri820.backupper.storage

import android.os.Environment
import java.io.File

/**
 * Phone volumes the index covers. Phase 1 indexes the primary shared storage only;
 * external SSDs are handled by the backup engine (Phase 4), not the index.
 */
object Volumes {
    const val PRIMARY = "primary"

    /** Instrumented tests point the primary volume at an app-private folder. Never set in the app. */
    @androidx.annotation.VisibleForTesting
    @Volatile
    var overrideRoot: File? = null

    fun rootOf(volumeId: String): File? = when (volumeId) {
        PRIMARY -> overrideRoot ?: Environment.getExternalStorageDirectory()
        else -> null
    }

    fun fileOf(volumeId: String, relativePath: String): File? =
        rootOf(volumeId)?.let { File(it, relativePath) }
}
