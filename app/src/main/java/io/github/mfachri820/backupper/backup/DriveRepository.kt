package io.github.mfachri820.backupper.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.data.db.DriveEntity
import io.github.mfachri820.backupper.data.di.IoDispatcher
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A removable volume that is mounted right now. */
data class ConnectedVolume(
    val uuid: String?,
    val label: String,
    val directory: File?,
    val totalBytes: Long,
    val freeBytes: Long,
    val volume: StorageVolume,
)

/** A paired drive plus, if plugged in, its volume. */
data class DriveStatus(val drive: DriveEntity, val volume: ConnectedVolume?) {
    val connected: Boolean get() = volume != null
}

data class DrivesState(
    val drives: List<DriveStatus> = emptyList(),
    /** Mounted removable volumes that aren't paired yet ("New drive detected"). */
    val unpaired: List<ConnectedVolume> = emptyList(),
) {
    val connectedDrive: DriveStatus? get() = drives.firstOrNull { it.connected }
}

/** Marker written to `/Backupper/.backupper/drive.json` (brief 7.1). */
@Serializable
data class DriveMarker(val driveId: String, val createdAt: Long, val createdBy: String = "Backupper", val deviceName: String = "")

/**
 * Pairing and recognising backup drives (brief 7.1) and building the right [BackupTarget]
 * for them: java.io fast path when the volume directory is writable, SAF otherwise.
 */
