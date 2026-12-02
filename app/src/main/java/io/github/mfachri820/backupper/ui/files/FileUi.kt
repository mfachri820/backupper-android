package io.github.mfachri820.backupper.ui.files

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.storage.Volumes
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@StringRes
fun FileKind.labelRes(): Int = when (this) {
    FileKind.IMAGE -> R.string.kind_image
    FileKind.VIDEO -> R.string.kind_video
    FileKind.AUDIO -> R.string.kind_audio
    FileKind.DOCUMENT -> R.string.kind_document
    FileKind.ARCHIVE -> R.string.kind_archive
    FileKind.APK -> R.string.kind_apk
    FileKind.OTHER -> R.string.kind_other
}

fun formatCount(n: Int): String = NumberFormat.getIntegerInstance().format(n)

fun formatDate(millis: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

/** "1,204 files · 3.2 GB" */
@Composable
fun countAndSize(count: Int, bytes: Long): String =
    pluralStringResource(R.plurals.files_count_size, count, formatCount(count), ByteFormat.format(bytes))

@Composable
fun FileThumbnail(file: FileEntity, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (file.kind == FileKind.IMAGE || file.kind == FileKind.VIDEO) {
            val model = remember(file.volumeId, file.relativePath, file.modifiedAt) {
                Volumes.fileOf(file.volumeId, file.relativePath)
            }
            AsyncImage(
                model = model,
                contentDescription = null, // the file name is shown next to / under the thumbnail
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (file.kind == FileKind.VIDEO) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                        .padding(4.dp),
                )
            }
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_file),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
fun FolderRow(name: String, fileCount: Int, totalBytes: Long, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_nav_browse),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                countAndSize(fileCount, totalBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun FileRow(file: FileEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FileThumbnail(file, Modifier.size(48.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(
                stringResource(R.string.file_size_date, ByteFormat.format(file.sizeBytes), formatDate(file.modifiedAt)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun FileGridCell(file: FileEntity, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        FileThumbnail(
            file,
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        if (file.kind != FileKind.IMAGE && file.kind != FileKind.VIDEO) {
            Text(
                file.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
fun FileDetailsDialog(file: FileEntity, onToggleLock: (() -> Unit)?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        dismissButton = {
            if (onToggleLock != null) {
                TextButton(onClick = onToggleLock) {
                    Text(stringResource(if (file.isLocked) R.string.action_unlock else R.string.action_lock))
                }
            }
        },
        title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.details_folder, file.parentPath.ifEmpty { "/" }))
                Text(stringResource(R.string.details_size, ByteFormat.format(file.sizeBytes)))
                Text(stringResource(R.string.details_modified, formatDate(file.modifiedAt)))
                Text(stringResource(R.string.details_kind, stringResource(file.kind.labelRes())))
                if (file.width != null && file.height != null) {
                    Text(stringResource(R.string.details_dimensions, file.width, file.height))
                }
                if (file.isLocked) {
                    Text(stringResource(R.string.details_locked), color = MaterialTheme.colorScheme.primary)
                }
            }
        },
    )
}
