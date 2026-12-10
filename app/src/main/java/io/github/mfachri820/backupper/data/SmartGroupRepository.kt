package io.github.mfachri820.backupper.data

import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.GroupTotal
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.PhotoMetrics
import io.github.mfachri820.backupper.domain.SmartGroup
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

data class SmartGroupSummary(val group: SmartGroup, val itemCount: Int, val bytesToFree: Long)

/**
 * Cleanup suggestions (brief 5.4). Every group excludes locked files, files the user already
 * reviewed (Keep) and files already staged in the Tray, so decided items disappear from them.
 * Groups cover the volume the user is working on (phone or a drive); duplicates are found
 * within that volume only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class SmartGroupRepository @Inject constructor(
    private val dao: AnalysisDao,
    private val settings: SettingsRepository,
    private val activeVolume: ActiveVolumeRepository,
) {
    /** (settings, active volume id), re-emitted when either changes. */
    private val context: Flow<Pair<AppSettings, String>> = combine(settings.settings, activeVolume.active) { s, v -> s to v }

    fun observeSummaries(): Flow<List<SmartGroupSummary>> = context.flatMapLatest { (s, v) ->
        val flows = SmartGroup.entries.map { group ->
            if (group == SmartGroup.DUPLICATES) {
                dao.observeFiles(query(group, s, v, FileSort.SIZE)).map { duplicateSummary(it) }
            } else if (group == SmartGroup.SIMILAR) {
                dao.observeFiles(query(group, s, v, FileSort.DATE)).map { similarSummary(it) }
            } else {
                dao.observeTotal(totalQuery(group, s, v)).map { SmartGroupSummary(group, it.itemCount, it.totalBytes) }
            }
        }
        combine(flows) { arr -> arr.filter { it.itemCount > 0 }.sortedByDescending { it.bytesToFree } }
    }

    fun observeInboxTotal(): Flow<GroupTotal> = activeVolume.active.flatMapLatest { v ->
        dao.observeTotal(
            SimpleSQLiteQuery("SELECT COUNT(*) AS itemCount, COALESCE(SUM(f.sizeBytes), 0) AS totalBytes FROM files f WHERE $INBOX_WHERE", arrayOf<Any>(v)),
        )
    }

    fun observeFiles(group: SmartGroup, sort: FileSort): Flow<List<FileEntity>> =
        context.flatMapLatest { (s, v) ->
            val flow = dao.observeFiles(query(group, s, v, sort))
            if (group == SmartGroup.SIMILAR) flow.map { files -> similarGroups(files).flatten() } else flow
        }

    /** Bursts/near-duplicates as lists of files, best shot first (sharpest, then highest resolution). */
    fun similarGroups(files: List<FileEntity>): List<List<FileEntity>> {
        val byId = files.associateBy { it.id }
        return PhotoMetrics.similarGroups(files.mapNotNull { f -> f.perceptualHash?.let { PhotoMetrics.PhotoPoint(f.id, f.modifiedAt, it) } })
            .map { ids -> ids.mapNotNull { byId[it] }.sortedWith(compareByDescending<FileEntity> { it.sharpness ?: 0.0 }.thenByDescending { (it.width ?: 0).toLong() * (it.height ?: 0) }) }
    }

    private fun similarSummary(files: List<FileEntity>): SmartGroupSummary {
        val groups = similarGroups(files)
        return SmartGroupSummary(SmartGroup.SIMILAR, groups.sumOf { it.size - 1 }, groups.sumOf { g -> g.drop(1).sumOf { it.sizeBytes } })
    }

    fun observeInbox(sort: FileSort): Flow<List<FileEntity>> = activeVolume.active.flatMapLatest { v ->
        dao.observeFiles(SimpleSQLiteQuery("SELECT f.* FROM files f WHERE $INBOX_WHERE ${orderBy(sort)}", arrayOf<Any>(v)))
    }

    private fun query(group: SmartGroup, s: AppSettings, volumeId: String, sort: FileSort): SimpleSQLiteQuery {
        val (where, args) = where(group, s, volumeId)
        val order = if (group == SmartGroup.DUPLICATES) "ORDER BY f.sizeBytes DESC, f.fullHash, f.id" else orderBy(sort)
        // BASE's single parameter (the volume) comes first in the statement.
        return SimpleSQLiteQuery("SELECT f.* FROM files f WHERE $BASE AND $where $order", arrayOf<Any>(volumeId, *args))
    }

    private fun totalQuery(group: SmartGroup, s: AppSettings, volumeId: String): SimpleSQLiteQuery {
        val (where, args) = where(group, s, volumeId)
        return SimpleSQLiteQuery(
            "SELECT COUNT(*) AS itemCount, COALESCE(SUM(f.sizeBytes), 0) AS totalBytes FROM files f WHERE $BASE AND $where",
            arrayOf<Any>(volumeId, *args),
        )
    }

    private fun where(group: SmartGroup, s: AppSettings, volumeId: String): Pair<String, Array<Any>> {
        val now = System.currentTimeMillis()
        return when (group) {
            SmartGroup.LARGE -> "f.sizeBytes >= ?" to arrayOf<Any>(s.largeFileBytes)
            SmartGroup.DUPLICATES -> "f.fullHash IS NOT NULL AND f.fullHash IN " +
                "(SELECT fullHash FROM files WHERE fullHash IS NOT NULL AND volumeId = ? GROUP BY fullHash HAVING COUNT(*) > 1)" to arrayOf<Any>(volumeId)
            SmartGroup.BIG_VIDEOS -> "f.id IN (SELECT id FROM files WHERE kind = 'VIDEO' AND volumeId = ? ORDER BY sizeBytes DESC LIMIT 50)" to arrayOf<Any>(volumeId)
            SmartGroup.SCREENSHOTS -> "f.kind IN ('IMAGE', 'VIDEO') AND (f.parentPath LIKE '%Screenshots' OR f.parentPath LIKE '%Screenshots/%' " +
                "OR f.parentPath LIKE '%ScreenRecord%' OR f.name LIKE 'Screenshot%') AND f.modifiedAt < ?" to
                arrayOf<Any>(now - TimeUnit.DAYS.toMillis(30))
            SmartGroup.OLD_DOWNLOADS -> "(f.parentPath = 'Download' OR f.parentPath LIKE 'Download/%') AND f.modifiedAt < ?" to
                arrayOf<Any>(now - TimeUnit.DAYS.toMillis(90))
            SmartGroup.APKS -> "f.kind = 'APK'" to emptyArray<Any>()
            SmartGroup.MESSENGER_RECEIVED -> "$MESSENGER AND NOT $SENT" to emptyArray<Any>()
            SmartGroup.MESSENGER_SENT -> "$MESSENGER AND $SENT" to emptyArray<Any>()
            SmartGroup.JUNK_FILES -> "(f.sizeBytes = 0 OR f.extension IN ('tmp', 'temp', 'part', 'crdownload', 'partial') OR f.name LIKE '~\$%')" to emptyArray<Any>()
            SmartGroup.LIKELY_JUNK -> "EXISTS (SELECT 1 FROM verdicts v WHERE v.fileId = f.id AND v.label = 'JUNK')" to emptyArray<Any>()
            SmartGroup.SIMILAR -> "f.kind = 'IMAGE' AND f.perceptualHash IS NOT NULL AND f.sharpness >= 0" to emptyArray<Any>()
            SmartGroup.BLURRY -> "f.kind = 'IMAGE' AND f.sharpness >= 0 AND (f.sharpness < ? OR f.brightness < ?)" to
                arrayOf<Any>(PhotoMetrics.BLUR_THRESHOLD, PhotoMetrics.DARK_THRESHOLD)
            SmartGroup.BACKED_UP -> "EXISTS (SELECT 1 FROM manifest m WHERE m.sourceVolumeId = f.volumeId AND m.sourcePath = f.relativePath " +
                "AND m.sizeBytes = f.sizeBytes AND m.modifiedAt = f.modifiedAt)" to emptyArray<Any>()
        }
    }

    /** Space freed by keeping one copy per hash among the visible duplicates. */
    private fun duplicateSummary(files: List<FileEntity>): SmartGroupSummary {
        var count = 0
        var bytes = 0L
        files.groupBy { it.fullHash }.values.forEach { copies ->
            if (copies.size > 1) {
                count += copies.size - 1
                bytes += copies.drop(1).sumOf { it.sizeBytes }
            }
        }
        return SmartGroupSummary(SmartGroup.DUPLICATES, count, bytes)
    }

    companion object {
        /** On the given volume (one parameter), not locked, not reviewed, not already in the Tray. */
        private const val BASE = "f.volumeId = ? AND f.isLocked = 0 AND f.reviewedAt IS NULL AND NOT EXISTS (SELECT 1 FROM tray_items t WHERE t.fileId = f.id)"
        private const val MESSENGER = "(((f.parentPath LIKE '%WhatsApp%' AND f.parentPath LIKE '%/Media%') OR f.parentPath LIKE '%Telegram%') " +
            "AND f.kind IN ('IMAGE', 'VIDEO', 'AUDIO', 'DOCUMENT'))"
        private const val SENT = "(f.parentPath LIKE '%/Sent' OR f.parentPath LIKE '%/Sent/%')"

        /** Decide-later inbox (brief 6.5): everything staged as Later, plus unreviewed UNSURE files. */
        private const val INBOX_WHERE = "f.volumeId = ? AND f.isLocked = 0 AND (" +
            "EXISTS (SELECT 1 FROM tray_items t WHERE t.fileId = f.id AND t.`action` = 'LATER') OR (" +
            "f.reviewedAt IS NULL AND NOT EXISTS (SELECT 1 FROM tray_items t WHERE t.fileId = f.id) " +
            "AND EXISTS (SELECT 1 FROM verdicts v WHERE v.fileId = f.id AND v.label = 'UNSURE')))"

        fun orderBy(sort: FileSort): String = when (sort) {
            FileSort.DATE -> "ORDER BY f.modifiedAt DESC, f.id"
            FileSort.SIZE -> "ORDER BY f.sizeBytes DESC, f.id"
            FileSort.NAME -> "ORDER BY f.name COLLATE NOCASE, f.id"
        }
    }
}
