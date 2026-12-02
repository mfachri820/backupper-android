package io.github.mfachri820.backupper.ui.backup

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.backup.BackupCoordinator
import io.github.mfachri820.backupper.backup.BackupJob
import io.github.mfachri820.backupper.backup.BackupStatus
import io.github.mfachri820.backupper.backup.ConnectedVolume
import io.github.mfachri820.backupper.backup.DriveRepository
import io.github.mfachri820.backupper.backup.DrivesState
import io.github.mfachri820.backupper.backup.ManifestRepository
import io.github.mfachri820.backupper.data.AppSettings
import io.github.mfachri820.backupper.data.BackupSource
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.TraySummary
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.data.db.BackupRunEntity
import io.github.mfachri820.backupper.data.db.GroupTotal
import io.github.mfachri820.backupper.domain.TrayAction
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BackupUiState(
    val drives: DrivesState = DrivesState(),
    val pending: GroupTotal = GroupTotal(0, 0),
    val etaSeconds: Long = 0,
    val status: BackupStatus = BackupStatus.Idle,
    val runs: List<BackupRunEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val traySsdCount: Int = 0,
    val traySsdBytes: Long = 0,
)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val drives: DriveRepository,
    private val coordinator: BackupCoordinator,
    private val manifest: ManifestRepository,
    private val settingsRepo: SettingsRepository,
    private val messages: MessageBus,
    private val strings: Strings,
    dao: BackupDao,
    tray: TrayRepository,
) : ViewModel() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val pending = drives.state.flatMapLatest { s ->
        coordinator.observePending(s.connectedDrive?.drive?.driveId).map { total -> total to coordinator.estimateSeconds(total.totalBytes) }
    }

    private val base = combine(drives.state, pending, coordinator.status, dao.observeRuns(), settingsRepo.settings) { d, p, st, runs, s ->
        BackupUiState(drives = d, pending = p.first, etaSeconds = p.second, status = st, runs = runs, settings = s)
    }

    val uiState: StateFlow<BackupUiState> = combine(base, tray.observeSummary()) { b, t: TraySummary ->
        b.copy(
            traySsdCount = t.countOf(TrayAction.COPY_TO_SSD) + t.countOf(TrayAction.MOVE_TO_SSD),
            traySsdBytes = t.bytesOf(TrayAction.COPY_TO_SSD) + t.bytesOf(TrayAction.MOVE_TO_SSD),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    fun refresh() = drives.refresh()

    fun pairingIntent(volume: ConnectedVolume): Intent = drives.pairingIntent(volume)

    fun completePairing(volume: ConnectedVolume, uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            try {
                val drive = drives.completePairing(volume, uri)
                val status = drives.state.first().drives.firstOrNull { it.drive.driveId == drive.driveId }
                val imported = status?.let { s -> drives.targetFor(s)?.let { t -> runCatching { manifest.importFrom(t, drive.driveId) }.getOrDefault(0) } } ?: 0
                messages.post(UiMessage(strings.get(R.string.drive_paired, drive.label) + if (imported > 0) " · " + strings.get(R.string.manifest_imported, imported) else ""))
            } catch (e: Exception) {
                messages.post(UiMessage(strings.get(R.string.drive_pair_failed, e.message ?: "")))
            }
        }
    }

    fun forget(driveId: String) {
        viewModelScope.launch { drives.forget(driveId) }
    }

    fun backUpNow(driveId: String) = coordinator.start(driveId, BackupJob.PLAN)
    fun sendTrayToSsd(driveId: String) = coordinator.start(driveId, BackupJob.TRAY)
    fun pause() = coordinator.requestPause()
    fun cancel() = coordinator.cancel()
    fun dismissResult() = coordinator.dismissResult()

    fun toggleSource(source: BackupSource) {
        viewModelScope.launch {
            val current = settingsRepo.current().backupSources
            settingsRepo.setBackupSources(if (source in current) current - source else current + source)
        }
    }

    fun setMoveToTrash(value: Boolean) {
        viewModelScope.launch { settingsRepo.setMoveToTrash(value) }
    }

    fun setMoveOlderThanDays(days: Int) {
        viewModelScope.launch { settingsRepo.setMoveOlderThanDays(days) }
    }

    fun setFullVerify(value: Boolean) {
        viewModelScope.launch { settingsRepo.setFullVerify(value) }
    }
}
