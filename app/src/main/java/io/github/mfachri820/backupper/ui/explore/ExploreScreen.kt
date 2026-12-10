package io.github.mfachri820.backupper.ui.explore

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.Explore
import io.github.mfachri820.backupper.domain.ExploreSection
import io.github.mfachri820.backupper.domain.ExploreSort
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.FolderPaths
import io.github.mfachri820.backupper.ui.files.FileThumbnail
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.volume.VolumeSwitcher
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ExploreScreen(
    onOpenFile: (FileSource, Long) -> Unit,
    viewModel: ExploreViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ExploreContent(
        state = state,
        onSortChange = viewModel::setSort,
        onFolderChange = viewModel::setFolder,
        onIncludeVideosChange = viewModel::setIncludeVideos,
        // The viewer pages through the same folder and order as the grid.
        onOpenFile = { id -> onOpenFile(FileSource.Explore(state.query), id) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreContent(
    state: ExploreUiState,
    onSortChange: (ExploreSort) -> Unit,
    onFolderChange: (String?) -> Unit,
    onIncludeVideosChange: (Boolean) -> Unit,
    onOpenFile: (Long) -> Unit,
) {
    val gridState = rememberLazyGridState()

    // Back to the top when the user picks another sort or folder, but not when returning to the tab.
    var shownQuery by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.query, state.loading) {
        if (state.loading) return@LaunchedEffect
        val q = state.query.encode()
        if (shownQuery != null && shownQuery != q) gridState.scrollToItem(0)
        shownQuery = q
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(stringResource(R.string.nav_explore))
                    if (!state.loading) {
                        Text(
                            if (state.query.includeVideos) {
                                pluralStringResource(R.plurals.explore_items, state.shownCount, formatCount(state.shownCount))
                            } else {
                                pluralStringResource(R.plurals.explore_photos, state.shownCount, formatCount(state.shownCount))
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            actions = {
                SortMenu(state.query.sort, state.query.includeVideos, onSortChange, onIncludeVideosChange)
            },
        )
        VolumeSwitcher(Modifier.padding(horizontal = 8.dp))
        when {
            state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> {
                if (state.folders.size > 1) {
                    FolderChips(state, onFolderChange)
                }
                if (state.groups.isEmpty()) {
                    Text(
                        stringResource(R.string.explore_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(24.dp),
                    )
                } else {
                    PhotoGrid(state, gridState, onOpenFile)
                }
            }
        }
    }
}

@Composable
private fun PhotoGrid(state: ExploreUiState, gridState: LazyGridState, onOpenFile: (Long) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        state = gridState,
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.onThisDay.isNotEmpty()) {
            item(key = "on_this_day", span = { GridItemSpan(maxLineSpan) }, contentType = "on_this_day") {
                OnThisDay(state, onOpenFile)
            }
        }
        state.groups.forEachIndexed { i, group ->
            if (group.section != ExploreSection.All) {
                item(key = "header_$i", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SectionHeader(group)
                }
            }
            items(group.files, key = { it.id }, contentType = { "photo" }) { file ->
                PhotoCell(file, onClick = { onOpenFile(file.id) })
            }
        }
    }
}

@Composable
private fun SortMenu(
    sort: ExploreSort,
    includeVideos: Boolean,
    onSortChange: (ExploreSort) -> Unit,
    onIncludeVideosChange: (Boolean) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.action_sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ExploreSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.labelRes())) },
                    leadingIcon = { RadioButton(selected = option == sort, onClick = null) },
                    onClick = {
                        onSortChange(option)
                        open = false
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.explore_include_videos)) },
                leadingIcon = { Checkbox(checked = includeVideos, onCheckedChange = null) },
                onClick = {
                    onIncludeVideosChange(!includeVideos)
                    open = false
                },
            )
        }
    }
}

@Composable
private fun FolderChips(state: ExploreUiState, onFolderChange: (String?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = state.query.folder == null,
                onClick = { onFolderChange(null) },
                label = { Text(stringResource(R.string.explore_folder_chip, stringResource(R.string.explore_all_folders), formatCount(state.totalCount))) },
            )
        }
        items(state.folders, key = { "f:" + it.path }) { folder ->
            FilterChip(
                selected = state.query.folder == folder.path,
                onClick = { onFolderChange(folder.path) },
                label = { Text(stringResource(R.string.explore_folder_chip, folderName(folder.path), formatCount(folder.count))) },
            )
        }
    }
}

@Composable
private fun OnThisDay(state: ExploreUiState, onOpenFile: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.explore_on_this_day),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.onThisDay, key = { it.id }) { file ->
                val years = Explore.yearsAgo(file.modifiedAt, state.today, zone)
                Column(
                    Modifier
                        .width(140.dp)
                        .clickable(onClickLabel = stringResource(R.string.action_open_photo)) { onOpenFile(file.id) },
                ) {
                    FileThumbnail(file, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(
                        pluralStringResource(R.plurals.explore_years_ago, years, years),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(group: ExploreGroup) {
    val (title, subtitle) = when (val s = group.section) {
        is ExploreSection.Month -> monthTitle(s.year, s.month) to null
        is ExploreSection.Letter -> s.letter to null
        is ExploreSection.Folder -> folderName(s.path) to s.path.ifEmpty { null }
        ExploreSection.All -> "" to null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        Text(
            formatCount(group.files.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PhotoCell(file: FileEntity, onClick: () -> Unit) {
    FileThumbnail(
        file,
        Modifier
            .aspectRatio(1f)
            .clickable(onClickLabel = stringResource(R.string.action_open_photo), onClick = onClick)
            .semantics { contentDescription = file.name },
    )
}

@Composable
private fun folderName(path: String): String =
    if (path.isEmpty()) stringResource(R.string.internal_storage) else FolderPaths.nameOf(path)

/** "December 2025", in the device's language and order. */
private fun monthTitle(year: Int, month: Int): String {
    val locale = Locale.getDefault()
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMyyyy")
    return YearMonth.of(year, month).format(DateTimeFormatter.ofPattern(pattern, locale))
}

@StringRes
private fun ExploreSort.labelRes(): Int = when (this) {
    ExploreSort.NEWEST -> R.string.explore_sort_newest
    ExploreSort.OLDEST -> R.string.explore_sort_oldest
    ExploreSort.NAME_AZ -> R.string.explore_sort_name_az
    ExploreSort.NAME_ZA -> R.string.explore_sort_name_za
    ExploreSort.LARGEST -> R.string.explore_sort_largest
    ExploreSort.FOLDER -> R.string.explore_sort_folder
}
