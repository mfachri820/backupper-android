package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.data.db.BackupDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Which indexed files have an up-to-date copy on a backup drive ("Backed up ✓", brief 5.3). */
@Singleton
class BackedUpRepository @Inject constructor(private val dao: BackupDao) {
    fun observeIds(): Flow<Set<Long>> = dao.observeBackedUpIds().map { it.toHashSet() }
}
