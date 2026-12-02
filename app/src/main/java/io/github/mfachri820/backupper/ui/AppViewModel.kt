package io.github.mfachri820.backupper.ui

import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.MainActivity
import io.github.mfachri820.backupper.backup.BackupCoordinator
import io.github.mfachri820.backupper.backup.BackupJob
import io.github.mfachri820.backupper.backup.DriveRepository
import io.github.mfachri820.backupper.storage.AllFilesAccess
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.MediaChangeWatcher
import io.github.mfachri820.backupper.storage.ScanState
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Activity-wide state: the All files access gate, rescans when the app comes to the front,
 * drive watching, and requests coming from notifications/widgets.
 */
@HiltViewModel
class AppViewModel @Inject constructor(
    private val scanner: FileScanner,
    private val watcher: MediaChangeWatcher,
    private val drives: DriveRepository,
    private val backups: BackupCoordinator,
) : ViewModel() {

    private val _hasAllFilesAccess = MutableStateFlow(AllFilesAccess.isGranted())
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    private val _openBackup = Channel<Unit>(Channel.CONFLATED)
    /** One-off: navigate to the Backup tab. */
    val openBackup: Flow<Unit> = _openBackup.receiveAsFlow()

    /** Called on every resume: the user may have toggled the permission in Settings. */
    fun onResume() {
        val granted = AllFilesAccess.isGranted()
        _hasAllFilesAccess.value = granted
        drives.startWatching()
        if (!granted) {
            watcher.stop()
            return
        }
        watcher.start()
        val last = scanner.state.value
        val recentlyScanned = last is ScanState.Done &&
            SystemClock.elapsedRealtime() - last.finishedAtElapsed < RESCAN_COOLDOWN_MS
        if (last !is ScanState.Running && last !is ScanState.Analyzing && !recentlyScanned) scanner.requestScan()
    }

    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(MainActivity.EXTRA_OPEN_BACKUP, false)) _openBackup.trySend(Unit)
        val driveId = intent.getStringExtra(MainActivity.EXTRA_START_BACKUP_DRIVE)
        val any = intent.getBooleanExtra(MainActivity.EXTRA_START_BACKUP_ANY, false)
        if (driveId != null || any) {
            _openBackup.trySend(Unit)
            viewModelScope.launch {
                drives.refresh()
                val target = driveId ?: drives.state.first().connectedDrive?.drive?.driveId
                if (target != null) backups.start(target, BackupJob.PLAN)
            }
        }
        // Consume the extras so a rotation doesn't start another backup.
        intent.removeExtra(MainActivity.EXTRA_START_BACKUP_DRIVE)
        intent.removeExtra(MainActivity.EXTRA_START_BACKUP_ANY)
        intent.removeExtra(MainActivity.EXTRA_OPEN_BACKUP)
    }

    override fun onCleared() {
        watcher.stop()
    }

    private companion object {
        const val RESCAN_COOLDOWN_MS = 60_000L
    }
}
