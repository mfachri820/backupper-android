package io.github.mfachri820.backupper.ui.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.FileIndexRepository
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.ui.navigation.FolderRoute
import io.github.mfachri820.backupper.ui.navigation.KindRoute
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

data class FileListUiState(
    val loading: Boolean = true,
    val folders: List<FolderTotal> = emptyList(),
    val files: List<FileEntity> = emptyList(),
    val sort: FileSort = FileSort.DATE,
    val layout: FileLayout = FileLayout.LIST,
)

/** Shared by the folder and kind screens: a sortable, list/grid file collection. */
abstract class FileListViewModel(initialSort: FileSort, initialLayout: FileLayout) : ViewModel() {
    protected val sort = MutableStateFlow(initialSort)
    protected val layout = MutableStateFlow(initialLayout)

    protected abstract fun folders(): kotlinx.coroutines.flow.Flow<List<FolderTotal>>
    protected abstract fun files(sort: FileSort): kotlinx.coroutines.flow.Flow<List<FileEntity>>

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<FileListUiState> by lazy {
        combine(folders(), sort.flatMapLatest { files(it) }, sort, layout) { folders, files, sort, layout ->
            FileListUiState(loading = false, folders = folders, files = files, sort = sort, layout = layout)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FileListUiState(sort = sort.value, layout = layout.value))
    }

    fun setSort(value: FileSort) { sort.value = value }
    fun setLayout(value: FileLayout) { layout.value = value }
}

@HiltViewModel
class FolderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: FileIndexRepository,
) : FileListViewModel(FileSort.DATE, FileLayout.LIST) {

    val path: String = savedStateHandle.toRoute<FolderRoute>().path

    override fun folders() = repository.observeSubfolders(Volumes.PRIMARY, path)
    override fun files(sort: FileSort) = repository.observeFilesIn(Volumes.PRIMARY, path, sort)
}

@HiltViewModel
class KindViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: FileIndexRepository,
) : FileListViewModel(
    FileSort.DATE,
    kindLayout(savedStateHandle.toRoute<KindRoute>().kind),
) {
    val kind: FileKind = FileKind.valueOf(savedStateHandle.toRoute<KindRoute>().kind)

    override fun folders() = flowOf(emptyList<FolderTotal>())
    override fun files(sort: FileSort) = repository.observeFilesOfKind(kind, sort)
}

private fun kindLayout(kindName: String): FileLayout =
    if (kindName == FileKind.IMAGE.name || kindName == FileKind.VIDEO.name) FileLayout.GRID else FileLayout.LIST
