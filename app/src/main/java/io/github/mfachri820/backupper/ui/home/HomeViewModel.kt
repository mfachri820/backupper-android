package io.github.mfachri820.backupper.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.data.FileIndexRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val indexedFiles: Int = 0,
    val indexedBytes: Long = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    fileIndexRepository: FileIndexRepository,
) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = fileIndexRepository.observeSummary()
        .map { HomeUiState(indexedFiles = it.fileCount, indexedBytes = it.totalBytes) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HomeUiState(),
        )
}
