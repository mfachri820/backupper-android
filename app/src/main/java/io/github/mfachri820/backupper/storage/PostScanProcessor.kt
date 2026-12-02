package io.github.mfachri820.backupper.storage

import android.util.Log
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.data.db.VerdictEntity
import io.github.mfachri820.backupper.data.di.IoDispatcher
import io.github.mfachri820.backupper.domain.DuplicateCandidate
import io.github.mfachri820.backupper.domain.DuplicateKeeper
import io.github.mfachri820.backupper.importance.FileFeatures
import io.github.mfachri820.backupper.importance.FolderRole
import io.github.mfachri820.backupper.importance.ImportanceClassifier
import io.github.mfachri820.backupper.importance.Reason
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Progress callback: (stage, done, total). */
typealias AnalysisProgress = (AnalysisStage, Int, Int) -> Unit

enum class AnalysisStage { DUPLICATES, CLASSIFYING }

/**
 * Runs after every scan (brief 4 & 6):
 * 1. duplicates — size groups → partial hash (64 KB head+tail) → full SHA-256, all cached;
 * 2. importance — classify files whose cached verdict is missing or stale.
 * The classifier is pluggable: Phase 5 swaps in the composite (rules + Jev) classifier.
 */
@Singleton
class PostScanProcessor @Inject constructor(
    private val analysisDao: AnalysisDao,
    private val verdictDao: VerdictDao,
    private val backupDao: io.github.mfachri820.backupper.data.db.BackupDao,
    private val settings: SettingsRepository,
    private val classifierProvider: Provider<ImportanceClassifier>,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun analyze(progress: AnalysisProgress) = withContext(io) {
        findDuplicates(progress)
        classify(progress)
    }

    private suspend fun findDuplicates(progress: AnalysisProgress) {
        val candidates = analysisDao.sameSizeCandidates(MIN_DUPLICATE_SIZE)
        // Stage 1: partial hashes for every same-size file that lacks one.
        val needPartial = candidates.filter { it.partialHash == null }
        val partials = HashMap<Long, String>()
        candidates.forEach { c -> c.partialHash?.let { partials[c.id] = it } }
        needPartial.forEachIndexed { i, c ->
            if (i % 50 == 0) {
                coroutineContext.ensureActive()
                progress(AnalysisStage.DUPLICATES, i, needPartial.size)
            }
            val file = Volumes.fileOf(c.volumeId, c.relativePath) ?: return@forEachIndexed
            val hash = try { Hashing.partial(file) } catch (_: IOException) { null } ?: return@forEachIndexed
            analysisDao.setPartialHash(c.id, hash)
            partials[c.id] = hash
        }
        // Stage 2: full hashes only where size AND partial hash collide.
        val stillCandidates = candidates
            .filter { partials[it.id] != null }
            .groupBy { it.sizeBytes to partials[it.id] }
            .values.filter { it.size > 1 }.flatten()
            .filter { it.fullHash == null }
        stillCandidates.forEachIndexed { i, c ->
            if (i % 10 == 0) {
                coroutineContext.ensureActive()
                progress(AnalysisStage.DUPLICATES, i, stillCandidates.size)
            }
            val file = Volumes.fileOf(c.volumeId, c.relativePath) ?: return@forEachIndexed
            val hash = try { Hashing.full(file) } catch (_: IOException) { null } ?: return@forEachIndexed
            analysisDao.setFullHash(c.id, hash)
        }
    }

    private suspend fun classify(progress: AnalysisProgress) {
        val s = settings.current()
        val classifier = classifierProvider.get()
        val engineVersion = classifier.engineVersion
        val files = analysisDao.allFiles(Volumes.PRIMARY)
        val cached = verdictDao.keys().associateBy { it.fileId }
        val backedUp = backupDao.backedUpIds().toHashSet()
        // Backup status is part of the cache key: a file that gets backed up must be re-scored
        // (the "not backed up" safety override no longer applies).
        fun versionFor(id: Long) = if (id in backedUp) "$engineVersion+bk" else engineVersion

        // Duplicate context: which hashes have several copies, and which copy is each group's keeper.
        val duplicateGroups = files.filter { it.fullHash != null }.groupBy { it.fullHash!! }.filterValues { it.size > 1 }
        val keepers = duplicateGroups.mapValues { (_, group) -> DuplicateKeeper.choose(group.map { it.toCandidate() }, s.keeperRule) }

        val now = System.currentTimeMillis()
        val keywords = s.keywords.map { it.lowercase() }
        val todo = files.filter { f ->
            val c = cached[f.id]
            c == null || c.fileSize != f.sizeBytes || c.fileModifiedAt != f.modifiedAt || c.engineVersion != versionFor(f.id)
        }
        val batch = ArrayList<VerdictEntity>(BATCH)
        todo.forEachIndexed { i, f ->
            if (i % 200 == 0) {
                coroutineContext.ensureActive()
                progress(AnalysisStage.CLASSIFYING, i, todo.size)
            }
            val features = featuresOf(f, now, keywords, duplicateGroups, keepers).copy(isBackedUp = f.id in backedUp)
            val v = classifier.classify(features)
            batch += VerdictEntity(
                fileId = f.id,
                label = v.label,
                importance = v.importance,
                category = v.category,
                confidence = v.confidence,
                reasons = Reason.encodeAll(v.reasons),
                source = v.source,
                engineVersion = versionFor(f.id),
                fileSize = f.sizeBytes,
                fileModifiedAt = f.modifiedAt,
                computedAt = now,
            )
            if (batch.size >= BATCH) {
                verdictDao.upsert(batch.toList())
                batch.clear()
            }
        }
        if (batch.isNotEmpty()) verdictDao.upsert(batch.toList())
        Log.i(TAG, "Classified ${todo.size} files")
    }

    private fun featuresOf(
        f: FileEntity,
        now: Long,
        keywords: List<String>,
        duplicateGroups: Map<String, List<FileEntity>>,
        keepers: Map<String, Long>,
    ): FileFeatures {
        val lowerName = f.name.lowercase()
        val hash = f.fullHash
        val isDup = hash != null && duplicateGroups.containsKey(hash)
        return FileFeatures(
            name = f.name,
            extension = f.extension,
            kind = f.kind,
            role = FolderRole.of(f.parentPath, f.name),
            sizeBytes = f.sizeBytes,
            ageDays = TimeUnit.MILLISECONDS.toDays((now - f.modifiedAt).coerceAtLeast(0)),
            isFavorite = f.isFavorite,
            isLocked = f.isLocked,
            hasExactDuplicateElsewhere = isDup,
            isDuplicateExtra = isDup && keepers[hash] != f.id,
            isBackedUp = false, // Phase 4: from the backup manifest
            keywordHit = keywords.firstOrNull { it.isNotEmpty() && it in lowerName },
        )
    }

    private fun FileEntity.toCandidate() = DuplicateCandidate(id, parentPath, modifiedAt, width, height, isLocked)

    private companion object {
        const val TAG = "PostScan"
        const val MIN_DUPLICATE_SIZE = 1024L
        const val BATCH = 500
    }
}
