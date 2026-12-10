package io.github.mfachri820.backupper.data

import androidx.room.withTransaction
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.AppDatabase
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.TrayDao
import io.github.mfachri820.backupper.data.db.TrayItemEntity
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton

/** The state of one file before a decision, so the decision can be undone exactly. */
data class PriorState(val fileId: Long, val trayAction: TrayAction?, val trayAddedAt: Long?, val reviewedAt: Long?)

/** One undoable step (a card swipe, a viewer button, a group decision). */
data class DecisionRecord(val prior: List<PriorState>, val bytesMarkedToFree: Long)

/**
 * Applies triage/viewer decisions (brief 5.3): Keep marks files reviewed; the others stage a
 * Tray action. Nothing touches files on disk — that only happens on Apply.
 */
@Singleton
class DecisionRepository @Inject constructor(
    private val db: AppDatabase,
    private val fileDao: FileDao,
    private val trayDao: TrayDao,
    private val analysisDao: AnalysisDao,
    private val decisionLog: DecisionLog,
) {
    suspend fun decide(fileIds: List<Long>, decision: TriageDecision): DecisionRecord =
        decideGroup(
            keep = if (decision == TriageDecision.KEEP) fileIds else emptyList(),
            stage = if (decision == TriageDecision.KEEP) emptyList() else fileIds,
            action = decision.trayAction,
        )

    /**
     * Group decision (duplicates / similar photos): [keep] are marked reviewed, [stage] get
     * [action] in the Tray. Locked files are never staged for a destructive action.
     */
    suspend fun decideGroup(keep: List<Long>, stage: List<Long>, action: TrayAction?): DecisionRecord {
        val all = keep + stage
        if (all.isEmpty()) return DecisionRecord(emptyList(), 0)
        val now = System.currentTimeMillis()
        var bytes = 0L
        val prior = db.withTransaction {
            val files = fileDao.byIds(all).associateBy { it.id }
            val tray = trayDao.itemsFor(all).associateBy { it.fileId }
            val prior = all.mapNotNull { id ->
                val f = files[id] ?: return@mapNotNull null
                val t = tray[id]
                PriorState(id, t?.action, t?.addedAt, f.reviewedAt)
            }
            if (keep.isNotEmpty()) {
                analysisDao.setReviewed(keep, now)
                trayDao.remove(keep)
            }
            if (stage.isNotEmpty() && action != null) {
                val allowed = stage.filter { id ->
                    val f = files[id]
                    f != null && !(f.isLocked && action.isDestructive) &&
                        // Only phone files can be sent to a backup drive.
                        !(action.sendsToDrive && !Volumes.isPhone(f.volumeId))
                }
                trayDao.upsert(allowed.map { TrayItemEntity(it, action, now) })
                analysisDao.setReviewed(allowed, null)
                if (action.freesSpace) bytes = allowed.sumOf { files[it]?.sizeBytes ?: 0 }
            }
            prior
        }
        decisionLog.record(keep, stage, action)
        return DecisionRecord(prior, bytes)
    }

    suspend fun undo(record: DecisionRecord) {
        db.withTransaction {
            for (p in record.prior) {
                if (p.trayAction == null) {
                    trayDao.remove(listOf(p.fileId))
                } else {
                    trayDao.upsert(listOf(TrayItemEntity(p.fileId, p.trayAction, p.trayAddedAt ?: System.currentTimeMillis())))
                }
                analysisDao.setReviewed(listOf(p.fileId), p.reviewedAt)
            }
        }
        decisionLog.undo(record.prior.map { it.fileId })
    }
}

/**
 * Records what the user decided versus what the engine suggested (brief 6.5).
 * Phase 3 keeps it as a no-op hook; Phase 5 stores the log and learns from it.
 */
interface DecisionLog {
    suspend fun record(kept: List<Long>, staged: List<Long>, action: TrayAction?)
    suspend fun undo(fileIds: List<Long>)
}
