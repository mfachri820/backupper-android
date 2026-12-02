package io.github.mfachri820.backupper.ui.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import coil3.compose.AsyncImage
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.DateGroups
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.domain.RangeSelection
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.ui.files.FileDetailsDialog
import io.github.mfachri820.backupper.ui.files.FileThumbnail
import io.github.mfachri820.backupper.ui.files.FolderRow
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private sealed interface GridEntry {
    val key: Any

    data class Folder(val folder: FolderTotal) : GridEntry {
        override val key: Any get() = "d:" + folder.name
    }

    data class Header(val month: YearMonth, val ids: List<Long>, val bytes: Long) : GridEntry {
        override val key: Any get() = "h:$month"
    }

    data class Item(val file: FileEntity) : GridEntry {
        override val key: Any get() = file.id
    }
}

private val monthFormatter = DateTimeFormatter.ofPattern("LLLL yyyy")

/**
 * The selection grid (brief 5.2):
 * - long-press enters selection; long-press + drag selects a range, with edge auto-scroll;
 * - in selection mode, tap toggles and press-and-hold (without moving) shows a peek until release;
 * - month headers select/deselect their whole group;
 * - files staged in the Tray show a badge with their action.
 */
@Composable
fun SelectableFileGrid(
    folders: List<FolderTotal>,
    files: List<FileEntity>,
    layout: FileLayout,
    groupByMonth: Boolean,
    selection: SelectionState,
    trayActions: Map<Long, TrayAction>,
    onSelectionChange: (Set<Long>) -> Unit,
    onToggle: (Long) -> Unit,
    onFolderClick: (FolderTotal) -> Unit,
    onToggleLock: (FileEntity) -> Unit,
    modifier: Modifier = Modifier,
    emptyText: String? = null,
    /** Tap outside selection mode. Null shows the details dialog instead. */
    onOpen: ((FileEntity) -> Unit)? = null,
    backedUpIds: Set<Long> = emptySet(),
    gridState: LazyGridState = rememberLazyGridState(),
) {
    var details by remember { mutableStateOf<FileEntity?>(null) }
    var peek by remember { mutableStateOf<FileEntity?>(null) }
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    val entries = remember(folders, files, groupByMonth) { buildEntries(folders, files, groupByMonth) }
    val orderedIds = remember(files) { files.map { it.id } }
    val indexById = remember(files) { HashMap<Long, Int>(files.size * 2).apply { files.forEachIndexed { i, f -> put(f.id, i) } } }
    val fileById = remember(files) { files.associateBy { it.id } }

    if (folders.isEmpty() && files.isEmpty() && emptyText != null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                emptyText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        }
        return
    }

    val currentSelection by rememberUpdatedState(selection)
    val currentOnSelectionChange by rememberUpdatedState(onSelectionChange)
    val edgePx = with(LocalDensity.current) { 72.dp.toPx() }
    val maxSpeedPx = with(LocalDensity.current) { 24.dp.toPx() }

    LaunchedEffect(autoScrollSpeed) {
        if (autoScrollSpeed != 0f) {
            while (isActive) {
                gridState.scrollBy(autoScrollSpeed)
                delay(16)
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(files) {
                    var anchor = -1
                    var base: Set<Long> = emptySet()
                    var selecting = true
                    var dragging = false
                    var start = Offset.Zero

                    fun fileAt(position: Offset): FileEntity? {
                        val hit = position.round()
                        val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                            IntRect(it.offset, IntSize(it.size.width, it.size.height)).contains(hit)
                        } ?: return null
                        return (info.key as? Long)?.let { fileById[it] }
                    }

                    fun reset() {
                        anchor = -1
                        dragging = false
                        peek = null
                        autoScrollSpeed = 0f
                    }

                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            val file = fileAt(offset) ?: return@detectDragGesturesAfterLongPress
                            val index = indexById[file.id] ?: return@detectDragGesturesAfterLongPress
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            anchor = index
                            start = offset
                            if (!currentSelection.active) {
                                // Long-press outside selection mode: select this item, drag extends.
                                base = emptySet()
                                selecting = true
                                dragging = true
                                currentOnSelectionChange(setOf(file.id))
                            } else {
                                // In selection mode: hold to peek; moving turns it into a range drag.
                                base = currentSelection.selected
                                selecting = file.id !in base
                                dragging = false
                                peek = file
                            }
                        },
                        onDrag = { change, _ ->
                            if (anchor < 0) return@detectDragGesturesAfterLongPress
                            if (!dragging) {
                                if ((change.position - start).getDistance() < viewConfiguration.touchSlop) {
                                    return@detectDragGesturesAfterLongPress
                                }
                                dragging = true
                                peek = null
                            }
                            change.consume()
                            fileAt(change.position)?.let { file ->
                                val current = indexById[file.id] ?: return@let
                                val next = RangeSelection.apply(base, orderedIds, anchor, current, selecting)
                                if (next != currentSelection.selected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelectionChange(next)
                                }
                            }
                            val y = change.position.y
                            autoScrollSpeed = when {
                                y < edgePx -> -maxSpeedPx * (1f - y / edgePx).coerceIn(0.2f, 1f)
                                y > size.height - edgePx ->
                                    maxSpeedPx * (1f - (size.height - y) / edgePx).coerceIn(0.2f, 1f)
                                else -> 0f
                            }
                        },
                        onDragEnd = { reset() },
                        onDragCancel = { reset() },
                    )
                },
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            entries.forEach { entry ->
                when (entry) {
                    is GridEntry.Folder -> item(key = entry.key, span = { GridItemSpan(maxLineSpan) }, contentType = "folder") {
                        FolderRow(entry.folder.name, entry.folder.fileCount, entry.folder.totalBytes) {
                            onFolderClick(entry.folder)
                        }
                    }
                    is GridEntry.Header -> item(key = entry.key, span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        val allSelected = entry.ids.isNotEmpty() && selection.selected.containsAll(entry.ids)
                        MonthHeader(
                            month = entry.month,
                            count = entry.ids.size,
                            bytes = entry.bytes,
                            allSelected = allSelected,
                            onToggleGroup = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val next = HashSet(selection.selected)
                                if (allSelected) next.removeAll(entry.ids.toSet()) else next.addAll(entry.ids)
                                onSelectionChange(next)
                            },
                        )
                    }
                    is GridEntry.Item -> item(
                        key = entry.key,
                        span = { if (layout == FileLayout.LIST) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                        contentType = layout,
                    ) {
                        val file = entry.file
                        val isSelected = file.id in selection.selected
                        val onClick: () -> Unit = {
                            if (selection.active) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggle(file.id)
                            } else if (onOpen != null) {
                                onOpen(file)
                            } else {
                                details = file
                            }
                        }
                        when (layout) {
                            FileLayout.GRID -> SelectableCell(file, selection.active, isSelected, trayActions[file.id], file.id in backedUpIds, onClick)
                            FileLayout.LIST -> SelectableRow(file, selection.active, isSelected, trayActions[file.id], file.id in backedUpIds, onClick)
                        }
                    }
                }
            }
        }

        peek?.let { PeekOverlay(it) }
    }

    details?.let { file ->
        FileDetailsDialog(
            file = file,
            onToggleLock = {
                onToggleLock(file)
                details = null
            },
            onDismiss = { details = null },
        )
    }
}

