package io.github.mfachri820.backupper.ui.explore

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.TextButton
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.Explore
import io.github.mfachri820.backupper.domain.ExploreLayout
import io.github.mfachri820.backupper.domain.ExploreSection
import io.github.mfachri820.backupper.domain.ExploreSort
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.FolderPaths
import io.github.mfachri820.backupper.ui.files.FileThumbnail
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate
import io.github.mfachri820.backupper.ui.volume.VolumeSwitcher
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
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
        actions = ExploreActions(
            onSortChange = viewModel::setSort,
            onFolderChange = viewModel::setFolder,
            onIncludeVideosChange = viewModel::setIncludeVideos,
            onLayoutChange = viewModel::setLayout,
            onCaptionsChange = viewModel::setCaptions,
            onDateRange = viewModel::setDateRange,
            onClearDates = viewModel::clearDateRange,
            // The viewer pages through the same folder and order as the grid.
            onOpenFile = { id -> onOpenFile(FileSource.Explore(state.query), id) },
        ),
    )
}

class ExploreActions(
    val onSortChange: (ExploreSort) -> Unit,
    val onFolderChange: (String?) -> Unit,
    val onIncludeVideosChange: (Boolean) -> Unit,
    val onLayoutChange: (ExploreLayout) -> Unit,
    val onCaptionsChange: (Boolean) -> Unit,
    val onDateRange: (LocalDate, LocalDate) -> Unit,
    val onClearDates: () -> Unit,
    val onOpenFile: (Long) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreContent(state: ExploreUiState, actions: ExploreActions) {
    val gridState = rememberLazyGridState()
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var pickDates by rememberSaveable { mutableStateOf(false) }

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
                // Quick size switch; pinching the grid does the same.
                val nextLayout = state.layout.next()
                IconButton(onClick = { actions.onLayoutChange(nextLayout) }) {
                    Icon(
                        painterResource(nextLayout.iconRes()),
                        contentDescription = stringResource(R.string.explore_layout_switch, stringResource(nextLayout.labelRes())),
                    )
                }
                IconButton(onClick = { showOptions = true }) {
                    Icon(painterResource(R.drawable.ic_tune), contentDescription = stringResource(R.string.explore_options))
                }
            },
        )
        VolumeSwitcher(Modifier.padding(horizontal = 12.dp))
        when {
            state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> {
                FilterChips(state, actions, onPickDates = { pickDates = true })
                if (state.groups.isEmpty()) {
                    Text(
                        stringResource(if (state.query.hasDateRange) R.string.explore_empty_range else R.string.explore_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(24.dp),
                    )
                } else {
                    PhotoGrid(state, gridState, actions)
                }
            }
        }
    }

    if (pickDates) {
        DateRangeDialog(
            from = state.query.from,
            until = state.query.until,
            onDismiss = { pickDates = false },
            onConfirm = { first, last ->
                pickDates = false
                actions.onDateRange(first, last)
            },
        )
    }

    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }) {
            OptionsSheet(state, actions)
        }
    }
}

/** Cycles through the sizes, from big back to small. */
private fun ExploreLayout.next(): ExploreLayout = ExploreLayout.entries[(ordinal + 1) % ExploreLayout.entries.size]

@StringRes
private fun ExploreLayout.labelRes(): Int = when (this) {
    ExploreLayout.COMPACT -> R.string.explore_layout_compact
    ExploreLayout.COMFORTABLE -> R.string.explore_layout_comfortable
    ExploreLayout.LARGE -> R.string.explore_layout_large
    ExploreLayout.FEED -> R.string.explore_layout_feed
}

@DrawableRes
private fun ExploreLayout.iconRes(): Int = when (this) {
    ExploreLayout.COMPACT -> R.drawable.ic_grid_small
    ExploreLayout.COMFORTABLE -> R.drawable.ic_grid
    ExploreLayout.LARGE -> R.drawable.ic_grid_large
    ExploreLayout.FEED -> R.drawable.ic_view_feed
}

