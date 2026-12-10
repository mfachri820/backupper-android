package io.github.mfachri820.backupper.storage

import io.github.mfachri820.backupper.data.AppLog
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.data.db.VerdictEntity
import io.github.mfachri820.backupper.data.di.IoDispatcher
import io.github.mfachri820.backupper.domain.DuplicateCandidate
import io.github.mfachri820.backupper.domain.DuplicateKeeper
import io.github.mfachri820.backupper.importance.FeatureContextFactory
import io.github.mfachri820.backupper.importance.RuleBasedClassifier
import io.github.mfachri820.backupper.importance.VerdictSource
import io.github.mfachri820.backupper.importance.Reason
import java.io.IOException
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Progress callback: (stage, done, total). */
typealias AnalysisProgress = (AnalysisStage, Int, Int) -> Unit

enum class AnalysisStage { DUPLICATES, PHOTOS, CLASSIFYING }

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
    private val featureContexts: FeatureContextFactory,
    private val rulesProvider: Provider<RuleBasedClassifier>,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    /**
     * Analyses the volume that was just scanned. Importance rules are phone-specific (backup
     * status, messenger folders, Jev), so drives only get duplicates and photo metrics.
     */
    suspend fun analyze(volumeId: String, progress: AnalysisProgress) = withContext(io) {
        findDuplicates(volumeId, progress)
        analyzePhotos(volumeId, progress)
        if (Volumes.isPhone(volumeId)) classify(progress)
    }

    private suspend fun findDuplicates(volumeId: String, progress: AnalysisProgress) {
        val candidates = analysisDao.sameSizeCandidates(volumeId, MIN_DUPLICATE_SIZE)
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

    /** Phase 6: perceptual hash, sharpness and brightness for each photo (cached in the index). */
    private suspend fun analyzePhotos(volumeId: String, progress: AnalysisProgress) {
        val todo = analysisDao.imagesToAnalyze(volumeId)
        todo.forEachIndexed { i, p ->
            if (i % 25 == 0) {
                coroutineContext.ensureActive()
                progress(AnalysisStage.PHOTOS, i, todo.size)
            }
            val file = Volumes.fileOf(p.volumeId, p.relativePath) ?: return@forEachIndexed
            val m = PhotoAnalyzer.analyze(file)
            if (m == null) {
                analysisDao.setPhotoMetrics(p.id, null, -1.0, null)
            } else {
                analysisDao.setPhotoMetrics(p.id, m.hash, m.sharpness, m.brightness)
            }
        }
    }

    private suspend fun classify(progress: AnalysisProgress) {
        // Rules only here (fast, offline). Jev runs separately in JevWorker (brief 6.4).
        val classifier = rulesProvider.get()
        val engineVersion = classifier.engineVersion
        val (ctx, files) = featureContexts.build()
        val cached = verdictDao.keys().associateBy { it.fileId }
        // Backup status is part of the cache key: a file that gets backed up must be re-scored
        // (the "not backed up" safety override no longer applies).
        fun versionFor(id: Long) = if (ctx.isBackedUp(id)) "$engineVersion+bk" else engineVersion

        val now = System.currentTimeMillis()
        val todo = files.filter { f ->
            val c = cached[f.id]
            when {
                c == null -> true
                c.fileSize != f.sizeBytes || c.fileModifiedAt != f.modifiedAt -> true
                c.source == VerdictSource.JEV -> false // keep Jev's answer while the file is unchanged
                else -> c.engineVersion != versionFor(f.id)
            }
        }
        val batch = ArrayList<VerdictEntity>(BATCH)
        todo.forEachIndexed { i, f ->
            if (i % 200 == 0) {
                coroutineContext.ensureActive()
                progress(AnalysisStage.CLASSIFYING, i, todo.size)
            }
            val v = ctx.applyLearning(f, classifier.classify(ctx.features(f)))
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
        AppLog.i(TAG, "Classified ${todo.size} files")
    }

    private companion object {
        const val TAG = "PostScan"
        const val MIN_DUPLICATE_SIZE = 1024L
        const val BATCH = 500
    }
}
