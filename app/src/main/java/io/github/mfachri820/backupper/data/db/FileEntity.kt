package io.github.mfachri820.backupper.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.mfachri820.backupper.domain.FileKind

/**
 * One row per file in the on-device index (brief section 4).
 * Paths are stored relative to their volume so the index survives mount-point changes.
 */
@Entity(
    tableName = "files",
    indices = [
        Index(value = ["volumeId", "relativePath"], unique = true),
        Index(value = ["volumeId", "parentPath"]),
        Index(value = ["sizeBytes"]),
        Index(value = ["kind"]),
        Index(value = ["modifiedAt"]),
        Index(value = ["partialHash"]),
    ],
)
data class FileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    // Identity
    val volumeId: String,
    /** Path relative to the volume root, '/'-separated, e.g. "DCIM/Camera/IMG_1.jpg". */
    val relativePath: String,
    /** Folder part of [relativePath] ("" for files in the volume root), e.g. "DCIM/Camera". */
    @ColumnInfo(defaultValue = "''") val parentPath: String,
    val name: String,
    val extension: String?,
    val mimeType: String?,
    val kind: FileKind,

    // Size and dates (epoch millis)
    val sizeBytes: Long,
    val modifiedAt: Long,

    // Media info, from MediaStore when available
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,

    // Hashes, computed lazily and cached
    val partialHash: String? = null,
    val fullHash: String? = null,
    val perceptualHash: Long? = null,

    // Flags
    @ColumnInfo(defaultValue = "0") val isHidden: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isLocked: Boolean = false,
    /** MediaStore.IS_FAVORITE (starred in the gallery). */
    @ColumnInfo(defaultValue = "0") val isFavorite: Boolean = false,

    // Bookkeeping
    val firstSeenAt: Long,
    val lastSeenScanId: Long,
    /**
     * When the user chose Keep (triage/viewer). Reviewed files leave cleanup suggestions.
     * The scanner rewrites changed files without it, so a modified file is suggested again.
     */
    val reviewedAt: Long? = null,
    /** Variance of the Laplacian on a small raster (low = blurry); -1 = couldn't analyse. Images only. */
    val sharpness: Double? = null,
    /** Mean luminance 0..255 (low = dark). Images only. */
    val brightness: Double? = null,
)

/** The columns the incremental scanner needs to decide whether a file changed. */
data class FileSnapshot(
    val id: Long,
    val relativePath: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val firstSeenAt: Long,
    val isLocked: Boolean,
)

data class KindTotal(
    val kind: FileKind,
    val fileCount: Int,
    val totalBytes: Long,
)

data class FolderTotal(
    val name: String,
    val fileCount: Int,
    val totalBytes: Long,
)
