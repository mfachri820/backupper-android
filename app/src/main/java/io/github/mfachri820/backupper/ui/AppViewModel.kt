package io.github.mfachri820.backupper.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.storage.AllFilesAccess
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.MediaChangeWatcher
import io.github.mfachri820.backupper.storage.ScanState
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Activity-wide state: the All files access gate, plus rescans when the app comes to the front. */
@HiltViewModel
class AppViewModel @Inject constructor(
    private val scanner: FileScanner,
    private val watcher: MediaChangeWatcher,
) : ViewModel() {

    private val _hasAllFilesAccess = MutableStateFlow(AllFilesAccess.isGranted())
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    /** Called on every resume: the user may have toggled the permission in Settings. */
    fun onResume() {
        val granted = AllFilesAccess.isGranted()
        _hasAllFilesAccess.value = granted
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

    override fun onCleared() {
        watcher.stop()
    }

    private companion object {
        const val RESCAN_COOLDOWN_MS = 60_000L
    }
}
