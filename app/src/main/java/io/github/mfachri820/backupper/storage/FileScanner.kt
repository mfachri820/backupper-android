package io.github.mfachri820.backupper.storage

import android.os.SystemClock
import io.github.mfachri820.backupper.data.AppLog
import androidx.room.withTransaction
import io.github.mfachri820.backupper.BuildConfig
import io.github.mfachri820.backupper.data.db.AppDatabase
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.di.ApplicationScope
import io.github.mfachri820.backupper.data.di.IoDispatcher
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FolderPaths
import io.github.mfachri820.backupper.domain.IndexedState
import io.github.mfachri820.backupper.domain.ScanDecision
import io.github.mfachri820.backupper.domain.ScanDiff
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

sealed interface ScanState {
    data object Idle : ScanState
    data class Running(val filesSeen: Int) : ScanState
    data class Analyzing(val stage: AnalysisStage, val done: Int, val total: Int) : ScanState
    data class Done(
        val filesSeen: Int,
        val added: Int,
        val updated: Int,
        val removed: Int,
        val durationMs: Long,
        val finishedAtElapsed: Long,
    ) : ScanState
    data class Failed(val message: String) : ScanState
}

/**
 * Incremental indexer (brief section 4):
 * 1. MediaStore pass for media metadata (fast, one query).
 * 2. Filesystem walk for everything; unchanged files (path, size, mtime) only get their
 *    lastSeenScanId bumped, new/changed files are (re)written in batches.
 * 3. Rows not seen in this scan are removed (the file vanished).
 * Scans one volume at a time: the phone, or an external drive the user works on. On a drive
 * there is no MediaStore pass, and Backupper's own backup folder and system folders are skipped.
 * Only one scan runs at a time; requests during a scan are queued (once per volume).
 */
