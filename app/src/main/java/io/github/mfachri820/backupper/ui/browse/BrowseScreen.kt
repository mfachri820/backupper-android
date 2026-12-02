package io.github.mfachri820.backupper.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.ui.files.FileCollection
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.labelRes

@Composable
fun BrowseScreen(
    onOpenFolder: (String) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BrowseContent(
        state = state,
        onQueryChange = viewModel::setQuery,
        onTabChange = viewModel::setTab,
        onOpenFolder = onOpenFolder,
        onOpenKind = onOpenKind,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseContent(
    state: BrowseUiState,
    onQueryChange: (String) -> Unit,
    onTabChange: (BrowseTab) -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenKind: (FileKind) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_clear_search))
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        val results = state.searchResults
        if (results != null) {
            Text(
                pluralStringResource(R.plurals.search_result_count, results.size, formatCount(results.size)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            FileCollection(
                folders = emptyList(),
                files = results,
                layout = FileLayout.LIST,
                onFolderClick = {},
                emptyText = stringResource(R.string.search_empty),
            )
            return@Column
        }

        PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
            Tab(
                selected = state.tab == BrowseTab.FOLDERS,
                onClick = { onTabChange(BrowseTab.FOLDERS) },
                text = { Text(stringResource(R.string.tab_folders)) },
            )
            Tab(
                selected = state.tab == BrowseTab.KINDS,
                onClick = { onTabChange(BrowseTab.KINDS) },
                text = { Text(stringResource(R.string.tab_kinds)) },
            )
        }

        when (state.tab) {
            BrowseTab.FOLDERS -> FileCollection(
                folders = state.rootFolders,
                files = state.rootFiles,
                layout = FileLayout.LIST,
                onFolderClick = { folder: FolderTotal -> onOpenFolder(folder.name) },
                emptyText = stringResource(R.string.index_empty),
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
