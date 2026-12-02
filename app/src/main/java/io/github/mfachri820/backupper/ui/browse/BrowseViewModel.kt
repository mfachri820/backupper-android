package io.github.mfachri820.backupper.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.FileIndexRepository
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.data.db.KindTotal
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class BrowseTab { FOLDERS, KINDS }

data class BrowseUiState(
    val query: String = "",
    val tab: BrowseTab = BrowseTab.FOLDERS,
    val rootFolders: List<FolderTotal> = emptyList(),
    val rootFiles: List<FileEntity> = emptyList(),
    val kinds: List<KindTotal> = emptyList(),
    /** null when not searching. */
    val searchResults: List<FileEntity>? = null,
)

@HiltViewModel
class BrowseViewModel @Inject constructor(
    repository: FileIndexRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val tab = MutableStateFlow(BrowseTab.FOLDERS)

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val searchResults = query
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce(200)
        .flatMapLatest { q ->
            if (q.isEmpty()) flowOf(null) else repository.search(q, FileSort.DATE)
        }

    private val rootContent = combine(
        repository.observeSubfolders(Volumes.PRIMARY, ""),
        repository.observeFilesIn(Volumes.PRIMARY, "", FileSort.NAME),
        repository.observeKindTotals(),
    ) { folders, files, kinds -> Triple(folders, files, kinds) }

    val uiState: StateFlow<BrowseUiState> = combine(query, tab, rootContent, searchResults) { q, t, root, results ->
        BrowseUiState(
            query = q,
            tab = t,
            rootFolders = root.first,
            rootFiles = root.second,
            kinds = root.third,
            searchResults = if (q.isBlank()) null else results,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowseUiState())

    fun setQuery(value: String) { query.value = value }
    fun setTab(value: BrowseTab) { tab.value = value }
}
