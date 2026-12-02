package io.github.mfachri820.backupper.ui.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.BackedUpRepository
import io.github.mfachri820.backupper.data.FileIndexRepository
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.FolderTotal
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.SelectionRule
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.data.FileSourceResolver
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.domain.DuplicateCandidate
import io.github.mfachri820.backupper.domain.DuplicateKeeper
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.KeeperRule
import io.github.mfachri820.backupper.domain.SmartGroup
import io.github.mfachri820.backupper.ui.navigation.FolderRoute
import io.github.mfachri820.backupper.ui.navigation.GroupRoute
import io.github.mfachri820.backupper.ui.navigation.KindRoute
import io.github.mfachri820.backupper.ui.selection.SelectionController
import io.github.mfachri820.backupper.ui.selection.SelectionState
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FileListUiState(
    val loading: Boolean = true,
    val folders: List<FolderTotal> = emptyList(),
    val files: List<FileEntity> = emptyList(),
    val sort: FileSort = FileSort.DATE,
    val layout: FileLayout = FileLayout.LIST,
    val selection: SelectionState = SelectionState(),
    val trayActions: Map<Long, TrayAction> = emptyMap(),
    val backedUp: Set<Long> = emptySet(),
)

private data class ListContent(
    val folders: List<FolderTotal>,
    val files: List<FileEntity>,
    val sort: FileSort,
    val layout: FileLayout,
)

/** Shared by the folder and kind screens: a sortable, selectable list/grid of files. */
abstract class FileListViewModel(
    initialSort: FileSort,
    initialLayout: FileLayout,
    private val repository: FileIndexRepository,
    tray: TrayRepository,
    messages: MessageBus,
    strings: Strings,
    backedUpRepository: BackedUpRepository,
) : ViewModel() {
    protected val sort = MutableStateFlow(initialSort)
    private val backedUp = backedUpRepository.observeIds()
    protected val layout = MutableStateFlow(initialLayout)
    val selection = SelectionController(viewModelScope, tray, messages, strings)
    private val trayActions = tray.observeActions()

    /** What this list shows, so the viewer and triage can open the same set. */
    abstract val source: FileSource

    protected abstract fun folders(): Flow<List<FolderTotal>>
    protected abstract fun files(sort: FileSort): Flow<List<FileEntity>>

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<FileListUiState> by lazy {
        val content = combine(folders(), sort.flatMapLatest { files(it) }, sort, layout) { folders, files, sort, layout ->
            ListContent(folders, files, sort, layout)
        }
        combine(content, selection.state, trayActions, backedUp) { c, sel, actions, bk ->
            FileListUiState(
                backedUp = bk,
                loading = false,
                folders = c.folders,
                files = c.files,
                sort = c.sort,
                layout = c.layout,
                selection = sel,
                trayActions = actions,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FileListUiState(sort = sort.value, layout = layout.value))
    }

    fun setSort(value: FileSort) { sort.value = value }
    fun setLayout(value: FileLayout) { layout.value = value }

    fun selectAll() = selection.selectAll(uiState.value.files.map { it.id })
    fun invertSelection() = selection.invert(uiState.value.files.map { it.id })
    fun selectByRule(rule: SelectionRule) = selection.selectByRule(uiState.value.files, rule)

    fun toggleLock(file: FileEntity) {
        viewModelScope.launch { repository.setLocked(file.id, !file.isLocked) }
    }
}

@HiltViewModel
class FolderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: FileIndexRepository,
    tray: TrayRepository,
    messages: MessageBus,
    strings: Strings,
    backedUp: BackedUpRepository,
) : FileListViewModel(FileSort.DATE, FileLayout.LIST, repository, tray, messages, strings, backedUp) {

    val path: String = savedStateHandle.toRoute<FolderRoute>().path
    override val source: FileSource = FileSource.Folder(path)

    override fun folders() = repository.observeSubfolders(Volumes.PRIMARY, path)
    override fun files(sort: FileSort) = repository.observeFilesIn(Volumes.PRIMARY, path, sort)
}

