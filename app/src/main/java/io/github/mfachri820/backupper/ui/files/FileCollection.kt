package io.github.mfachri820.backupper.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.domain.FileSort

/**
 * Folders (always full-width rows) followed by files as a list or a grid.
 * Keys are stable (folder name / file id) so scrolling and updates stay smooth.
 */
@Composable
fun FileCollection(
    folders: List<FolderTotal>,
    files: List<FileEntity>,
    layout: FileLayout,
    onFolderClick: (FolderTotal) -> Unit,
    modifier: Modifier = Modifier,
    emptyText: String? = null,
) {
    var details by remember { mutableStateOf<FileEntity?>(null) }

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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        items(folders, key = { "d:" + it.name }, span = { GridItemSpan(maxLineSpan) }) { folder ->
            FolderRow(folder.name, folder.fileCount, folder.totalBytes) { onFolderClick(folder) }
        }
        items(
            files,
            key = { it.id },
            span = { if (layout == FileLayout.LIST) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
            contentType = { layout },
        ) { file ->
            when (layout) {
                FileLayout.LIST -> FileRow(file) { details = file }
                FileLayout.GRID -> FileGridCell(file) { details = file }
            }
        }
    }

    details?.let { FileDetailsDialog(it) { details = null } }
}

/** Top-bar actions: list/grid toggle and a sort menu. */
@Composable
fun SortAndLayoutActions(
    sort: FileSort,
    layout: FileLayout,
    onSortChange: (FileSort) -> Unit,
    onLayoutChange: (FileLayout) -> Unit,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { onLayoutChange(if (layout == FileLayout.LIST) FileLayout.GRID else FileLayout.LIST) }) {
        if (layout == FileLayout.LIST) {
            Icon(painterResource(R.drawable.ic_grid), contentDescription = stringResource(R.string.action_show_grid))
        } else {
            Icon(painterResource(R.drawable.ic_list), contentDescription = stringResource(R.string.action_show_list))
        }
    }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.action_sort))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            FileSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.labelRes())) },
                    leadingIcon = { RadioButton(selected = option == sort, onClick = null) },
                    onClick = {
                        onSortChange(option)
                        menuOpen = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

fun FileSort.labelRes(): Int = when (this) {
    FileSort.DATE -> R.string.sort_date
    FileSort.SIZE -> R.string.sort_size
    FileSort.NAME -> R.string.sort_name
}
