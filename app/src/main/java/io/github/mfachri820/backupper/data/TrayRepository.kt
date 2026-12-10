package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.TrayActionTotal
import io.github.mfachri820.backupper.data.db.TrayDao
import io.github.mfachri820.backupper.data.db.TrayEntry
import io.github.mfachri820.backupper.data.db.TrayItemEntity
import io.github.mfachri820.backupper.domain.TrayAction
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class TraySummary(val totals: List<TrayActionTotal>) {
    val itemCount: Int get() = totals.sumOf { it.itemCount }
    val bytesToFree: Long get() = totals.filter { it.action.freesSpace }.sumOf { it.totalBytes }
    fun countOf(action: TrayAction): Int = totals.firstOrNull { it.action == action }?.itemCount ?: 0
    fun bytesOf(action: TrayAction): Long = totals.firstOrNull { it.action == action }?.totalBytes ?: 0
    val isEmpty: Boolean get() = itemCount == 0
}

data class AddToTrayResult(val added: Int, val skippedLocked: Int, val skippedNotOnPhone: Int = 0)

/** The global staging basket (brief 5.1). Nothing here touches files on disk. */
@Singleton
class TrayRepository @Inject constructor(
    private val trayDao: TrayDao,
    private val fileDao: FileDao,
) {
    fun observeEntries(): Flow<List<TrayEntry>> = trayDao.observeEntries()

    fun observeSummary(): Flow<TraySummary> = trayDao.observeTotals().map(::TraySummary)

    /** fileId → action, for badges on grid cells. */
    fun observeActions(): Flow<Map<Long, TrayAction>> =
        trayDao.observeActions().map { list -> list.associate { it.fileId to it.action } }

    /**
     * Stages [fileIds] with [action]. Locked files are never staged for a destructive action
     * (brief 5.5); they are counted in [AddToTrayResult.skippedLocked] instead. Files already on a
     * drive are never staged to be sent to a drive ([AddToTrayResult.skippedNotOnPhone]).
     */
    suspend fun add(fileIds: Collection<Long>, action: TrayAction): AddToTrayResult {
        if (fileIds.isEmpty()) return AddToTrayResult(0, 0)
        val ids = fileIds.toList()
        val locked = if (action.isDestructive) {
            ids.chunked(900).flatMap { fileDao.lockedAmong(it) }.toSet()
        } else {
            emptySet()
        }
        val offPhone = notOnPhone(ids, action)
        val now = System.currentTimeMillis()
        val items = ids.filter { it !in locked && it !in offPhone }.map { TrayItemEntity(it, action, now) }
        items.chunked(500).forEach { trayDao.upsert(it) }
        return AddToTrayResult(added = items.size, skippedLocked = locked.size, skippedNotOnPhone = (offPhone - locked).size)
    }

    suspend fun setAction(fileIds: List<Long>, action: TrayAction) {
        val locked = if (action.isDestructive) fileIds.chunked(900).flatMap { fileDao.lockedAmong(it) }.toSet() else emptySet()
        val offPhone = notOnPhone(fileIds, action)
        fileIds.filter { it !in locked && it !in offPhone }.chunked(900).forEach { trayDao.setAction(it, action) }
    }

    private suspend fun notOnPhone(ids: List<Long>, action: TrayAction): Set<Long> =
        if (action.sendsToDrive) ids.chunked(900).flatMap { fileDao.notOnPhoneAmong(it) }.toSet() else emptySet()

    suspend fun remove(fileIds: List<Long>) = fileIds.chunked(900).forEach { trayDao.remove(it) }

    suspend fun clear(action: TrayAction) = trayDao.clearAction(action)

    suspend fun entriesWithAction(action: TrayAction): List<TrayEntry> = trayDao.entriesWithAction(action)
}
