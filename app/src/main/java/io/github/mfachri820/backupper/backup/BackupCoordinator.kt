package io.github.mfachri820.backupper.backup

import android.content.Context
import android.media.MediaScannerConnection
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.data.AppLog
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.data.db.BackupRunEntity
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.GroupTotal
import io.github.mfachri820.backupper.data.db.TrayDao
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.TrashManager
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** What kind of run: the plan (sources, Copy) or the Tray's SSD actions. */
enum class BackupJob { PLAN, TRAY }

sealed interface BackupStatus {
    data object Idle : BackupStatus
    data class Running(val driveLabel: String, val mode: BackupMode, val progress: BackupProgress?, val pausing: Boolean) : BackupStatus
    data class Finished(val driveLabel: String, val report: BackupReport) : BackupStatus
    data class Failed(val message: String) : BackupStatus
}

/**
 * Starts, tracks and pauses backups (brief 7.2/7.3). The work itself runs in [BackupWorker]
 * (WorkManager, promoted to a dataSync foreground service).
 */
@Singleton
class BackupCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val drives: DriveRepository,
    private val manifest: ManifestRepository,
    private val dao: BackupDao,
    private val fileDao: FileDao,
    private val trayDao: TrayDao,
    private val trash: TrashManager,
    private val scanner: FileScanner,
    private val settings: SettingsRepository,
) {
    private val _status = MutableStateFlow<BackupStatus>(BackupStatus.Idle)
    val status: StateFlow<BackupStatus> = _status.asStateFlow()

    @Volatile private var pauseRequested = false

    /** "2,341 new files · 18.4 GB" for the plan on [driveId] (brief 7.2 button). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePending(driveId: String?): Flow<GroupTotal> =
        if (driveId == null) {
            flowOf(GroupTotal(0, 0))
        } else {
            settings.settings.flatMapLatest { s -> dao.observePending(pendingQuery(driveId, s.backupSources, count = true)) }
        }

    /** Estimated seconds for [bytes] using the last measured speed (default 40 MB/s). */
    suspend fun estimateSeconds(bytes: Long): Long {
        val speed = settings.lastBackupSpeed()?.takeIf { it > 1_000_000 } ?: 40_000_000L
        return bytes / speed + 5
    }

    fun start(driveId: String, job: BackupJob) {
        pauseRequested = false
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInputData(workDataOf(BackupWorker.KEY_DRIVE to driveId, BackupWorker.KEY_JOB to job.name))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(BackupWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(BackupWorker.UNIQUE, ExistingWorkPolicy.KEEP, request)
    }

    /** Pause = stop after the current file (it is checkpointed); resume = start again. */
    fun requestPause() {
        pauseRequested = true
        (_status.value as? BackupStatus.Running)?.let { _status.value = it.copy(pausing = true) }
    }

    fun cancel() {
        pauseRequested = true
        WorkManager.getInstance(context).cancelUniqueWork(BackupWorker.UNIQUE)
    }

    fun dismissResult() {
        if (_status.value !is BackupStatus.Running) _status.value = BackupStatus.Idle
    }

    /** Runs a job to completion. Called by [BackupWorker] on a background thread. */
    internal suspend fun execute(driveId: String, job: BackupJob, onProgress: (String, BackupProgress) -> Unit): BackupReport? {
        drives.refresh()
        val drive = dao.drive(driveId) ?: return fail("Drive not paired")
        val volume = drives.connectedVolumes.value.firstOrNull { it.uuid != null && it.uuid == drive.volumeUuid }
            ?: return fail("Backup paused · reconnect the drive to resume")
        val status = DriveStatus(drive, volume)
        val target = try {
            drives.targetFor(status) ?: return fail("Drive not available")
        } catch (e: Exception) {
            return fail(e.message ?: "Drive not available")
        }
        val s = settings.current()
        val deviceId = settings.deviceId()
        if (dao.manifestFor(driveId).isEmpty()) runCatching { manifest.importFrom(target, driveId) }

        val batches: List<Pair<BackupMode, List<FileEntity>>> = when (job) {
            BackupJob.PLAN -> buildList {
                add(BackupMode.COPY to dao.pendingFiles(pendingQuery(driveId, s.backupSources, count = false)))
                if (s.moveOlderThanDays > 0) {
                    // Keep recent: everything older than N days leaves the phone, but only after the
                    // engine has re-verified its copy on the drive by full hash.
                    val cutoff = System.currentTimeMillis() - s.moveOlderThanDays * 86_400_000L
                    val old = dao.pendingFiles(pendingQuery(driveId, s.backupSources, count = false, olderThan = cutoff))
                    if (old.isNotEmpty()) add(BackupMode.MOVE to old)
                }
            }
            // Only phone files are sent to a drive (files already on a drive are never staged
            // for it; this is the backstop).
            BackupJob.TRAY -> listOf(
                BackupMode.COPY to trayDao.entriesWithAction(TrayAction.COPY_TO_SSD).map { it.file }.filter { Volumes.isPhone(it.volumeId) },
                BackupMode.MOVE to trayDao.entriesWithAction(TrayAction.MOVE_TO_SSD).map { it.file }.filter { Volumes.isPhone(it.volumeId) },
            ).filter { it.second.isNotEmpty() }
        }

        var last: BackupReport? = null
        for ((mode, files) in batches) {
            _status.value = BackupStatus.Running(drive.label, mode, null, pauseRequested)
            val items = files.mapNotNull { f ->
                Volumes.fileOf(f.volumeId, f.relativePath)?.let { SourceItem(f.id, f.volumeId, f.relativePath, it, f.sizeBytes, f.modifiedAt) }
            }
            val runId = dao.insertRun(
                BackupRunEntity(
                    driveId = driveId, mode = mode, startedAt = System.currentTimeMillis(), finishedAt = null, outcome = null,
                    totalItems = items.size, copied = 0, copiedBytes = 0, skipped = 0, verified = 0, removed = 0, failed = 0,
                    failures = "", durationMs = 0,
                ),
            )
            val engine = BackupEngine(
                target = target,
                manifest = manifest,
                remover = remover(s.moveToTrash),
                config = EngineConfig(
                    mode = mode,
                    destRoot = "${GuardedTarget.BACKUP_ROOT}/${drive.deviceFolder}",
                    driveId = driveId,
                    deviceId = deviceId,
                    fullVerify = s.fullVerify,
                ),
            )
            val report = engine.run(
                items,
                onProgress = { p ->
                    _status.value = BackupStatus.Running(drive.label, mode, p, pauseRequested)
                    onProgress(drive.label, p)
                },
                shouldPause = { pauseRequested },
            )
            dao.updateRun(
                BackupRunEntity(
                    id = runId, driveId = driveId, mode = mode, startedAt = System.currentTimeMillis() - report.durationMs,
                    finishedAt = System.currentTimeMillis(), outcome = report.outcome, totalItems = items.size,
                    copied = report.copied, copiedBytes = report.copiedBytes, skipped = report.skipped, verified = report.verified,
                    removed = report.removedFromPhone, failed = report.failures.size,
                    failures = report.failures.joinToString("\n") { "${it.path}\t${it.reason}\t${it.detail.orEmpty()}" },
                    durationMs = report.durationMs,
                ),
            )
            if (report.copiedBytes > 50_000_000) settings.setLastBackupSpeed(report.averageBytesPerSecond)
            if (job == BackupJob.TRAY && mode == BackupMode.COPY) {
                // Copied Tray items are done; failed ones stay staged.
                val failed = report.failures.map { it.path }.toSet()
                trayDao.remove(files.filter { it.relativePath !in failed && manifest.find(driveId, it.volumeId, it.relativePath) != null }.map { it.id })
            }
            last = report
            AppLog.i(
                "Backup",
                "$mode to ${drive.label}: ${report.outcome}, copied ${report.copied}, skipped ${report.skipped}, " +
                    "removed ${report.removedFromPhone}, failed ${report.failures.size}",
            )
            if (report.outcome != RunOutcome.COMPLETED) break
        }

        // Keep the on-drive manifest in sync, even after an interruption (if the drive is still there).
        if (target.isAvailable()) runCatching { manifest.exportTo(GuardedTarget(target), driveId) }
        if (last != null && last.outcome == RunOutcome.COMPLETED) dao.setLastBackup(driveId, System.currentTimeMillis())
        last?.let { _status.value = BackupStatus.Finished(drive.label, it) } ?: run { _status.value = BackupStatus.Idle }
        scanner.requestScan()
        return last
    }

    private fun fail(message: String): BackupReport? {
        _status.value = BackupStatus.Failed(message)
        return null
    }

    /** Move mode clean-up (brief 7.3 step 10): delete by default, or Trash if the user prefers. */
    private fun remover(toTrash: Boolean) = SourceRemover { item ->
        val id = item.fileId
        val entity = id?.let { fileDao.byId(it) }
        if (toTrash && entity != null) {
            trash.moveToTrash(listOf(entity)).trashedIds.isNotEmpty()
        } else {
            val ok = item.file.delete() || !item.file.exists()
            if (ok) {
                id?.let { fileDao.deleteById(it) }
                MediaScannerConnection.scanFile(context, arrayOf(item.file.absolutePath), null, null)
            }
            ok
        }
    }

    /**
     * Plan files not yet on the drive; with [olderThan], ALL plan files older than that instant
     * (backed up or not) — the Move batch of a "keep recent" plan.
     */
    private fun pendingQuery(
        driveId: String,
        sources: Set<io.github.mfachri820.backupper.data.BackupSource>,
        count: Boolean,
        olderThan: Long? = null,
    ): SimpleSQLiteQuery {
        val prefixes = sources.flatMap { it.prefixes }
        if (prefixes.isEmpty()) {
            return SimpleSQLiteQuery(if (count) "SELECT 0 AS itemCount, 0 AS totalBytes" else "SELECT * FROM files WHERE 0")
        }
        val args = ArrayList<Any>()
        val folderClause = prefixes.joinToString(" OR ") {
            args += it
            args += "$it/%"
            "(f.parentPath = ? OR f.parentPath LIKE ?)"
        }
        val where = if (olderThan != null) {
            args += olderThan
            "f.volumeId = '${Volumes.PRIMARY}' AND f.isHidden = 0 AND f.isLocked = 0 AND ($folderClause) AND f.modifiedAt < ?"
        } else {
            args += driveId
            "f.volumeId = '${Volumes.PRIMARY}' AND f.isHidden = 0 AND ($folderClause) AND NOT EXISTS (" +
                "SELECT 1 FROM manifest m WHERE m.driveId = ? AND m.sourceVolumeId = f.volumeId AND m.sourcePath = f.relativePath " +
                "AND m.sizeBytes = f.sizeBytes AND m.modifiedAt = f.modifiedAt)"
        }
        val select = if (count) "SELECT COUNT(*) AS itemCount, COALESCE(SUM(f.sizeBytes), 0) AS totalBytes" else "SELECT f.*"
        val order = if (count) "" else " ORDER BY f.modifiedAt"
        return SimpleSQLiteQuery("$select FROM files f WHERE $where$order", args.toTypedArray())
    }
}
