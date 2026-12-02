package io.github.mfachri820.backupper.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.FileIndexRepository
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.data.db.KindTotal
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.SelectionRule
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.ui.selection.SelectionController
import io.github.mfachri820.backupper.ui.selection.SelectionState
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
import kotlinx.coroutines.launch

enum class BrowseTab { FOLDERS, KINDS }

data class BrowseUiState(
    val query: String = "",
    val tab: BrowseTab = BrowseTab.FOLDERS,
    val rootFolders: List<FolderTotal> = emptyList(),
    val rootFiles: List<FileEntity> = emptyList(),
    val kinds: List<KindTotal> = emptyList(),
    /** null when not searching. */
    val searchResults: List<FileEntity>? = null,
    val selection: SelectionState = SelectionState(),
    val trayActions: Map<Long, TrayAction> = emptyMap(),
    /** Brief 7.4: matches in the backup manifest, searchable while the drive is unplugged. */
    val driveMatches: List<DriveMatch> = emptyList(),
) {
    /** The files currently on screen (what selection tools act on). */
    val visibleFiles: List<FileEntity> get() = searchResults ?: rootFiles
}

data class DriveMatch(val driveLabel: String, val sourcePath: String, val backedUpAt: Long, val sizeBytes: Long)

private data class RootContent(val folders: List<FolderTotal>, val files: List<FileEntity>, val kinds: List<KindTotal>)
private data class SearchContent(val query: String, val tab: BrowseTab, val results: List<FileEntity>?)

@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val repository: FileIndexRepository,
    tray: TrayRepository,
    messages: MessageBus,
    strings: Strings,
    backupDao: io.github.mfachri820.backupper.data.db.BackupDao,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val tab = MutableStateFlow(BrowseTab.FOLDERS)
    val selection = SelectionController(viewModelScope, tray, messages, strings)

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
    ) { folders, files, kinds -> RootContent(folders, files, kinds) }

    private val searchContent = combine(query, tab, searchResults) { q, t, r ->
        SearchContent(q, t, if (q.isBlank()) null else r)
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val driveMatches = combine(
        query.map { it.trim() }.distinctUntilChanged().debounce(250).flatMapLatest { q ->
            if (q.length < 2) flowOf(emptyList()) else backupDao.searchManifest(io.github.mfachri820.backupper.domain.FolderPaths.containsLikePattern(q))
        },
        backupDao.observeDrives(),
    ) { rows, drives ->
        val labels = drives.associate { it.driveId to it.label }
        rows.map { DriveMatch(labels[it.driveId] ?: "?", it.sourcePath, it.backedUpAt, it.sizeBytes) }
    }

    val uiState: StateFlow<BrowseUiState> =
        combine(searchContent, rootContent, selection.state, tray.observeActions(), driveMatches) { s, root, sel, actions, dm ->
            BrowseUiState(
                query = s.query,
                tab = s.tab,
                rootFolders = root.folders,
                rootFiles = root.files,
                kinds = root.kinds,
                searchResults = s.results,
                selection = sel,
                trayActions = actions,
                driveMatches = if (s.results == null) emptyList() else dm,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowseUiState())

    fun setQuery(value: String) {
        query.value = value
        selection.exit()
    }

    fun setTab(value: BrowseTab) { tab.value = value }

    fun selectAll() = selection.selectAll(uiState.value.visibleFiles.map { it.id })
    fun invertSelection() = selection.invert(uiState.value.visibleFiles.map { it.id })
    fun selectByRule(rule: SelectionRule) = selection.selectByRule(uiState.value.visibleFiles, rule)

    fun toggleLock(file: FileEntity) {
        viewModelScope.launch { repository.setLocked(file.id, !file.isLocked) }
    }
}