@Singleton
class FileScanner @Inject constructor(
    private val db: AppDatabase,
    private val fileDao: FileDao,
    private val mediaStoreReader: MediaStoreReader,
    private val postScan: PostScanProcessor,
    private val activeVolume: io.github.mfachri820.backupper.data.ActiveVolumeRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
    @ApplicationScope private val appScope: CoroutineScope,
) {
    private val mutex = Mutex()
    private val pending = LinkedHashSet<String>() // volume ids, guarded by itself

    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private val _emptyDirs = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    /** Removable empty folders found by the last scan of each volume (brief 5.4), volume-relative. */
    val emptyDirs: StateFlow<Map<String, List<String>>> = _emptyDirs.asStateFlow()

    init {
        // Switching to a drive indexes it (incrementally after the first time).
        appScope.launch {
            activeVolume.active.collect { if (!Volumes.isPhone(it)) requestScan(it) }
        }
    }

    /** Rescans the phone and, if the user is working on a drive, that drive too. */
    fun requestScan() {
        requestScan(Volumes.PRIMARY)
        val active = activeVolume.active.value
        if (!Volumes.isPhone(active)) requestScan(active)
    }

    /** Starts a scan of [volumeId] in the background (or queues one if a scan is running). */
    fun requestScan(volumeId: String) {
        synchronized(pending) { pending += volumeId }
        appScope.launch {
            // Whoever holds the lock drains the queue; re-check after unlocking so a request
            // that arrived just before the unlock isn't left waiting.
            while (synchronized(pending) { pending.isNotEmpty() } && mutex.tryLock()) {
                try {
                    while (true) {
                        val next = synchronized(pending) { pending.firstOrNull()?.also { pending.remove(it) } } ?: break
                        runScan(next)
                    }
                } finally {
                    mutex.unlock()
                }
            }
        }
    }

    private suspend fun runScan(volumeId: String) = withContext(io) {
        if (Volumes.overrideRoot == null && !AllFilesAccess.isGranted()) return@withContext
        val root = Volumes.rootOf(volumeId) ?: return@withContext
        val onPhone = Volumes.isPhone(volumeId)
        val started = SystemClock.elapsedRealtime()
        val scanId = System.currentTimeMillis()
        _state.value = ScanState.Running(0)
        try {
            val existing = HashMap<String, IndexedState>()
            for (s in fileDao.snapshot(volumeId)) {
                existing[s.relativePath] = IndexedState(s.id, s.sizeBytes, s.modifiedAt, s.firstSeenAt, s.isLocked)
            }
            // MediaStore only covers the phone reliably; drives get their kind from the extension.
            val media = if (onPhone) mediaStoreReader.read(root) else HashMap()
            val skipDir: (String) -> Boolean = if (onPhone) FolderPaths::shouldSkipDir else FolderPaths::shouldSkipDriveDir

            val seenIds = ArrayList<Long>(BATCH_SEEN)
            val writes = ArrayList<FileEntity>(BATCH_WRITE)
            var seen = 0
            var added = 0
            var updated = 0

            val empty = ArrayList<String>()
            for (entry in FileWalker.walk(root, skipDir) { dir -> if (FolderPaths.isRemovableEmptyDir(dir)) empty += dir }) {
                seen++
                when (val d = ScanDiff.decide(existing[entry.relativePath], entry.sizeBytes, entry.modifiedAt)) {
                    is ScanDecision.Unchanged -> {
                        seenIds += d.id
                        if (seenIds.size >= BATCH_SEEN) flushSeen(seenIds, scanId)
                    }
                    is ScanDecision.Changed -> {
                        updated++
                        writes += entityFor(volumeId, entry, media[entry.relativePath], scanId, d.id, d.firstSeenAt, d.isLocked)
                    }
                    ScanDecision.New -> {
                        added++
                        writes += entityFor(volumeId, entry, media[entry.relativePath], scanId, 0, scanId, false)
                    }
                }
                if (writes.size >= BATCH_WRITE) flushWrites(writes)
                if (seen % PROGRESS_EVERY == 0) {
                    coroutineContext.ensureActive()
                    _state.value = ScanState.Running(seen)
                }
            }
            flushSeen(seenIds, scanId)
            flushWrites(writes)
            val removed = fileDao.deleteNotSeenIn(volumeId, scanId)
            _emptyDirs.value = _emptyDirs.value + (volumeId to empty.toList())

            // Duplicates and importance labels. A failure here must not hide the fresh index.
            try {
                postScan.analyze(volumeId) { stage, done, total -> _state.value = ScanState.Analyzing(stage, done, total) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLog.e(TAG, "Analysis failed", e)
            }

            val duration = SystemClock.elapsedRealtime() - started
            _state.value = ScanState.Done(seen, added, updated, removed, duration, SystemClock.elapsedRealtime())
            AppLog.i(TAG, "Scan done (${if (onPhone) "phone" else "drive"}): $seen files, +$added ~$updated -$removed in ${duration}ms")
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLog.e(TAG, "Scan failed", e)
            _state.value = ScanState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun flushSeen(ids: ArrayList<Long>, scanId: Long) {
        if (ids.isEmpty()) return
        fileDao.markSeen(ids.toList(), scanId)
        ids.clear()
    }

    private suspend fun flushWrites(rows: ArrayList<FileEntity>) {
        if (rows.isEmpty()) return
        val batch = rows.toList()
        rows.clear()
        db.withTransaction { fileDao.upsert(batch) }
    }

    private fun entityFor(
        volumeId: String,
        entry: WalkEntry,
        media: MediaInfo?,
        scanId: Long,
        id: Long,
        firstSeenAt: Long,
        isLocked: Boolean,
    ): FileEntity {
        val ext = FolderPaths.extensionOf(entry.name)
        return FileEntity(
            id = id,
            volumeId = volumeId,
            relativePath = entry.relativePath,
            parentPath = FolderPaths.parentOf(entry.relativePath),
            name = entry.name,
            extension = ext,
            mimeType = media?.mimeType,
            kind = FileKind.classify(ext, media?.mimeType),
            sizeBytes = entry.sizeBytes,
            modifiedAt = entry.modifiedAt,
            width = media?.width,
            height = media?.height,
            durationMs = media?.durationMs,
            isHidden = FolderPaths.isHidden(entry.relativePath),
            isLocked = isLocked,
            isFavorite = media?.isFavorite ?: false,
            firstSeenAt = firstSeenAt,
            lastSeenScanId = scanId,
        )
    }

    private companion object {
        val TAG = if (BuildConfig.DEBUG) "FileScanner" else "Scanner"
        const val BATCH_SEEN = 900 // stays under SQLite's 999 bound-parameter limit
        const val BATCH_WRITE = 500
        const val PROGRESS_EVERY = 500
    }
}
