package io.github.mfachri820.backupper.ui.triage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.DecisionRecord
import io.github.mfachri820.backupper.data.DecisionRepository
import io.github.mfachri820.backupper.data.FileSourceResolver
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.data.db.VerdictEntity
import io.github.mfachri820.backupper.domain.DuplicateCandidate
import io.github.mfachri820.backupper.domain.DuplicateKeeper
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.SmartGroup
import io.github.mfachri820.backupper.domain.SwipeMapping
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.ui.navigation.TriageRoute
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A card: one file, or a group of identical copies where the user picks the keeper(s). */
sealed interface TriageItem {
    val files: List<FileEntity>
    val bytes: Long get() = files.sumOf { it.sizeBytes }

    data class Single(val file: FileEntity) : TriageItem {
        override val files: List<FileEntity> get() = listOf(file)
    }

    data class Group(override val files: List<FileEntity>, val keepers: Set<Long>) : TriageItem
}

data class TriageUiState(
    val loading: Boolean = true,
    val items: List<TriageItem> = emptyList(),
    val index: Int = 0,
    val bytesMarked: Long = 0,
    val counts: Map<TriageDecision, Int> = emptyMap(),
    val canUndo: Boolean = false,
    val mapping: SwipeMapping = SwipeMapping.DEFAULT,
    val verdict: VerdictEntity? = null,
    val duplicateCount: Int = 0,
    val backedUp: Set<Long> = emptySet(),
) {
    val current: TriageItem? get() = items.getOrNull(index)
    val next: TriageItem? get() = items.getOrNull(index + 1)
    val finished: Boolean get() = !loading && index >= items.size

    /** "Send to SSD" is only for phone files, not for files already on a drive. */
    val ssdAllowed: Boolean get() = current?.files?.all { Volumes.isPhone(it.volumeId) } ?: true
}

private data class Step(val index: Int, val decision: TriageDecision, val record: DecisionRecord)

@HiltViewModel
class TriageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val resolver: FileSourceResolver,
    private val decisions: DecisionRepository,
    private val settings: SettingsRepository,
    private val verdictDao: VerdictDao,
    private val analysisDao: AnalysisDao,
    private val similar: io.github.mfachri820.backupper.data.SmartGroupRepository,
    backedUpRepository: io.github.mfachri820.backupper.data.BackedUpRepository,
) : ViewModel() {

    val source: FileSource = FileSource.decode(savedStateHandle.toRoute<TriageRoute>().source)

    private val core = MutableStateFlow(TriageUiState())
    private val history = ArrayList<Step>() // unlimited undo for the session
    private val mutex = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val details = core
        .map { it.current?.files?.firstOrNull() }
        .distinctUntilChanged { a, b -> a?.id == b?.id }
        .flatMapLatest { file ->
            if (file == null) {
                flowOf(null to 0)
            } else {
                verdictDao.observe(file.id).map { v ->
                    v to (file.fullHash?.let { analysisDao.countWithHash(it) - 1 } ?: 0)
                }
            }
        }

    val uiState: StateFlow<TriageUiState> = combine(core, details, settings.settings, backedUpRepository.observeIds()) { c, d, s, bk ->
        c.copy(verdict = d.first, duplicateCount = d.second, mapping = s.swipeMapping, backedUp = bk)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TriageUiState())

    init {
        viewModelScope.launch {
            // A snapshot: decisions remove files from live groups, and cards must not shift.
            val files = resolver.observe(source).first()
            val group = (source as? FileSource.Group)?.group
            val items = if (group == SmartGroup.SIMILAR) {
                // Already ordered best-shot-first by the repository; keep the first of each burst.
                similar.similarGroups(files).map { TriageItem.Group(it, setOf(it.first().id)) }
            } else if (group == SmartGroup.DUPLICATES) {
                val rule = settings.current().keeperRule
                files.groupBy { it.fullHash }.values.filter { it.size > 1 }.map { copies ->
                    val keeper = DuplicateKeeper.choose(copies.map { it.toCandidate() }, rule)
                    TriageItem.Group(copies, setOf(keeper))
                }
            } else {
                files.map { TriageItem.Single(it) }
            }
            core.update { it.copy(loading = false, items = items) }
        }
    }

    fun decide(decision: TriageDecision) {
        viewModelScope.launch {
            mutex.withLock {
                val state = core.value
                val item = state.current ?: return@withLock
                if (decision == TriageDecision.SSD && !state.ssdAllowed) return@withLock
                val record = when (item) {
                    is TriageItem.Single -> decisions.decide(listOf(item.file.id), decision)
                    is TriageItem.Group -> when (decision) {
                        TriageDecision.KEEP -> decisions.decideGroup(keep = item.files.map { it.id }, stage = emptyList(), action = null)
                        TriageDecision.DELETE -> decisions.decideGroup(
                            keep = item.keepers.toList(),
                            stage = item.files.map { it.id }.filter { it !in item.keepers },
                            action = TrayAction.DELETE,
                        )
                        else -> decisions.decideGroup(keep = emptyList(), stage = item.files.map { it.id }, action = decision.trayAction)
                    }
                }
                history += Step(state.index, decision, record)
                core.update {
                    it.copy(
                        index = it.index + 1,
                        bytesMarked = it.bytesMarked + record.bytesMarkedToFree,
                        counts = it.counts + (decision to (it.counts[decision] ?: 0) + 1),
                        canUndo = true,
                    )
                }
            }
        }
    }

    fun undo() {
        viewModelScope.launch {
            mutex.withLock {
                val step = history.removeLastOrNull() ?: return@withLock
                decisions.undo(step.record)
                core.update {
                    it.copy(
                        index = step.index,
                        bytesMarked = (it.bytesMarked - step.record.bytesMarkedToFree).coerceAtLeast(0),
                        counts = it.counts + (step.decision to ((it.counts[step.decision] ?: 1) - 1).coerceAtLeast(0)),
                        canUndo = history.isNotEmpty(),
                    )
                }
            }
        }
    }

    /** In a group card, tap a copy to toggle whether it is kept. At least one copy stays kept. */
    fun toggleKeeper(fileId: Long) {
        core.update { s ->
            val item = s.current as? TriageItem.Group ?: return@update s
            val keepers = if (fileId in item.keepers) item.keepers - fileId else item.keepers + fileId
            if (keepers.isEmpty()) return@update s
            val items = s.items.toMutableList().also { it[s.index] = item.copy(keepers = keepers) }
            s.copy(items = items)
        }
    }

    private fun FileEntity.toCandidate() = DuplicateCandidate(id, parentPath, modifiedAt, width, height, isLocked)
}
