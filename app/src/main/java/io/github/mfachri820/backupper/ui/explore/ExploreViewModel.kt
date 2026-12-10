package io.github.mfachri820.backupper.ui.explore

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.ExploreRepository
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.di.DefaultDispatcher
import io.github.mfachri820.backupper.data.photoFacts
import io.github.mfachri820.backupper.domain.Explore
import io.github.mfachri820.backupper.domain.ExploreFolder
import io.github.mfachri820.backupper.domain.ExploreQuery
import io.github.mfachri820.backupper.domain.ExploreSection
import io.github.mfachri820.backupper.domain.ExploreSort
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class ExploreGroup(val section: ExploreSection, val files: List<FileEntity>)

data class ExploreUiState(
    val loading: Boolean = true,
    val query: ExploreQuery = ExploreQuery(),
    /** Folders that hold photos, for the folder chips. */
    val folders: List<ExploreFolder> = emptyList(),
    /** Photos across all folders (the "All folders" chip). */
    val totalCount: Int = 0,
    val groups: List<ExploreGroup> = emptyList(),
    val onThisDay: List<FileEntity> = emptyList(),
    val today: LocalDate = LocalDate.now(),
) {
    val shownCount: Int get() = groups.sumOf { it.files.size }
}

/** The Explore tab: every photo on the phone, sorted and grouped for looking back. Read-only. */
@HiltViewModel
class ExploreViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    repository: ExploreRepository,
    @DefaultDispatcher dispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val query = MutableStateFlow(ExploreQuery.decode(savedStateHandle[KEY_QUERY] ?: ""))

    @OptIn(ExperimentalCoroutinesApi::class)
    private val media = query
        .map { it.includeVideos }
        .distinctUntilChanged()
        .flatMapLatest { repository.observeMedia(it) }

    val uiState: StateFlow<ExploreUiState> = combine(media, query) { all, q -> build(all, q) }
        .flowOn(dispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExploreUiState())

    fun setSort(sort: ExploreSort) = updateQuery { it.copy(sort = sort) }

    /** null = all folders. */
    fun setFolder(folder: String?) = updateQuery { it.copy(folder = folder) }

    fun setIncludeVideos(include: Boolean) = updateQuery { it.copy(includeVideos = include) }

    private fun updateQuery(change: (ExploreQuery) -> ExploreQuery) {
        query.update(change)
        savedStateHandle[KEY_QUERY] = query.value.encode()
    }

    private fun build(all: List<FileEntity>, query: ExploreQuery): ExploreUiState {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val facts = FileEntity::photoFacts
        val folders = Explore.folders(all, facts)
        // A folder chosen on another drive (or emptied since) falls back to all folders.
        val q = if (query.folder != null && folders.none { it.path == query.folder }) query.copy(folder = null) else query
        val sorted = Explore.arrange(all, q, facts)
        return ExploreUiState(
            loading = false,
            query = q,
            folders = folders,
            totalCount = all.size,
            groups = Explore.sections(sorted, q.sort, zone, facts).map { (section, files) -> ExploreGroup(section, files) },
            onThisDay = Explore.onThisDay(sorted, today, zone, facts),
            today = today,
        )
    }

    private companion object {
        const val KEY_QUERY = "explore_query"
    }
}