@Singleton
class DriveRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BackupDao,
    private val settings: SettingsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val storageManager = context.getSystemService(StorageManager::class.java)
    private val volumes = MutableStateFlow<List<ConnectedVolume>>(emptyList())
    private var callbackRegistered = false
    private val json = Json { ignoreUnknownKeys = true }

    val state: Flow<DrivesState> = combine(dao.observeDrives(), volumes) { drives, vols ->
        val statuses = drives.map { d -> DriveStatus(d, vols.firstOrNull { v -> v.uuid != null && v.uuid == d.volumeUuid }) }
        val pairedUuids = drives.mapNotNull { it.volumeUuid }.toSet()
        DrivesState(statuses, vols.filter { it.uuid == null || it.uuid !in pairedUuids })
    }

    val connectedVolumes: StateFlow<List<ConnectedVolume>> = volumes.asStateFlow()

    /** Re-reads mounted volumes; also called on every resume (brief 3). */
    fun refresh() {
        volumes.value = storageManager.storageVolumes
            .filter { it.isRemovable && !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }
            .map { v ->
                val dir = v.directory
                val (total, free) = try {
                    dir?.let { StatFs(it.path).let { s -> s.totalBytes to s.availableBytes } } ?: (0L to 0L)
                } catch (_: Exception) {
                    0L to 0L
                }
                ConnectedVolume(v.uuid, v.getDescription(context) ?: "USB drive", dir, total, free, v)
            }
        // Lets the index, thumbnails and the Trash reach files on drives the user works on.
        Volumes.setDrives(
            volumes.value.mapNotNull { v -> val uuid = v.uuid; val dir = v.directory; if (uuid != null && dir != null) uuid to dir else null }.toMap(),
        )
    }

    /** Plug/unplug detection while the app runs (brief 3). */
    fun startWatching() {
        refresh()
        if (callbackRegistered) return
        storageManager.registerStorageVolumeCallback(
            Executors.newSingleThreadExecutor(),
            object : StorageManager.StorageVolumeCallback() {
                override fun onStateChanged(volume: StorageVolume) = refresh()
            },
        )
        callbackRegistered = true
    }

    /** SAF grant on the drive root (brief 3): StorageVolume.createOpenDocumentTreeIntent(). */
    fun pairingIntent(volume: ConnectedVolume): Intent = volume.volume.createOpenDocumentTreeIntent()

    /**
     * Completes pairing after the user granted [treeUri]: persists the grant, writes (or reads
     * back) drive.json so the drive is recognised even if its UUID changes, imports an existing
     * manifest, and stores the drive.
     */
    suspend fun completePairing(volume: ConnectedVolume, treeUri: Uri): DriveEntity = withContext(io) {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        val target = GuardedTarget(buildTarget(volume, treeUri.toString()))
        val existing = readMarker(target)
        val marker = existing ?: DriveMarker(UUID.randomUUID().toString(), System.currentTimeMillis(), deviceName = deviceName())
        if (existing == null) writeMarker(target, marker)
        val drive = DriveEntity(
            driveId = marker.driveId,
            volumeUuid = volume.uuid,
            label = volume.label,
            treeUri = treeUri.toString(),
            deviceFolder = deviceFolderName(),
            pairedAt = dao.drive(marker.driveId)?.pairedAt ?: System.currentTimeMillis(),
            lastBackupAt = dao.drive(marker.driveId)?.lastBackupAt,
        )
        dao.upsertDrive(drive)
        drive
    }

    suspend fun forget(driveId: String) = dao.deleteDrive(driveId)

    /** The writable target for a connected paired drive. */
    fun targetFor(status: DriveStatus): BackupTarget? {
        val volume = status.volume ?: return null
        return buildTarget(volume, status.drive.treeUri)
    }

    private fun buildTarget(volume: ConnectedVolume, treeUri: String?): BackupTarget {
        val maxFile = if (fsTypeOf(volume) == "vfat") FAT32_MAX else null
        val dir = volume.directory
        if (dir != null && canWriteDirectly(dir)) return FileSystemTarget(dir, maxFile)
        val uri = treeUri?.let(Uri::parse) ?: throw IOException("Drive not granted; pair it again")
        return SafTarget(context.contentResolver, uri, dir, maxFile)
    }

    /** Fast-path probe: can we create and delete a file under /Backupper/.backupper/ ? */
    private fun canWriteDirectly(dir: File): Boolean = try {
        val meta = File(dir, "${GuardedTarget.BACKUP_ROOT}/$META_DIR")
        meta.mkdirs()
        val probe = File(meta, ".probe-${System.nanoTime()}")
        probe.writeText("ok")
        probe.delete()
    } catch (_: Exception) {
        false
    }

    /** "vfat" for FAT32 (4 GiB file limit), "exfat", … from /proc/mounts; null if unknown. */
    private fun fsTypeOf(volume: ConnectedVolume): String? {
        val uuid = volume.uuid ?: return null
        return try {
            File("/proc/mounts").readLines()
                .map { it.split(' ') }
                .firstOrNull { it.size > 2 && (it[1] == "/mnt/media_rw/$uuid" || it[1] == "/storage/$uuid") && it[2] != "fuse" }
                ?.get(2)
        } catch (_: Exception) {
            null
        }
    }

    private fun readMarker(target: BackupTarget): DriveMarker? = try {
        target.openInput(MARKER_PATH).use { json.decodeFromString(DriveMarker.serializer(), it.readBytes().decodeToString()) }
    } catch (_: Exception) {
        null
    }

    private fun writeMarker(target: BackupTarget, marker: DriveMarker) {
        target.mkdirs("${GuardedTarget.BACKUP_ROOT}/$META_DIR")
        val bytes = json.encodeToString(DriveMarker.serializer(), marker).toByteArray()
        target.openOutput(MARKER_PATH).use { out ->
            out.write(bytes, 0, bytes.size)
            out.sync()
        }
    }

    /** Folder name for this phone under /Backupper/ (brief 7.1: "/Backupper/<device model>/"). */
    fun deviceFolderName(): String = FatNames.sanitizeSegment(deviceName())

    private fun deviceName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: Build.MODEL

    companion object {
        const val META_DIR = ".backupper"
        const val MARKER_PATH = "${GuardedTarget.BACKUP_ROOT}/$META_DIR/drive.json"
        const val MANIFEST_PATH = "${GuardedTarget.BACKUP_ROOT}/$META_DIR/manifest.db"
        const val FAT32_MAX = 4L * 1024 * 1024 * 1024 - 1
    }
}
