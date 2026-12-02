package io.github.mfachri820.backupper.ui.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.db.TrashDao
import io.github.mfachri820.backupper.data.db.TrashItemEntity
import io.github.mfachri820.backupper.data.db.TrashTotal
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.TrashManager
import io.github.mfachri820.backupper.ui.files.formatCount
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrashUiState(
    val loading: Boolean = true,
    val items: List<TrashItemEntity> = emptyList(),
    val total: TrashTotal = TrashTotal(0, 0),
    val retentionDays: Int = 30,
    val busy: Boolean = false,
)

@HiltViewModel
class TrashViewModel @Inject constructor(
    trashDao: TrashDao,
    settings: SettingsRepository,
    private val trashManager: TrashManager,
    private val scanner: FileScanner,
    private val messages: MessageBus,
    private val strings: Strings,
) : ViewModel() {

    private val busy = MutableStateFlow(false)

    val uiState: StateFlow<TrashUiState> = combine(
        trashDao.observeAll(),
        trashDao.observeTotal(),
        settings.settings,
        busy,
    ) { items, total, s, b ->
        TrashUiState(loading = false, items = items, total = total, retentionDays = s.trashRetentionDays, busy = b)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashUiState())

    init {
        viewModelScope.launch { trashManager.reconcile() }
    }

    fun restore(ids: List<Long>) = launchBusy {
        val result = trashManager.restore(ids)
        scanner.requestScan()
        val text = strings.plural(R.plurals.restored, result.restored, formatCount(result.restored)) +
            (if (result.renamed > 0) " · " + strings.plural(R.plurals.restored_renamed, result.renamed, formatCount(result.renamed)) else "") +
            failureSuffix(result.failures)
        messages.post(UiMessage(text))
    }

    fun restoreAll() = restore(uiState.value.items.map { it.id })

    fun deletePermanently(ids: List<Long>) = launchBusy {
        val result = trashManager.deletePermanently(ids)
        messages.post(UiMessage(strings.plural(R.plurals.deleted_permanently, result.deleted, formatCount(result.deleted), ByteFormat.format(result.bytes)) + failureSuffix(result.failures)))
    }

    fun emptyTrash() = launchBusy {
        val result = trashManager.emptyTrash()
        messages.post(UiMessage(strings.plural(R.plurals.deleted_permanently, result.deleted, formatCount(result.deleted), ByteFormat.format(result.bytes)) + failureSuffix(result.failures)))
    }

    private fun launchBusy(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                busy.value = false
            }
        }
    }

    private fun failureSuffix(failures: List<String>): String =
        if (failures.isEmpty()) "" else " · " + strings.plural(R.plurals.failed_count, failures.size, formatCount(failures.size))
}
