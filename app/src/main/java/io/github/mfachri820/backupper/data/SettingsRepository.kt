package io.github.mfachri820.backupper.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.domain.ExplorePrefs
import io.github.mfachri820.backupper.domain.KeeperRule
import io.github.mfachri820.backupper.domain.SwipeDirection
import io.github.mfachri820.backupper.domain.SwipeMapping
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val trashRetentionDays: Int = DEFAULT_TRASH_RETENTION_DAYS,
    val largeFileMb: Int = DEFAULT_LARGE_FILE_MB,
    val keywords: List<String> = DEFAULT_KEYWORDS,
    val keeperRule: KeeperRule = KeeperRule.PREFER_CAMERA,
    val swipeMapping: SwipeMapping = SwipeMapping.DEFAULT,
    val backupSources: Set<BackupSource> = BackupSource.DEFAULT,
    /** Move mode: send phone copies to Backupper's Trash instead of deleting them (brief 7.3 step 10). */
    val moveToTrash: Boolean = false,
    /** Copy mode: re-hash every copied file instead of a size check plus a sample. */
    val fullVerify: Boolean = false,
    /**
     * Plan "keep recent" (brief 7.2): 0 = Copy only. N > 0 = also *move* files older than N days
     * off the phone (after a verified copy), keeping the last N days on the phone.
     */
    val moveOlderThanDays: Int = 0,
) {
    val largeFileBytes: Long get() = largeFileMb.toLong() * 1_000_000

    companion object {
        const val DEFAULT_TRASH_RETENTION_DAYS = 30
        const val DEFAULT_LARGE_FILE_MB = 100
        val TRASH_RETENTION_CHOICES = listOf(7, 14, 30, 60, 90)
        val LARGE_FILE_CHOICES = listOf(50, 100, 250, 500, 1000)
        val MOVE_OLDER_CHOICES = listOf(0, 30, 90, 180, 365)
        val DEFAULT_KEYWORDS = listOf(
            "invoice", "contract", "passport", "certificate", "receipt", "visa", "license", "licence",
            "diploma", "transcript", "insurance", "tax", "bank", "statement", "id card", "ktp", "kk",
            "ijazah", "sertifikat", "kwitansi", "faktur", "npwp", "bpjs", "paspor", "akta",
        )
    }
}

/** Folders a backup covers (brief 7.2 "Sources"). Custom folders come with Plans in Phase 6. */
enum class BackupSource(val prefixes: List<String>) {
    CAMERA(listOf("DCIM")),
    PICTURES(listOf("Pictures")),
    DOCUMENTS(listOf("Documents")),
    DOWNLOAD(listOf("Download")),
    MOVIES(listOf("Movies")),
    MUSIC(listOf("Music", "Recordings")),
    MESSENGER(
        listOf(
            "Android/media/com.whatsapp/WhatsApp/Media",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media",
            "WhatsApp/Media",
            "Telegram",
            "Android/media/org.telegram.messenger/Telegram",
        ),
    ),
    ;

    companion object {
        val DEFAULT = setOf(CAMERA, PICTURES, DOCUMENTS, DOWNLOAD, MOVIES, MUSIC, MESSENGER)
    }
}

