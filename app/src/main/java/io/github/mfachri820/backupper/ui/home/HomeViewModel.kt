package io.github.mfachri820.backupper.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.DeviceStorage
import io.github.mfachri820.backupper.data.FileIndexRepository
import io.github.mfachri820.backupper.data.SmartGroupRepository
import io.github.mfachri820.backupper.data.SmartGroupSummary
import io.github.mfachri820.backupper.data.StorageRepository
import io.github.mfachri820.backupper.data.db.GroupTotal
import io.github.mfachri820.backupper.data.db.KindTotal
import io.github.mfachri820.backupper.data.db.TrashDao
import io.github.mfachri820.backupper.data.db.TrashTotal
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.ScanState
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val storage: DeviceStorage? = null,
    val indexedFiles: Int = 0,
    val indexedBytes: Long = 0,
    val kindTotals: List<KindTotal> = emptyList(),
    val scan: ScanState = ScanState.Idle,
    val trash: TrashTotal = TrashTotal(0, 0),
    val groups: List<SmartGroupSummary> = emptyList(),
    val inbox: GroupTotal = GroupTotal(0, 0),
    val emptyFolders: Int = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    fileIndexRepository: FileIndexRepository,
    private val storageRepository: StorageRepository,
    scanner: FileScanner,
    trashDao: TrashDao,
    smartGroups: SmartGroupRepository,
    private val emptyCleaner: io.github.mfachri820.backupper.storage.EmptyFolderCleaner,
    private val messages: io.github.mfachri820.backupper.data.MessageBus,
    private val strings: io.github.mfachri820.backupper.data.Strings,
) : ViewModel() {
    private val emptyDirs = scanner.emptyDirs


    private val storage = MutableStateFlow<DeviceStorage?>(null)

    private val base = combine(
        storage,
        fileIndexRepository.observeSummary(),
        fileIndexRepository.observeKindTotals(),
        scanner.state,
        trashDao.observeTotal(),
    ) { storage, summary, kinds, scan, trash ->
        HomeUiState(
            storage = storage,
            indexedFiles = summary.fileCount,
            indexedBytes = summary.totalBytes,
            kindTotals = kinds,
            scan = scan,
            trash = trash,
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        base,
        smartGroups.observeSummaries(),
        smartGroups.observeInboxTotal(),
        emptyDirs,
    ) { b, groups, inbox, empty -> b.copy(groups = groups, inbox = inbox, emptyFolders = empty.size) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        refreshStorage()
        // Free space changes after scans pick up new/deleted files.
        scanner.state.filterIsInstance<ScanState.Done>().onEach { refreshStorage() }.launchIn(viewModelScope)
    }

    /** Only after the user confirmed in the dialog. */
    fun removeEmptyFolders() {
        viewModelScope.launch {
            val n = emptyCleaner.removeAll(emptyDirs.value)
            messages.post(io.github.mfachri820.backupper.data.UiMessage(strings.plural(io.github.mfachri820.backupper.R.plurals.empty_folders_removed, n, n)))
        }
    }

    fun refreshStorage() {
        viewModelScope.launch { storage.value = storageRepository.deviceStorage() }
    }
}
