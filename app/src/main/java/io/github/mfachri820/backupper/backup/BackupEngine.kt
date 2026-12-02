package io.github.mfachri820.backupper.backup

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

enum class BackupMode { COPY, MOVE }

/** One phone file to back up. [relativePath] is volume-relative; it becomes the path on the drive. */
data class SourceItem(
    val fileId: Long?,
    val volumeId: String,
    val relativePath: String,
    val file: File,
    val sizeBytes: Long,
    val modifiedAt: Long,
)

data class ManifestEntry(
    val sourceVolumeId: String,
    val sourcePath: String,
    val destPath: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val hash: String,
    val backedUpAt: Long,
    val deviceId: String,
    val driveId: String,
)

/** Where the engine checkpoints progress (brief 7.3 step 5). Room on the phone, fakes in tests. */
interface ManifestStore {
    suspend fun find(driveId: String, sourceVolumeId: String, sourcePath: String): ManifestEntry?
    suspend fun record(entry: ManifestEntry)
}

/** Removes a phone file after its copy is verified (Move mode). Returns false if it couldn't. */
fun interface SourceRemover {
    suspend fun remove(item: SourceItem): Boolean
}

enum class FailureReason { TOO_LARGE_FOR_DRIVE, DISK_FULL, SOURCE_UNREADABLE, WRITE_FAILED, VERIFY_FAILED, SOURCE_CHANGED, REMOVE_FAILED }

data class ItemFailure(val path: String, val reason: FailureReason, val detail: String? = null)

enum class RunOutcome { COMPLETED, INTERRUPTED, DISK_FULL, CANCELLED, PAUSED }

data class BackupReport(
    val outcome: RunOutcome,
    val copied: Int,
    val copiedBytes: Long,
    val skipped: Int,
    val verified: Int,
    val removedFromPhone: Int,
    val renamedOnDrive: Int,
    val failures: List<ItemFailure>,
    val durationMs: Long,
) {
    val averageBytesPerSecond: Long get() = if (durationMs <= 0) 0 else copiedBytes * 1000 / durationMs
}

data class BackupProgress(
    val doneItems: Int,
    val totalItems: Int,
    val doneBytes: Long,
    val totalBytes: Long,
    val currentPath: String?,
    val bytesPerSecond: Long,
)

data class EngineConfig(
    val mode: BackupMode,
    /** e.g. "Backupper/Galaxy S24" — files go to "<destRoot>/<relativePath>". */
    val destRoot: String,
    val driveId: String,
    val deviceId: String,
    val bufferSize: Int = 2 * 1024 * 1024,
    /** Keep this much free on the drive. */
    val freeSpaceMarginBytes: Long = 256L * 1024 * 1024,
    /** Copy mode: fully re-hash every Nth file (and size-check the rest). Move mode always hashes. */
    val sampleEvery: Int = 20,
    val fullVerify: Boolean = false,
)

/**
 * The backup engine (brief 7.3). Reliability rules, all enforced here:
 * - incremental: unchanged files (manifest size + mtime, copy still on the drive) are skipped;
 * - each copy goes to ".<name>.part", is hashed while read, fsynced, then renamed into place;
 * - never overwrites: same content → skip, different content → keep both (" (1)");
 * - verification by re-reading (mandatory full hash in Move mode);
 * - a source file is removed ONLY after a full-hash-verified copy exists (Move mode);
 * - checkpoint (manifest record) after every file, so any interruption resumes cleanly;
 * - leftover .part files from interrupted runs are deleted at the start.
 */
