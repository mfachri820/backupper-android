package io.github.mfachri820.backupper.importance

import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.data.db.DecisionDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.DuplicateCandidate
import io.github.mfachri820.backupper.domain.DuplicateKeeper
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.storage.Volumes
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything needed to turn index rows into [FileFeatures] (brief 6.3: precomputed in Kotlin),
 * plus the user's learned "keep" patterns (brief 6.5). Built once per analysis pass.
 */
class FeatureContext(
    private val duplicateGroups: Map<String, List<FileEntity>>,
    private val keepers: Map<String, Long>,
    private val backedUp: Set<Long>,
    private val keywords: List<String>,
    private val learned: Set<Pair<String, FileKind>>,
    private val now: Long,
) {
    fun features(f: FileEntity): FileFeatures {
        val hash = f.fullHash
        val isDup = hash != null && duplicateGroups.containsKey(hash)
        val lowerName = f.name.lowercase()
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
            isBackedUp = f.id in backedUp,
            keywordHit = keywords.firstOrNull { it.isNotEmpty() && it in lowerName },
        )
    }

    fun isBackedUp(id: Long) = id in backedUp

    /** Brief 6.5: if the user keeps files like this every time, stop calling them junk. */
    fun applyLearning(f: FileEntity, v: ImportanceVerdict): ImportanceVerdict =
        if (v.label != Label.KEEP && (f.parentPath to f.kind) in learned) {
            v.copy(label = Label.KEEP, importance = maxOf(v.importance, 0.7f), reasons = listOf(Reason(ReasonCode.USER_PATTERN_KEEP)) + v.reasons)
        } else {
            v
        }
}

@Singleton
class FeatureContextFactory @Inject constructor(
    private val analysisDao: AnalysisDao,
    private val backupDao: BackupDao,
    private val decisionDao: DecisionDao,
    private val settings: SettingsRepository,
) {
    /** Returns the context and the indexed files it was built from. */
    suspend fun build(): Pair<FeatureContext, List<FileEntity>> {
        val s = settings.current()
        val files = analysisDao.allFiles(Volumes.PRIMARY)
        val groups = files.filter { it.fullHash != null }.groupBy { it.fullHash!! }.filterValues { it.size > 1 }
        val keepers = groups.mapValues { (_, g) ->
            DuplicateKeeper.choose(g.map { DuplicateCandidate(it.id, it.parentPath, it.modifiedAt, it.width, it.height, it.isLocked) }, s.keeperRule)
        }
        val learned = decisionDao.learnedPatterns(LEARN_MIN_DECISIONS, LEARN_MIN_KEEP_RATE).map { it.parentPath to it.kind }.toSet()
        val ctx = FeatureContext(
            duplicateGroups = groups,
            keepers = keepers,
            backedUp = backupDao.backedUpIds().toHashSet(),
            keywords = s.keywords.map { it.lowercase() },
            learned = learned,
            now = System.currentTimeMillis(),
        )
        return ctx to files
    }

    companion object {
        const val LEARN_MIN_DECISIONS = 3
        const val LEARN_MIN_KEEP_RATE = 0.8
    }
}