/** User preferences (brief section 8: Settings). */
@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val TRASH_RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        val LARGE_FILE_MB = intPreferencesKey("large_file_mb")
        val KEYWORDS = stringPreferencesKey("keywords")
        val KEEPER_RULE = stringPreferencesKey("keeper_rule")
        val SWIPE_MAPPING = stringPreferencesKey("swipe_mapping")
        val BACKUP_SOURCES = stringPreferencesKey("backup_sources")
        val MOVE_TO_TRASH = booleanPreferencesKey("move_to_trash")
        val FULL_VERIFY = booleanPreferencesKey("full_verify")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val LAST_SPEED = longPreferencesKey("last_backup_speed_bps")
        val MOVE_OLDER_DAYS = intPreferencesKey("move_older_than_days")
        val ACTIVE_VOLUME = stringPreferencesKey("active_volume")
        val EXPLORE = stringPreferencesKey("explore_prefs")
    }

    /** Explore's layout, sort and display options (kept across launches). */
    val explorePrefs: Flow<ExplorePrefs> = context.settingsStore.data.map { ExplorePrefs.decode(it[Keys.EXPLORE]) }

    suspend fun updateExplorePrefs(change: (ExplorePrefs) -> ExplorePrefs) = edit {
        it[Keys.EXPLORE] = change(ExplorePrefs.decode(it[Keys.EXPLORE])).encode()
    }

    /** The volume the user chose to work on ("primary" = the phone, otherwise a drive's UUID). */
    val chosenVolume: Flow<String> = context.settingsStore.data.map { it[Keys.ACTIVE_VOLUME] ?: Volumes.PRIMARY }

    suspend fun setChosenVolume(volumeId: String) = edit { it[Keys.ACTIVE_VOLUME] = volumeId }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        AppSettings(
            trashRetentionDays = p[Keys.TRASH_RETENTION_DAYS] ?: AppSettings.DEFAULT_TRASH_RETENTION_DAYS,
            largeFileMb = p[Keys.LARGE_FILE_MB] ?: AppSettings.DEFAULT_LARGE_FILE_MB,
            keywords = p[Keys.KEYWORDS]?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: AppSettings.DEFAULT_KEYWORDS,
            keeperRule = p[Keys.KEEPER_RULE]?.let { name -> KeeperRule.entries.firstOrNull { it.name == name } } ?: KeeperRule.PREFER_CAMERA,
            swipeMapping = p[Keys.SWIPE_MAPPING]?.let(SwipeMapping::decode) ?: SwipeMapping.DEFAULT,
            backupSources = p[Keys.BACKUP_SOURCES]?.split(',')?.mapNotNull { n -> BackupSource.entries.firstOrNull { it.name == n } }?.toSet()
                ?: BackupSource.DEFAULT,
            moveToTrash = p[Keys.MOVE_TO_TRASH] ?: false,
            fullVerify = p[Keys.FULL_VERIFY] ?: false,
            moveOlderThanDays = p[Keys.MOVE_OLDER_DAYS] ?: 0,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setTrashRetentionDays(days: Int) = edit { it[Keys.TRASH_RETENTION_DAYS] = days.coerceIn(1, 365) }
    suspend fun setLargeFileMb(mb: Int) = edit { it[Keys.LARGE_FILE_MB] = mb.coerceIn(1, 100_000) }
    suspend fun setKeywords(words: List<String>) = edit { it[Keys.KEYWORDS] = words.joinToString("\n") }
    suspend fun setKeeperRule(rule: KeeperRule) = edit { it[Keys.KEEPER_RULE] = rule.name }
    suspend fun setSwipe(direction: SwipeDirection, decision: TriageDecision) = edit {
        val current = it[Keys.SWIPE_MAPPING]?.let(SwipeMapping::decode) ?: SwipeMapping.DEFAULT
        it[Keys.SWIPE_MAPPING] = current.with(direction, decision).encode()
    }

    suspend fun setBackupSources(sources: Set<BackupSource>) = edit { it[Keys.BACKUP_SOURCES] = sources.joinToString(",") { s -> s.name } }
    suspend fun setMoveToTrash(value: Boolean) = edit { it[Keys.MOVE_TO_TRASH] = value }
    suspend fun setFullVerify(value: Boolean) = edit { it[Keys.FULL_VERIFY] = value }
    suspend fun setMoveOlderThanDays(days: Int) = edit { it[Keys.MOVE_OLDER_DAYS] = days.coerceIn(0, 3650) }

    /** Stable random id for this phone, stored in the manifest (brief 7.3 step 5). */
    suspend fun deviceId(): String {
        context.settingsStore.data.first()[Keys.DEVICE_ID]?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        edit { it[Keys.DEVICE_ID] = id }
        return id
    }

    suspend fun lastBackupSpeed(): Long? = context.settingsStore.data.first()[Keys.LAST_SPEED]
    suspend fun setLastBackupSpeed(bytesPerSecond: Long) = edit { it[Keys.LAST_SPEED] = bytesPerSecond }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsStore.edit { block(it) }
    }
}
