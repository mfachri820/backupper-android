package io.github.mfachri820.backupper.storage

import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.di.ApplicationScope
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.ui.files.formatCount
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Carries out the Tray's staged decisions — the ONLY place where Delete decisions turn into
 * file operations, and only when the user presses Apply (brief 5.1, section 9).
 * Runs in the application scope so leaving the screen doesn't interrupt it.
 * SSD actions are executed by the backup engine (Phase 4); Decide-later items stay staged.
 */
@Singleton
class ApplyEngine @Inject constructor(
    private val tray: TrayRepository,
    private val trash: TrashManager,
    private val scanner: FileScanner,
    private val messages: MessageBus,
    private val strings: Strings,
    @ApplicationScope private val appScope: CoroutineScope,
) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** @param permanently skip the Trash (only after the stronger confirmation in the UI). */
    fun applyDeletes(permanently: Boolean) {
        if (_running.value) return
        _running.value = true
        appScope.launch {
            try {
                val files = tray.entriesWithAction(TrayAction.DELETE).map { it.file }
                    // Never Backupper's backup copies on a drive (TrashManager checks again).
                    .filterNot { Volumes.isProtected(it.volumeId, it.relativePath) }
                if (files.isEmpty()) return@launch
                if (permanently) {
                    val result = trash.deleteWithoutTrash(files)
                    messages.post(
                        UiMessage(
                            strings.plural(R.plurals.deleted_permanently, result.deleted, formatCount(result.deleted), ByteFormat.format(result.bytes)) +
                                failureSuffix(result.failures),
                        ),
                    )
                } else {
                    val result = trash.moveToTrash(files)
                    val ids = result.trashedIds
                    messages.post(
                        UiMessage(
                            text = strings.plural(R.plurals.moved_to_trash, ids.size, formatCount(ids.size), ByteFormat.format(result.bytes)) +
                                failureSuffix(result.failures),
                            actionLabel = strings.get(R.string.action_undo),
                            durationMs = UNDO_WINDOW_MS,
                            onAction = { undo(ids) },
                        ),
                    )
                }
                files.map { it.volumeId }.distinct().forEach(scanner::requestScan)
            } finally {
                _running.value = false
            }
        }
    }

    private suspend fun undo(trashIds: List<Long>) {
        val result = trash.restore(trashIds)
        scanner.requestScan()
        messages.post(UiMessage(strings.plural(R.plurals.restored, result.restored, formatCount(result.restored)) + failureSuffix(result.failures)))
    }

    private fun failureSuffix(failures: List<String>): String =
        if (failures.isEmpty()) "" else " · " + strings.plural(R.plurals.failed_count, failures.size, formatCount(failures.size))

    private companion object {
        const val UNDO_WINDOW_MS = 10_000L
    }
}