private fun buildEntries(folders: List<FolderTotal>, files: List<FileEntity>, groupByMonth: Boolean): List<GridEntry> {
    val out = ArrayList<GridEntry>(folders.size + files.size + 16)
    folders.forEach { out += GridEntry.Folder(it) }
    if (!groupByMonth) {
        files.forEach { out += GridEntry.Item(it) }
        return out
    }
    var i = 0
    while (i < files.size) {
        val month = DateGroups.monthOf(files[i].modifiedAt)
        var j = i
        var bytes = 0L
        while (j < files.size && DateGroups.monthOf(files[j].modifiedAt) == month) {
            bytes += files[j].sizeBytes
            j++
        }
        val group = files.subList(i, j)
        out += GridEntry.Header(month, group.map { it.id }, bytes)
        group.forEach { out += GridEntry.Item(it) }
        i = j
    }
    return out
}

@Composable
private fun MonthHeader(month: YearMonth, count: Int, bytes: Long, allSelected: Boolean, onToggleGroup: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.action_select_group), onClick = onToggleGroup)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(month.format(monthFormatter), style = MaterialTheme.typography.titleSmall)
            Text(
                countAndSize(count, bytes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onToggleGroup) {
            SelectionMark(selected = allSelected, contentDescription = stringResource(R.string.action_select_group))
        }
    }
}