@HiltViewModel
class KindViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: FileIndexRepository,
    tray: TrayRepository,
    messages: MessageBus,
    strings: Strings,
    backedUp: BackedUpRepository,
) : FileListViewModel(
    FileSort.DATE,
    kindLayout(savedStateHandle.toRoute<KindRoute>().kind),
    repository,
    tray,
    messages,
    strings,
    backedUp,
) {
    val kind: FileKind = FileKind.valueOf(savedStateHandle.toRoute<KindRoute>().kind)
    override val source: FileSource = FileSource.Kind(kind)

    override fun folders() = flowOf(emptyList<FolderTotal>())
    override fun files(sort: FileSort) = repository.observeFilesOfKind(kind, sort)
}

/** A smart group or the Decide-later inbox as a selectable grid. */
@HiltViewModel
class GroupViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val resolver: FileSourceResolver,
    private val settings: SettingsRepository,
    private val similarGroups: io.github.mfachri820.backupper.data.SmartGroupRepository,
    private val jev: io.github.mfachri820.backupper.importance.jev.JevRunner,
    jevSettings: io.github.mfachri820.backupper.importance.jev.JevSettingsRepository,
    repository: FileIndexRepository,
    tray: TrayRepository,
    private val messagesBus: MessageBus,
    private val stringsRes: Strings,
    backedUp: BackedUpRepository,
) : FileListViewModel(
    resolver.defaultSort(FileSource.decode(savedStateHandle.toRoute<GroupRoute>().source)),
    groupLayout(FileSource.decode(savedStateHandle.toRoute<GroupRoute>().source)),
    repository,
    tray,
    messagesBus,
    stringsRes,
    backedUp,
) {
    override val source: FileSource = FileSource.decode(savedStateHandle.toRoute<GroupRoute>().source)

    override fun folders() = flowOf(emptyList<FolderTotal>())
    override fun files(sort: FileSort) = resolver.observe(source, sort)

    /** Duplicates and similar photos offer "select extra copies (keep the best one)". */
    val isDuplicates: Boolean get() = (source as? FileSource.Group)?.group?.isGroupedCards == true

    val jevAvailable: StateFlow<Boolean> = jevSettings.settings
        .map { it.enabled && it.hasKey }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** "Ask Jev" on a group (brief 6.2): classify these files even if the rules are sure. */
    fun askJev() {
        viewModelScope.launch {
            jev.schedule(uiState.value.files.map { it.id }.toLongArray())
            messagesBus.post(io.github.mfachri820.backupper.data.UiMessage(stringsRes.get(io.github.mfachri820.backupper.R.string.jev_asked)))
        }
    }

    /** Brief 5.2 duplicate rules: select every copy except the one the keeper rule keeps. */
    fun selectDuplicateExtras(rule: KeeperRule? = null) {
        if (source == FileSource.Group(SmartGroup.SIMILAR)) {
            // Each burst is already ordered best shot first: select everything but the first.
            selection.set(similarGroups.similarGroups(uiState.value.files).flatMap { g -> g.drop(1).filter { !it.isLocked }.map { it.id } }.toSet())
            return
        }
        viewModelScope.launch {
            val keeperRule = rule ?: settings.current().keeperRule
            val extras = uiState.value.files.groupBy { it.fullHash }.values
                .filter { it.size > 1 }
                .flatMap { copies ->
                    DuplicateKeeper.extras(
                        copies.map { DuplicateCandidate(it.id, it.parentPath, it.modifiedAt, it.width, it.height, it.isLocked) },
                        keeperRule,
                    )
                }
            selection.set(extras.toSet())
        }
    }
}

private fun groupLayout(source: FileSource): FileLayout = when (source) {
    is FileSource.Group -> when (source.group) {
        SmartGroup.SCREENSHOTS, SmartGroup.MESSENGER_RECEIVED, SmartGroup.MESSENGER_SENT, SmartGroup.BIG_VIDEOS, SmartGroup.BACKED_UP,
        SmartGroup.SIMILAR, SmartGroup.BLURRY -> FileLayout.GRID
        else -> FileLayout.LIST
    }
    else -> FileLayout.LIST
}

private fun kindLayout(kindName: String): FileLayout =
    if (kindName == FileKind.IMAGE.name || kindName == FileKind.VIDEO.name) FileLayout.GRID else FileLayout.LIST
