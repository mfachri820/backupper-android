package io.github.mfachri820.backupper.importance

import io.github.mfachri820.backupper.data.DecisionLog
import io.github.mfachri820.backupper.data.db.DecisionDao
import io.github.mfachri820.backupper.data.db.DecisionEntity
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.domain.TriageDecision
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Logs every decision against the suggestion shown at the time (brief 6.5), and turns
 * repeated overrides into a learned "keep" pattern (folder + kind). Simple, transparent and
 * resettable from Settings.
 */
@Singleton
class DecisionLogImpl @Inject constructor(
    private val decisions: DecisionDao,
    private val fileDao: FileDao,
    private val verdictDao: VerdictDao,
) : DecisionLog {

    override suspend fun record(kept: List<Long>, staged: List<Long>, action: TrayAction?) {
        val stagedDecision = when (action) {
            TrayAction.DELETE -> TriageDecision.DELETE
            TrayAction.COPY_TO_SSD, TrayAction.MOVE_TO_SSD -> TriageDecision.SSD
            TrayAction.LATER -> TriageDecision.LATER
            null -> return logOnly(kept, TriageDecision.KEEP)
        }
        logOnly(kept, TriageDecision.KEEP)
        logOnly(staged, stagedDecision)
    }

    private suspend fun logOnly(ids: List<Long>, decision: TriageDecision) {
        if (ids.isEmpty()) return
        val before = decisions.learnedPatterns(FeatureContextFactory.LEARN_MIN_DECISIONS, FeatureContextFactory.LEARN_MIN_KEEP_RATE).map { it.parentPath to it.kind }.toSet()
        val now = System.currentTimeMillis()
        val rows = ids.chunked(900).flatMap { fileDao.byIds(it) }.map { f ->
            DecisionEntity(
                fileId = f.id,
                parentPath = f.parentPath,
                kind = f.kind,
                suggested = verdictDao.get(f.id)?.label,
                decision = decision,
                decidedAt = now,
            )
        }
        decisions.insert(rows)
        // A newly learned pattern: drop the affected verdicts so the next analysis re-scores them.
        val after = decisions.learnedPatterns(FeatureContextFactory.LEARN_MIN_DECISIONS, FeatureContextFactory.LEARN_MIN_KEEP_RATE)
        after.filter { (it.parentPath to it.kind) !in before }.forEach { verdictDao.deleteFor(it.parentPath, it.kind) }
    }

    override suspend fun undo(fileIds: List<Long>) {
        if (fileIds.isNotEmpty()) decisions.deleteLatestFor(fileIds)
    }
}
