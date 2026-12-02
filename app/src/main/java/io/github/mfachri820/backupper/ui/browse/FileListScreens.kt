package io.github.mfachri820.backupper.ui.browse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.ui.importance.titleRes
import io.github.mfachri820.backupper.domain.FolderPaths
import io.github.mfachri820.backupper.ui.files.SortAndLayoutActions
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.labelRes
import io.github.mfachri820.backupper.ui.selection.SelectableFileGrid
import io.github.mfachri820.backupper.ui.selection.SelectionScaffold

@Composable
fun FolderScreen(
    onOpenFolder: (String) -> Unit,
    onOpenFile: (FileSource, Long) -> Unit,
    onBack: () -> Unit,
    viewModel: FolderViewModel = hiltViewModel(),
) {
    val title = if (viewModel.path.isEmpty()) stringResource(R.string.internal_storage) else FolderPaths.nameOf(viewModel.path)
    FileListScreen(
        viewModel = viewModel,
        title = title,
        subtitle = { viewModel.path.ifEmpty { null } },
        onBack = onBack,
        onOpenFolder = { name -> onOpenFolder(FolderPaths.join(viewModel.path, name)) },
        onOpenFile = onOpenFile,
        emptyText = stringResource(R.string.folder_empty),
    )
}

@Composable
fun KindScreen(
    onOpenFile: (FileSource, Long) -> Unit,
    onBack: () -> Unit,
    viewModel: KindViewModel = hiltViewModel(),
) {
    FileListScreen(
        viewModel = viewModel,
        title = stringResource(viewModel.kind.labelRes()),
        subtitle = { state -> if (state.loading) null else countAndSize(state.files.size, state.files.sumOf { it.sizeBytes }) },
        onBack = onBack,
        onOpenFolder = {},
        onOpenFile = onOpenFile,
        emptyText = stringResource(R.string.kind_empty),
    )
}

/** A smart group or the Decide-later inbox (brief 5.4: "Review"). */
@Composable
fun GroupScreen(
    onOpenFile: (FileSource, Long) -> Unit,
    onTriage: (FileSource) -> Unit,
    onBack: () -> Unit,
    viewModel: GroupViewModel = hiltViewModel(),
) {
    val source = viewModel.source
    val title = when (source) {
        is FileSource.Group -> stringResource(source.group.titleRes())
        else -> stringResource(R.string.inbox_title)
    }
    FileListScreen(
        viewModel = viewModel,
        title = title,
        subtitle = { state -> if (state.loading) null else countAndSize(state.files.size, state.files.sumOf { it.sizeBytes }) },
        onBack = onBack,
        onOpenFolder = {},
        onOpenFile = onOpenFile,
        emptyText = stringResource(R.string.group_empty),
        extraActions = {
            IconButton(onClick = { onTriage(source) }) {
                Icon(painterResource(R.drawable.ic_cards), contentDescription = stringResource(R.string.action_triage))
            }
            val jevAvailable by viewModel.jevAvailable.collectAsStateWithLifecycle()
            if (jevAvailable) {
                IconButton(onClick = viewModel::askJev) {
                    Icon(painterResource(R.drawable.ic_spark), contentDescription = stringResource(R.string.action_ask_jev))
                }
            }
            if (viewModel.isDuplicates) {
                IconButton(onClick = { viewModel.selectDuplicateExtras() }) {
                    Icon(painterResource(R.drawable.ic_copies), contentDescription = stringResource(R.string.action_select_extras))
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileListScreen(
    viewModel: FileListViewModel,
    title: String,
    subtitle: @Composable (FileListUiState) -> String?,
    onBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenFile: (FileSource, Long) -> Unit,
    emptyText: String,
    extraActions: @Composable () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SelectionScaffold(
        selection = state.selection,
        files = state.files,
        onExit = viewModel.selection::exit,
        onSelectAll = viewModel::selectAll,
        onInvert = viewModel::invertSelection,
        onSelectByRule = viewModel::selectByRule,
        onAddToTray = viewModel.selection::addToTray,
        normalTopBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle(state)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    extraActions()
                    IconButton(onClick = viewModel.selection::activate) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.action_select))
                    }
                    SortAndLayoutActions(state.sort, state.layout, viewModel::setSort, viewModel::setLayout)
                },
            )
        },
    ) { modifier ->
        if (state.loading) {
            LinearProgressIndicator(modifier.fillMaxWidth())
        } else {
            SelectableFileGrid(
                folders = state.folders,
                files = state.files,
                layout = state.layout,
                groupByMonth = state.sort == FileSort.DATE,
                selection = state.selection,
                trayActions = state.trayActions,
                onSelectionChange = viewModel.selection::set,
                onToggle = viewModel.selection::toggle,
                onFolderClick = { onOpenFolder(it.name) },
                onToggleLock = viewModel::toggleLock,
                modifier = modifier,
                emptyText = emptyText,
                onOpen = { file -> onOpenFile(viewModel.source, file.id) },
                backedUpIds = state.backedUp,
            )
        }
    }
}
