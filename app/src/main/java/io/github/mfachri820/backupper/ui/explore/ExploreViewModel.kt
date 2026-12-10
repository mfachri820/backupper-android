package io.github.mfachri820.backupper.ui.explore

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.ExploreRepository
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.di.DefaultDispatcher
import io.github.mfachri820.backupper.data.photoFacts
import io.github.mfachri820.backupper.domain.Explore
import io.github.mfachri820.backupper.domain.ExploreFolder
import io.github.mfachri820.backupper.domain.ExploreLayout
import io.github.mfachri820.backupper.domain.ExplorePrefs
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    val layout: ExploreLayout = ExploreLayout.LARGE,
    val captions: Boolean = true,
) {
    val shownCount: Int get() = groups.sumOf { it.files.size }
}

/** The Explore tab: every photo on the phone, sorted and grouped for looking back. Read-only. */
@HiltViewModel
class ExploreViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    repository: ExploreRepository,
    private val settings: SettingsRepository,
    @DefaultDispatcher dispatcher: CoroutineDispatcher,
) : ViewModel() {

    /** The folder is chosen per visit; sort, videos and layout are saved preferences. */
    private val folder = MutableStateFlow(savedStateHandle.get<String>(KEY_FOLDER)?.let { if (it == ALL) null else it.removePrefix("/") })

    private val prefs = settings.explorePrefs.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Date range (from inclusive, until exclusive, epoch millis), chosen per visit; null = all dates. */
    private val range = MutableStateFlow(
        savedStateHandle.get<LongArray>(KEY_RANGE)?.takeIf { it.size == 2 }?.let { it[0] to it[1] },
    )

    private val query = combine(prefs.filterNotNull(), folder, range) { p, f, r ->
        ExploreQuery(p.sort, f, p.includeVideos, from = r?.first, until = r?.second)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val media = query
        .map { it.includeVideos }
        .distinctUntilChanged()
        .flatMapLatest { repository.observeMedia(it) }

    val uiState: StateFlow<ExploreUiState> = combine(media, query, prefs.filterNotNull()) { all, q, p ->
        build(all, q).copy(layout = p.layout, captions = p.captions)
    }
        .flowOn(dispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExploreUiState())

    fun setSort(sort: ExploreSort) = updatePrefs { it.copy(sort = sort) }

    fun setIncludeVideos(include: Boolean) = updatePrefs { it.copy(includeVideos = include) }

    fun setLayout(layout: ExploreLayout) = updatePrefs { it.copy(layout = layout) }

    fun setCaptions(show: Boolean) = updatePrefs { it.copy(captions = show) }

    /** null = all folders. */
    fun setFolder(path: String?) {
        folder.value = path
        savedStateHandle[KEY_FOLDER] = path?.let { "/$it" } ?: ALL
    }

    /** Photos from [first] to [last], whole days in the phone's time zone. */
    fun setDateRange(first: LocalDate, last: LocalDate) {
        val r = ExploreQuery.dayRange(first, last, ZoneId.systemDefault())
        range.value = r
        savedStateHandle[KEY_RANGE] = longArrayOf(r.first, r.second)
    }

    fun clearDateRange() {
        range.value = null
        savedStateHandle.remove<LongArray>(KEY_RANGE)
    }

    private fun updatePrefs(change: (ExplorePrefs) -> ExplorePrefs) {
        viewModelScope.launch { settings.updateExplorePrefs(change) }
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
            // "On this day" is about the whole library; hide it while looking at chosen dates.
            onThisDay = if (q.hasDateRange) emptyList() else Explore.onThisDay(sorted, today, zone, facts),
            today = today,
        )
    }

    private companion object {
        const val KEY_FOLDER = "explore_folder"
        const val KEY_RANGE = "explore_range"
        const val ALL = "*"
    }
}
