package io.github.mfachri820.backupper.ui.tray

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.TraySummary
import io.github.mfachri820.backupper.data.db.TrayEntry
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.storage.ApplyEngine
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrayUiState(
    val loading: Boolean = true,
    val groups: Map<TrayAction, List<TrayEntry>> = emptyMap(),
    val summary: TraySummary = TraySummary(emptyList()),
    val applying: Boolean = false,
)

@HiltViewModel
class TrayViewModel @Inject constructor(
    private val tray: TrayRepository,
    private val applyEngine: ApplyEngine,
) : ViewModel() {

    val uiState: StateFlow<TrayUiState> = combine(
        tray.observeEntries(),
        tray.observeSummary(),
        applyEngine.running,
    ) { entries, summary, applying ->
        TrayUiState(
            loading = false,
            groups = entries.groupBy { it.trayAction }.toSortedMap(compareBy { it.ordinal }),
            summary = summary,
            applying = applying,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrayUiState())

    fun setAction(fileId: Long, action: TrayAction) {
        viewModelScope.launch { tray.setAction(listOf(fileId), action) }
    }

    fun remove(fileId: Long) {
        viewModelScope.launch { tray.remove(listOf(fileId)) }
    }

    fun clearGroup(action: TrayAction) {
        viewModelScope.launch { tray.clear(action) }
    }

    fun apply(permanently: Boolean) = applyEngine.applyDeletes(permanently)
}
