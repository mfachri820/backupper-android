package io.github.mfachri820.backupper.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val trashRetentionDays: Int = DEFAULT_TRASH_RETENTION_DAYS,
) {
    companion object {
        const val DEFAULT_TRASH_RETENTION_DAYS = 30
        val TRASH_RETENTION_CHOICES = listOf(7, 14, 30, 60, 90)
    }
}

/** User preferences (brief section 8: Settings). Grows phase by phase. */
@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val TRASH_RETENTION_DAYS = intPreferencesKey("trash_retention_days")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        AppSettings(
            trashRetentionDays = p[Keys.TRASH_RETENTION_DAYS] ?: AppSettings.DEFAULT_TRASH_RETENTION_DAYS,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setTrashRetentionDays(days: Int) {
        context.settingsStore.edit { it[Keys.TRASH_RETENTION_DAYS] = days.coerceIn(1, 365) }
    }
}
