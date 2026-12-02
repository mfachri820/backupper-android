package io.github.mfachri820.backupper.ui.browse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.FolderPaths
import io.github.mfachri820.backupper.ui.files.FileCollection
import io.github.mfachri820.backupper.ui.files.SortAndLayoutActions
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.labelRes

@Composable
fun FolderScreen(
    onOpenFolder: (String) -> Unit,
    onBack: () -> Unit,
    viewModel: FolderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val title = if (viewModel.path.isEmpty()) stringResource(R.string.internal_storage) else FolderPaths.nameOf(viewModel.path)
    FileListContent(
        title = title,
        subtitle = viewModel.path.ifEmpty { null },
        state = state,
        onBack = onBack,
        onSortChange = viewModel::setSort,
        onLayoutChange = viewModel::setLayout,
        onOpenFolder = { name -> onOpenFolder(FolderPaths.join(viewModel.path, name)) },
        emptyText = stringResource(R.string.folder_empty),
    )
}

@Composable
fun KindScreen(
    onBack: () -> Unit,
    viewModel: KindViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    FileListContent(
        title = stringResource(viewModel.kind.labelRes()),
        subtitle = if (state.loading) null else countAndSize(state.files.size, state.files.sumOf { it.sizeBytes }),
        state = state,
        onBack = onBack,
        onSortChange = viewModel::setSort,
        onLayoutChange = viewModel::setLayout,
        onOpenFolder = {},
        emptyText = stringResource(R.string.kind_empty),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileListContent(
    title: String,
    subtitle: String?,
    state: FileListUiState,
    onBack: () -> Unit,
    onSortChange: (io.github.mfachri820.backupper.domain.FileSort) -> Unit,
    onLayoutChange: (io.github.mfachri820.backupper.domain.FileLayout) -> Unit,
    onOpenFolder: (String) -> Unit,
    emptyText: String,
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = { SortAndLayoutActions(state.sort, state.layout, onSortChange, onLayoutChange) },
        )
        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            FileCollection(
                folders = state.folders,
                files = state.files,
                layout = state.layout,
                onFolderClick = { onOpenFolder(it.name) },
                emptyText = emptyText,
            )
        }
    }
}
