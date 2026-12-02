package io.github.mfachri820.backupper.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.TrayAction

/**
 * A staged decision (brief 5.1). Persisted so the Tray survives restarts.
 * Cascade-deleted when the file leaves the index (applied, or vanished from disk).
 */
@Entity(
    tableName = "tray_items",
    foreignKeys = [
        ForeignKey(
            entity = FileEntity::class,
            parentColumns = ["id"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TrayItemEntity(
    @PrimaryKey val fileId: Long,
    val action: TrayAction,
    val addedAt: Long,
)

/**
 * A file sitting in `<volume>/.backupper-trash/`. Not linked to `files`: trashed files are
 * outside the index, and this row is the only record of where to restore them to.
 */
@Entity(
    tableName = "trash_items",
    indices = [Index(value = ["trashedAt"])],
)
data class TrashItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val volumeId: String,
    val originalPath: String,
    val trashPath: String,
    val name: String,
    val sizeBytes: Long,
    val kind: FileKind,
    val modifiedAt: Long,
    val trashedAt: Long,
)

data class TrayEntry(
    @Embedded val file: FileEntity,
    val trayAction: TrayAction,
    val trayAddedAt: Long,
)

data class TrayActionTotal(
    val action: TrayAction,
    val itemCount: Int,
    val totalBytes: Long,
)

data class TrayIdAction(
    val fileId: Long,
    val action: TrayAction,
)

data class TrashTotal(
    val itemCount: Int,
    val totalBytes: Long,
)
