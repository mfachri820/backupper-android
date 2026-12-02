package io.github.mfachri820.backupper.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.data.di.IoDispatcher
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

data class DeviceStorage(val totalBytes: Long, val freeBytes: Long) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
}

/** Total/free space of the phone's internal storage, the same numbers Settings › Storage uses. */
@Singleton
class StorageRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun deviceStorage(): DeviceStorage = withContext(io) {
        val stats = context.getSystemService(StorageStatsManager::class.java)
        try {
            // StorageStatsManager reports the marketed capacity (e.g. 256 GB) like Settings does.
            DeviceStorage(
                totalBytes = stats.getTotalBytes(StorageManager.UUID_DEFAULT),
                freeBytes = stats.getFreeBytes(StorageManager.UUID_DEFAULT),
            )
        } catch (_: IOException) {
            val fs = StatFs(Environment.getDataDirectory().path)
            DeviceStorage(totalBytes = fs.totalBytes, freeBytes = fs.availableBytes)
        }
    }
}