@Composable
private fun SelectionMark(selected: Boolean, contentDescription: String?, modifier: Modifier = Modifier) {
    if (selected) {
        Icon(
            painterResource(R.drawable.ic_check),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .padding(3.dp),
        )
    } else {
        Box(
            modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape),
        )
    }
}

@Composable
fun TrayBadge(action: TrayAction, modifier: Modifier = Modifier) {
    val (icon, label) = when (action) {
        TrayAction.DELETE -> R.drawable.ic_delete to R.string.tray_action_delete
        TrayAction.COPY_TO_SSD -> R.drawable.ic_nav_backup to R.string.tray_action_copy
        TrayAction.MOVE_TO_SSD -> R.drawable.ic_move to R.string.tray_action_move
        TrayAction.LATER -> R.drawable.ic_later to R.string.tray_action_later
    }
    Icon(
        painterResource(icon),
        contentDescription = stringResource(label),
        tint = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(3.dp),
    )
}

@Composable
private fun SelectableCell(file: FileEntity, active: Boolean, selected: Boolean, trayAction: TrayAction?, backedUp: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(2.dp)
            .semantics { this.selected = selected }
            .clickable(role = Role.Checkbox, onClick = onClick),
    ) {
        Column {
            FileThumbnail(
                file,
                Modifier
                    .fillMaxWidth()
                    .padding(if (selected) 8.dp else 0.dp)
                    .aspectRatio(1f),
            )
            if (file.kind != FileKind.IMAGE && file.kind != FileKind.VIDEO) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.padding(2.dp),
                )
            }
        }
        if (active) {
            SelectionMark(selected, contentDescription = null, modifier = Modifier.padding(6.dp).align(Alignment.TopStart))
        }
        if (trayAction != null) {
            TrayBadge(trayAction, Modifier.padding(6.dp).align(Alignment.TopEnd))
        }
        if (backedUp) {
            BackedUpBadge(Modifier.padding(6.dp).align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun SelectableRow(file: FileEntity, active: Boolean, selected: Boolean, trayAction: TrayAction?, backedUp: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected }
            .clickable(role = Role.Checkbox, onClick = onClick)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (active) SelectionMark(selected, contentDescription = null)
        FileThumbnail(file, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(
                stringResource(R.string.file_size_date, ByteFormat.format(file.sizeBytes), formatDate(file.modifiedAt)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (backedUp) BackedUpBadge()
        if (trayAction != null) TrayBadge(trayAction)
    }
}

/** "Backed up ✓" (brief 5.3): the file has an up-to-date copy on a backup drive. */
@Composable
fun BackedUpBadge(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_check),
        contentDescription = stringResource(R.string.backed_up),
        tint = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
            .padding(3.dp),
    )
}

/** Full-size preview shown while a finger is held on an item in selection mode. */
@Composable
private fun PeekOverlay(file: FileEntity) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.85f))
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (file.kind == FileKind.IMAGE || file.kind == FileKind.VIDEO) {
                AsyncImage(
                    model = Volumes.fileOf(file.volumeId, file.relativePath),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            } else {
                Icon(
                    painterResource(R.drawable.ic_file),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(96.dp),
                )
            }
            Text(file.name, color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.file_size_date, ByteFormat.format(file.sizeBytes), formatDate(file.modifiedAt)),
                color = MaterialTheme.colorScheme.inverseOnSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(file.parentPath, color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodySmall)
        }
    }
}