class BackupEngine(
    target: BackupTarget,
    private val manifest: ManifestStore,
    private val remover: SourceRemover,
    private val config: EngineConfig,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val target = GuardedTarget(target)

    suspend fun run(
        items: List<SourceItem>,
        onProgress: (BackupProgress) -> Unit = {},
        shouldPause: () -> Boolean = { false },
    ): BackupReport = withContext(Dispatchers.IO) {
        val started = clock()
        var copied = 0
        var copiedBytes = 0L
        var skipped = 0
        var verified = 0
        var removed = 0
        var renamed = 0
        var doneBytes = 0L
        val failures = ArrayList<ItemFailure>()
        val totalBytes = items.sumOf { it.sizeBytes }

        fun report(outcome: RunOutcome) = BackupReport(outcome, copied, copiedBytes, skipped, verified, removed, renamed, failures, clock() - started)

        cleanupPartFiles()

        for ((index, item) in items.withIndex()) {
            coroutineContext.ensureActive()
            if (shouldPause()) return@withContext report(RunOutcome.PAUSED)
            if (!target.isAvailable()) return@withContext report(RunOutcome.INTERRUPTED)
            val elapsed = (clock() - started).coerceAtLeast(1)
            onProgress(BackupProgress(index, items.size, doneBytes, totalBytes, item.relativePath, copiedBytes * 1000 / elapsed))

            try {
                when (val r = backupOne(item, index)) {
                    is ItemResult.Skipped -> {
                        skipped++
                        if (r.removed) removed++
                    }
                    is ItemResult.Copied -> {
                        copied++
                        copiedBytes += item.sizeBytes
                        if (r.verified) verified++
                        if (r.renamed) renamed++
                        if (r.removed) removed++
                    }
                    is ItemResult.Failed -> {
                        failures += r.failure
                        if (r.failure.reason == FailureReason.DISK_FULL) return@withContext report(RunOutcome.DISK_FULL)
                    }
                }
            } catch (e: IOException) {
                // Most likely the drive was unplugged mid-copy (brief 7.3 step 8).
                if (!target.isAvailable()) return@withContext report(RunOutcome.INTERRUPTED)
                failures += ItemFailure(item.relativePath, FailureReason.WRITE_FAILED, e.message)
            }
            doneBytes += item.sizeBytes
        }
        onProgress(BackupProgress(items.size, items.size, doneBytes, totalBytes, null, 0))
        report(RunOutcome.COMPLETED)
    }

    private sealed interface ItemResult {
        data class Skipped(val removed: Boolean) : ItemResult
        data class Copied(val verified: Boolean, val renamed: Boolean, val removed: Boolean) : ItemResult
        data class Failed(val failure: ItemFailure) : ItemResult
    }

    private suspend fun backupOne(item: SourceItem, index: Int): ItemResult {
        val path = item.relativePath

        // 1. Incremental skip: already backed up and still on the drive.
        val known = manifest.find(config.driveId, item.volumeId, path)
        if (known != null && known.sizeBytes == item.sizeBytes && known.modifiedAt == item.modifiedAt &&
            target.sizeOf(known.destPath) == item.sizeBytes
        ) {
            if (config.mode == BackupMode.MOVE) {
                // Never trust the manifest alone before deleting: re-verify the copy now.
                val sourceHash = hashFile(item.file) ?: return ItemResult.Failed(ItemFailure(path, FailureReason.SOURCE_UNREADABLE))
                val destHash = hashTarget(known.destPath)
                if (destHash != sourceHash || known.hash != sourceHash) {
                    return ItemResult.Failed(ItemFailure(path, FailureReason.VERIFY_FAILED, "copy on drive differs"))
                }
                return ItemResult.Skipped(removed = removeSource(item))
            }
            return ItemResult.Skipped(removed = false)
        }

        // 2. Drive limits.
        val max = target.maxFileSize
        if (max != null && item.sizeBytes > max) {
            return ItemResult.Failed(ItemFailure(path, FailureReason.TOO_LARGE_FOR_DRIVE, "drive limit ${max / (1024 * 1024)} MiB"))
        }
        if (target.freeBytes() < item.sizeBytes + config.freeSpaceMarginBytes) {
            return ItemResult.Failed(ItemFailure(path, FailureReason.DISK_FULL))
        }
        if (!item.file.isFile || !item.file.canRead()) {
            return ItemResult.Failed(ItemFailure(path, FailureReason.SOURCE_UNREADABLE))
        }

        // 3. Destination, with keep-both collision handling.
        var dest = FatNames.sanitizePath("${config.destRoot}/$path")
        var renamed = false
        if (target.exists(dest)) {
            if (target.sizeOf(dest) == item.sizeBytes) {
                val sourceHash = hashFile(item.file)
                if (sourceHash != null && sourceHash == hashTarget(dest)) {
                    // Same content already there (e.g. manifest lost): adopt it, don't copy.
                    record(item, dest, sourceHash)
                    val removedNow = config.mode == BackupMode.MOVE && removeSource(item)
                    return ItemResult.Skipped(removed = removedNow)
                }
            }
            var n = 1
            while (target.exists(FatNames.numbered(dest, n))) n++
            dest = FatNames.numbered(dest, n)
            renamed = true
        }

        // 4. Copy to .part, hashing while reading, fsync, rename.
        val dir = dest.substringBeforeLast('/')
        target.mkdirs(dir)
        val part = FatNames.partPathFor(dest)
        target.delete(part)
        val sourceHash = try {
            copyWithHash(item, part)
        } catch (e: IOException) {
            runCatching { target.delete(part) }
            throw e
        }
        if (item.file.length() != item.sizeBytes || item.file.lastModified() != item.modifiedAt) {
            // The file changed while we copied it; don't record a copy that doesn't match.
            target.delete(part)
            return ItemResult.Failed(ItemFailure(path, FailureReason.SOURCE_CHANGED))
        }
        target.rename(part, dest)

        // 5. Verify.
        val mustHash = config.mode == BackupMode.MOVE || config.fullVerify || index % config.sampleEvery == 0
        val ok = if (mustHash) hashTarget(dest) == sourceHash else target.sizeOf(dest) == item.sizeBytes
        if (!ok) {
            target.delete(dest) // our own fresh copy, inside /Backupper/
            return ItemResult.Failed(ItemFailure(path, FailureReason.VERIFY_FAILED))
        }

        // 6. Timestamps (fast path), then checkpoint.
        target.setLastModified(dest, item.modifiedAt)
        record(item, dest, sourceHash)

        // 7. Move mode: remove the phone copy only after a full-hash verification.
        val removedNow = config.mode == BackupMode.MOVE && mustHash && removeSource(item)
        return ItemResult.Copied(verified = mustHash, renamed = renamed, removed = removedNow)
    }

    private suspend fun removeSource(item: SourceItem): Boolean = try {
        remover.remove(item)
    } catch (_: Exception) {
        false
    }

    private suspend fun record(item: SourceItem, dest: String, hash: String) {
        manifest.record(
            ManifestEntry(
                sourceVolumeId = item.volumeId,
                sourcePath = item.relativePath,
                destPath = dest,
                sizeBytes = item.sizeBytes,
                modifiedAt = item.modifiedAt,
                hash = hash,
                backedUpAt = clock(),
                deviceId = config.deviceId,
                driveId = config.driveId,
            ),
        )
    }

    /**
     * Pipeline (brief 7.3 step 9): one reader (also hashing) and one sequential writer joined by
     * a bounded channel, so reading the phone and writing the drive overlap.
     */
    private suspend fun copyWithHash(item: SourceItem, part: String): String = coroutineScope {
        val md = MessageDigest.getInstance("SHA-256")
        val chunks = Channel<Chunk>(capacity = 3)
        val pool = Channel<ByteArray>(capacity = 5).also { repeat(5) { _ -> it.trySend(ByteArray(config.bufferSize)) } }
        val reader = launchReader(item.file, md, chunks, pool)
        target.openOutput(part).use { out ->
            for (chunk in chunks) {
                out.write(chunk.data, 0, chunk.length)
                pool.send(chunk.data)
            }
            reader.join()
            out.sync()
        }
        md.digest().toHex()
    }

    private class Chunk(val data: ByteArray, val length: Int)

    private fun CoroutineScope.launchReader(file: File, md: MessageDigest, out: Channel<Chunk>, pool: Channel<ByteArray>) = launch {
        try {
            file.inputStream().use { input ->
                while (true) {
                    val buf = pool.receive()
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    out.send(Chunk(buf, n))
                }
            }
        } finally {
            out.close()
        }
    }

    private suspend fun cleanupPartFiles() {
        for (p in target.listPartFiles(GuardedTarget.BACKUP_ROOT)) {
            coroutineContext.ensureActive()
            runCatching { target.delete(p) }
        }
    }

    private fun hashFile(file: File): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> digest(md, input) }
    } catch (_: IOException) {
        null
    }

    private fun hashTarget(path: String): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        target.openInput(path).use { input -> digest(md, input) }
    } catch (_: IOException) {
        null
    }

    private fun digest(md: MessageDigest, input: java.io.InputStream): String {
        val buf = ByteArray(config.bufferSize)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
