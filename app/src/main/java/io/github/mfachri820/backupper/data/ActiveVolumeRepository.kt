package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.backup.DriveRepository
import io.github.mfachri820.backupper.data.di.ApplicationScope
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** A volume the user can work on: the phone, or a mounted external drive. */
data class WorkVolume(
    val id: String,
    /** The drive's name; null for the phone (the UI says "Phone"). */
    val label: String?,
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val isPhone: Boolean get() = id == Volumes.PRIMARY
}

/**
 * Which volume Home, Browse, Explore and the cleanup groups show (the switcher on Home).
 * The choice is remembered; while the chosen drive is unplugged, the phone is used.
 * Backups always copy the phone, whatever is chosen here.
 */
@Singleton
class ActiveVolumeRepository @Inject constructor(
    driveRepository: DriveRepository,
    private val settings: SettingsRepository,
    @ApplicationScope scope: CoroutineScope,
) {
    /** Mounted drives that can be read directly (they need a UUID to be told apart). */
    val drives: StateFlow<List<WorkVolume>> = driveRepository.connectedVolumes
        .map { volumes ->
            volumes.mapNotNull { v ->
                val uuid = v.uuid ?: return@mapNotNull null
                if (v.directory?.canRead() != true) return@mapNotNull null
                WorkVolume(uuid, v.label, v.totalBytes, v.freeBytes)
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The id of the volume in use: the chosen drive if it is plugged in, otherwise the phone. */
    val active: StateFlow<String> = combine(settings.chosenVolume, this.drives) { chosen, ds ->
        if (ds.any { it.id == chosen }) chosen else Volumes.PRIMARY
    }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, Volumes.PRIMARY)

    suspend fun select(volumeId: String) = settings.setChosenVolume(volumeId)
}
