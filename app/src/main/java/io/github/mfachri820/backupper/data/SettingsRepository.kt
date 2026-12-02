package io.github.mfachri820.backupper.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.domain.KeeperRule
import io.github.mfachri820.backupper.domain.SwipeDirection
import io.github.mfachri820.backupper.domain.SwipeMapping
import io.github.mfachri820.backupper.domain.TriageDecision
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
) {
    val largeFileBytes: Long get() = largeFileMb.toLong() * 1_000_000

    companion object {
        const val DEFAULT_TRASH_RETENTION_DAYS = 30
        const val DEFAULT_LARGE_FILE_MB = 100
        val TRASH_RETENTION_CHOICES = listOf(7, 14, 30, 60, 90)
        val LARGE_FILE_CHOICES = listOf(50, 100, 250, 500, 1000)
        val DEFAULT_KEYWORDS = listOf(
            "invoice", "contract", "passport", "certificate", "receipt", "visa", "license", "licence",
            "diploma", "transcript", "insurance", "tax", "bank", "statement", "id card", "ktp", "kk",
            "ijazah", "sertifikat", "kwitansi", "faktur", "npwp", "bpjs", "paspor", "akta",
        )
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
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        AppSettings(
            trashRetentionDays = p[Keys.TRASH_RETENTION_DAYS] ?: AppSettings.DEFAULT_TRASH_RETENTION_DAYS,
            largeFileMb = p[Keys.LARGE_FILE_MB] ?: AppSettings.DEFAULT_LARGE_FILE_MB,
            keywords = p[Keys.KEYWORDS]?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: AppSettings.DEFAULT_KEYWORDS,
            keeperRule = p[Keys.KEEPER_RULE]?.let { name -> KeeperRule.entries.firstOrNull { it.name == name } } ?: KeeperRule.PREFER_CAMERA,
            swipeMapping = p[Keys.SWIPE_MAPPING]?.let(SwipeMapping::decode) ?: SwipeMapping.DEFAULT,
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

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsStore.edit { block(it) }
    }
}
