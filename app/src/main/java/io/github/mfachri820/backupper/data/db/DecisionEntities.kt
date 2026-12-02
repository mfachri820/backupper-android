package io.github.mfachri820.backupper.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.importance.Label
import kotlinx.coroutines.flow.Flow

/** One user decision versus the engine's suggestion at that moment (brief 6.5). */
@Entity(
    tableName = "decisions",
    indices = [Index(value = ["parentPath", "kind"]), Index(value = ["fileId"])],
)
data class DecisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileId: Long?,
    val parentPath: String,
    val kind: FileKind,
    val suggested: Label?,
    val decision: TriageDecision,
    val decidedAt: Long,
)

/** A folder+kind the user keeps again and again, so the engine stops calling it junk. */
data class LearnedPattern(val parentPath: String, val kind: FileKind, val kept: Int, val total: Int)

data class MatchStats(val matched: Int, val comparable: Int)

@Dao
interface DecisionDao {
    @Insert
    suspend fun insert(rows: List<DecisionEntity>)

    @Query("DELETE FROM decisions WHERE id IN (SELECT MAX(id) FROM decisions WHERE fileId IN (:fileIds) GROUP BY fileId)")
    suspend fun deleteLatestFor(fileIds: List<Long>)

    @Query("DELETE FROM decisions")
    suspend fun clear()

    /**
     * Patterns the user overrode: suggested junk/unsure but kept at least [minTotal] times with
     * a keep rate of at least [minRate].
     */
    @Query(
        """
        SELECT parentPath, kind,
            SUM(CASE WHEN decision IN ('KEEP', 'SSD') THEN 1 ELSE 0 END) AS kept,
            COUNT(*) AS total
        FROM decisions WHERE suggested IN ('JUNK', 'UNSURE')
        GROUP BY parentPath, kind
        HAVING COUNT(*) >= :minTotal AND SUM(CASE WHEN decision IN ('KEEP', 'SSD') THEN 1 ELSE 0 END) * 1.0 / COUNT(*) >= :minRate
        """,
    )
    suspend fun learnedPatterns(minTotal: Int, minRate: Double): List<LearnedPattern>

    @Query(
        """
        SELECT parentPath, kind,
            SUM(CASE WHEN decision IN ('KEEP', 'SSD') THEN 1 ELSE 0 END) AS kept,
            COUNT(*) AS total
        FROM decisions WHERE suggested IN ('JUNK', 'UNSURE')
        GROUP BY parentPath, kind
        HAVING COUNT(*) >= 3 AND SUM(CASE WHEN decision IN ('KEEP', 'SSD') THEN 1 ELSE 0 END) * 1.0 / COUNT(*) >= 0.8
        """,
    )
    fun observeLearnedPatterns(): Flow<List<LearnedPattern>>

    /** "Suggestions matched your choice X% of the time": Keep↔Keep/SSD, Junk↔Delete. */
    @Query(
        """
        SELECT
            SUM(CASE WHEN (suggested = 'KEEP' AND decision IN ('KEEP', 'SSD')) OR (suggested = 'JUNK' AND decision = 'DELETE') THEN 1 ELSE 0 END) AS matched,
            SUM(CASE WHEN suggested IN ('KEEP', 'JUNK') AND decision != 'LATER' THEN 1 ELSE 0 END) AS comparable
        FROM decisions
        """,
    )
    fun observeStats(): Flow<MatchStats>
}
