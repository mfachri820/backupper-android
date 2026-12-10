package io.github.mfachri820.backupper.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.ui.volume.VolumeSwitcher
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate
import io.github.mfachri820.backupper.ui.files.labelRes
import io.github.mfachri820.backupper.ui.selection.SelectableFileGrid
import io.github.mfachri820.backupper.ui.selection.SelectionScaffold

@Composable
fun BrowseScreen(
    onOpenFolder: (String) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    onOpenFile: (FileSource, Long) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SelectionScaffold(
        selection = state.selection,
        files = state.visibleFiles,
        onExit = viewModel.selection::exit,
        onSelectAll = viewModel::selectAll,
        onInvert = viewModel::invertSelection,
        onSelectByRule = viewModel::selectByRule,
        onAddToTray = viewModel.selection::addToTray,
        normalTopBar = { SearchField(state.query, viewModel::setQuery) },
    ) { modifier ->
        BrowseBody(state, viewModel, onOpenFolder, onOpenKind, onOpenFile, modifier)
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_clear_search))
                }
            }
        },
        modifier = Modifier
            .statusBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseBody(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    onOpenFolder: (String) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    onOpenFile: (FileSource, Long) -> Unit,
    modifier: Modifier,
) {
    Column(modifier) {
        val results = state.searchResults
        if (results != null) {
            state.driveMatches.take(5).forEach { m ->
                Text(
                    stringResource(R.string.on_drive_match, m.sourcePath.substringAfterLast('/'), m.driveLabel, formatDate(m.backedUpAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            Text(
                pluralStringResource(R.plurals.search_result_count, results.size, formatCount(results.size)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            SelectableFileGrid(
                folders = emptyList(),
                files = results,
                layout = FileLayout.LIST,
                groupByMonth = false,
                selection = state.selection,
                trayActions = state.trayActions,
                onSelectionChange = viewModel.selection::set,
                onToggle = viewModel.selection::toggle,
                onFolderClick = {},
                onToggleLock = viewModel::toggleLock,
                emptyText = stringResource(R.string.search_empty),
                onOpen = { onOpenFile(FileSource.Search(state.query.trim()), it.id) },
            )
            return@Column
        }

        VolumeSwitcher(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
            Tab(
                selected = state.tab == BrowseTab.FOLDERS,
                onClick = { viewModel.setTab(BrowseTab.FOLDERS) },
                text = { Text(stringResource(R.string.tab_folders)) },
            )
            Tab(
                selected = state.tab == BrowseTab.KINDS,
                onClick = { viewModel.setTab(BrowseTab.KINDS) },
                text = { Text(stringResource(R.string.tab_kinds)) },
            )
        }

        when (state.tab) {
            BrowseTab.FOLDERS -> SelectableFileGrid(
                folders = state.rootFolders,
                files = state.rootFiles,
                layout = FileLayout.LIST,
                groupByMonth = false,
                selection = state.selection,
                trayActions = state.trayActions,
                onSelectionChange = viewModel.selection::set,
                onToggle = viewModel.selection::toggle,
                onFolderClick = { onOpenFolder(it.name) },
                onToggleLock = viewModel::toggleLock,
                emptyText = stringResource(R.string.index_empty),
                onOpen = { onOpenFile(FileSource.Folder(""), it.id) },
            )
            BrowseTab.KINDS -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(state.kinds, key = { it.kind }) { total ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenKind(total.kind) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(total.kind.labelRes()), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            countAndSize(total.fileCount, total.totalBytes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
