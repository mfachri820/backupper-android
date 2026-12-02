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
    val relativePath: String,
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

    // Bookkeeping
    val firstSeenAt: Long,
    val lastSeenScanId: Long,
)