private fun ExploreLayout.columns(): GridCells = when (this) {
    ExploreLayout.COMPACT -> GridCells.Adaptive(minSize = 88.dp)
    ExploreLayout.COMFORTABLE -> GridCells.Adaptive(minSize = 140.dp)
    ExploreLayout.LARGE -> GridCells.Adaptive(minSize = 200.dp)
    ExploreLayout.FEED -> GridCells.Fixed(1)
}

private fun ExploreLayout.spacing(): Dp = when (this) {
    ExploreLayout.COMPACT -> 2.dp
    ExploreLayout.COMFORTABLE -> 6.dp
    ExploreLayout.LARGE -> 10.dp
    ExploreLayout.FEED -> 16.dp
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsSheet(state: ExploreUiState, actions: ExploreActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.explore_options), style = MaterialTheme.typography.titleLarge)

        Text(stringResource(R.string.explore_photo_size), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExploreLayout.entries.forEach { layout ->
                FilterChip(
                    selected = state.layout == layout,
                    onClick = { actions.onLayoutChange(layout) },
                    label = { Text(stringResource(layout.labelRes())) },
                    leadingIcon = { Icon(painterResource(layout.iconRes()), contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
        Text(
            stringResource(R.string.explore_pinch_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text(stringResource(R.string.action_sort), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExploreSort.entries.forEach { option ->
                FilterChip(
                    selected = state.query.sort == option,
                    onClick = { actions.onSortChange(option) },
                    label = { Text(stringResource(option.labelRes())) },
                )
            }
        }

        SwitchRow(stringResource(R.string.explore_include_videos), state.query.includeVideos, actions.onIncludeVideosChange)
        SwitchRow(stringResource(R.string.explore_show_dates), state.captions, actions.onCaptionsChange)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Two-finger pinch on the grid: spread for bigger photos, pinch for smaller. One-finger scrolling is untouched. */
private fun Modifier.pinchToResize(layout: ExploreLayout, onChange: (ExploreLayout) -> Unit): Modifier =
    pointerInput(layout) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var zoom = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    zoom *= event.calculateZoom()
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            when {
                zoom > 1.25f -> onChange(layout.bigger())
                zoom < 0.8f -> onChange(layout.smaller())
            }
        }
    }

@Composable
private fun PhotoGrid(state: ExploreUiState, gridState: LazyGridState, actions: ExploreActions) {
    val layout = state.layout
    val onLayoutChange by rememberUpdatedState(actions.onLayoutChange)
    val gap = layout.spacing()
    LazyVerticalGrid(
        columns = layout.columns(),
        state = gridState,
        contentPadding = PaddingValues(horizontal = if (layout == ExploreLayout.COMPACT) 2.dp else 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
        modifier = Modifier
            .fillMaxSize()
            .pinchToResize(layout) { onLayoutChange(it) },
    ) {
        if (state.onThisDay.isNotEmpty()) {
            item(key = "on_this_day", span = { GridItemSpan(maxLineSpan) }, contentType = "on_this_day") {
                OnThisDay(state, actions.onOpenFile)
            }
        }
        state.groups.forEachIndexed { i, group ->
            if (group.section != ExploreSection.All) {
                item(key = "header_$i", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SectionHeader(group, large = layout >= ExploreLayout.LARGE)
                }
            }
            items(group.files, key = { it.id }, contentType = { "photo" }) { file ->
                PhotoCell(file, layout, state.captions, onClick = { actions.onOpenFile(file.id) })
            }
        }
    }
}

/** Dates first, then "All folders" and one chip per folder. */
@Composable
private fun FilterChips(state: ExploreUiState, actions: ExploreActions, onPickDates: () -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "dates") {
            val q = state.query
            FilterChip(
                selected = q.hasDateRange,
                onClick = onPickDates,
                label = {
                    Text(
                        if (q.hasDateRange) {
                            stringResource(
                                R.string.explore_date_range,
                                q.from?.let { formatDate(it) } ?: "…",
                                q.until?.let { formatDate(it - 1) } ?: "…",
                            )
                        } else {
                            stringResource(R.string.explore_any_date)
                        },
                    )
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = if (q.hasDateRange) {
                    {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.explore_clear_dates),
                            modifier = Modifier
                                .size(18.dp)
                                .clickable(onClickLabel = stringResource(R.string.explore_clear_dates), onClick = actions.onClearDates),
                        )
                    }
                } else {
                    null
                },
            )
        }
        if (state.folders.size > 1) {
            item(key = "all") {
                FilterChip(
                    selected = state.query.folder == null,
                    onClick = { actions.onFolderChange(null) },
                    label = { Text(stringResource(R.string.explore_folder_chip, stringResource(R.string.explore_all_folders), formatCount(state.totalCount))) },
                )
            }
            items(state.folders, key = { "f:" + it.path }) { folder ->
                FilterChip(
                    selected = state.query.folder == folder.path,
                    onClick = { actions.onFolderChange(folder.path) },
                    label = { Text(stringResource(R.string.explore_folder_chip, folderName(folder.path), formatCount(folder.count))) },
                )
            }
        }
    }
}

/**
 * Pick a first and last day (or just one day). The picker works in UTC midnights; the result is
 * turned into whole local days by the view model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeDialog(from: Long?, until: Long?, onDismiss: () -> Unit, onConfirm: (LocalDate, LocalDate) -> Unit) {
    val zone = ZoneId.systemDefault()
    fun toPicker(ms: Long?): Long? =
        ms?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
    fun fromPicker(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = toPicker(from),
        initialSelectedEndDateMillis = toPicker(until?.minus(1)),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    state.selectedStartDateMillis?.let { start ->
                        val first = fromPicker(start)
                        onConfirm(first, state.selectedEndDateMillis?.let { fromPicker(it) } ?: first)
                    }
                },
            ) { Text(stringResource(R.string.action_show)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DateRangePicker(
            state = state,
            title = { Text(stringResource(R.string.explore_pick_dates), modifier = Modifier.padding(start = 24.dp, top = 16.dp)) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OnThisDay(state: ExploreUiState, onOpenFile: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.explore_on_this_day),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.onThisDay, key = { it.id }) { file ->
                val years = Explore.yearsAgo(file.modifiedAt, state.today, zone)
                Column(
                    Modifier
                        .width(220.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClickLabel = stringResource(R.string.action_open_photo)) { onOpenFile(file.id) },
                ) {
                    FileThumbnail(file, Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(RoundedCornerShape(20.dp)))
                    Text(
                        pluralStringResource(R.plurals.explore_years_ago, years, years),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                    )
                    Text(
                        formatDate(file.modifiedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(group: ExploreGroup, large: Boolean) {
    val (title, subtitle) = when (val s = group.section) {
        is ExploreSection.Month -> monthTitle(s.year, s.month) to null
        is ExploreSection.Letter -> s.letter to null
        is ExploreSection.Folder -> folderName(s.path) to s.path.ifEmpty { null }
        ExploreSection.All -> "" to null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = if (large) 20.dp else 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
private fun PhotoCell(file: FileEntity, layout: ExploreLayout, captions: Boolean, onClick: () -> Unit) {
    val corner = when (layout) {
        ExploreLayout.COMPACT -> 4.dp
        ExploreLayout.COMFORTABLE -> 10.dp
        ExploreLayout.LARGE -> 16.dp
        ExploreLayout.FEED -> 20.dp
    }
    // The feed shows each photo in its own shape; grids crop to squares.
    val ratio = if (layout == ExploreLayout.FEED) naturalRatio(file) else 1f
    val showCaption = captions && layout != ExploreLayout.COMPACT
    Column(
        Modifier
            .clip(RoundedCornerShape(corner))
            .clickable(onClickLabel = stringResource(R.string.action_open_photo), onClick = onClick)
            .semantics { contentDescription = file.name },
    ) {
        FileThumbnail(file, Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(corner)))
        if (showCaption) {
            Spacer(Modifier.height(4.dp))
            Text(
                formatDate(file.modifiedAt),
                style = if (layout == ExploreLayout.FEED) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (layout == ExploreLayout.FEED) {
                Text(
                    folderName(file.parentPath),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** Width/height from the index when known (kept between portrait 1:2 and panorama 2:1), else 4:3. */
private fun naturalRatio(file: FileEntity): Float {
    val w = file.width ?: 0
    val h = file.height ?: 0
    return if (w > 0 && h > 0) (w.toFloat() / h).coerceIn(0.5f, 2f) else 4f / 3f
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
