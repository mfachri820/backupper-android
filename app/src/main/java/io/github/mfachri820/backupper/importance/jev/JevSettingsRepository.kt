package io.github.mfachri820.backupper.importance.jev

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.jevStore: DataStore<Preferences> by preferencesDataStore(name = "jev")

data class JevSettings(
    /** Opt-in (brief 6.4). */
    val enabled: Boolean = false,
    val hasKey: Boolean = false,
    val baseUrl: String = JevClient.DEFAULT_BASE_URL,
    val model: String = JevClient.DEFAULT_MODEL,
    /** Off by default: only the extension and computed features are sent. */
    val sendFileNames: Boolean = false,
    val onlyWhileCharging: Boolean = false,
    val onlyOnWifi: Boolean = true,
    /** Ask Jev when the rules' confidence is below this. */
    val askBelowConfidence: Float = 0.6f,
    val thresholds: JevProtocol.Thresholds = JevProtocol.Thresholds(),
    val weeklyReminder: Boolean = false,
)

/** Jev configuration. The API key is stored only as Keystore-encrypted ciphertext. */
@Singleton
class JevSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secrets: SecretStore,
) {
    private object Keys {
        val ENABLED = booleanPreferencesKey("enabled")
        val KEY_ENC = stringPreferencesKey("api_key_enc")
        val BASE_URL = stringPreferencesKey("base_url")
        val MODEL = stringPreferencesKey("model")
        val SEND_NAMES = booleanPreferencesKey("send_file_names")
        val CHARGING = booleanPreferencesKey("only_charging")
        val WIFI = booleanPreferencesKey("only_wifi")
        val ASK_BELOW = floatPreferencesKey("ask_below_confidence")
        val T_JUNK_SAFE = floatPreferencesKey("t_junk_safe")
        val T_JUNK_IMP = floatPreferencesKey("t_junk_importance")
        val T_JUNK_CONF = floatPreferencesKey("t_junk_confidence")
        val T_KEEP_IMP = floatPreferencesKey("t_keep_importance")
        val T_KEEP_SAFE = floatPreferencesKey("t_keep_safe")
        val REMINDER = booleanPreferencesKey("weekly_reminder")
    }

    val settings: Flow<JevSettings> = context.jevStore.data.map { p ->
        val d = JevProtocol.Thresholds()
        JevSettings(
            enabled = p[Keys.ENABLED] ?: false,
            hasKey = p[Keys.KEY_ENC] != null,
            baseUrl = p[Keys.BASE_URL] ?: JevClient.DEFAULT_BASE_URL,
            model = p[Keys.MODEL] ?: JevClient.DEFAULT_MODEL,
            sendFileNames = p[Keys.SEND_NAMES] ?: false,
            onlyWhileCharging = p[Keys.CHARGING] ?: false,
            onlyOnWifi = p[Keys.WIFI] ?: true,
            askBelowConfidence = p[Keys.ASK_BELOW] ?: 0.6f,
            thresholds = JevProtocol.Thresholds(
                junkSafeToDelete = p[Keys.T_JUNK_SAFE] ?: d.junkSafeToDelete,
                junkMaxImportance = p[Keys.T_JUNK_IMP] ?: d.junkMaxImportance,
                junkMinConfidence = p[Keys.T_JUNK_CONF] ?: d.junkMinConfidence,
                keepMinImportance = p[Keys.T_KEEP_IMP] ?: d.keepMinImportance,
                keepMaxSafeToDelete = p[Keys.T_KEEP_SAFE] ?: d.keepMaxSafeToDelete,
            ),
            weeklyReminder = p[Keys.REMINDER] ?: false,
        )
    }

    suspend fun current(): JevSettings = settings.first()

    /** Decrypted key, or null. Only for building the Authorization header. */
    suspend fun apiKey(): String? = context.jevStore.data.first()[Keys.KEY_ENC]?.let(secrets::decrypt)

    suspend fun setApiKey(key: String?) = context.jevStore.edit {
        val k = key?.trim().orEmpty()
        if (k.isEmpty()) it.remove(Keys.KEY_ENC) else it[Keys.KEY_ENC] = secrets.encrypt(k)
    }

    suspend fun setEnabled(v: Boolean) = context.jevStore.edit { it[Keys.ENABLED] = v }
    suspend fun setBaseUrl(v: String) = context.jevStore.edit { it[Keys.BASE_URL] = v.trim().ifEmpty { JevClient.DEFAULT_BASE_URL } }
    suspend fun setModel(v: String) = context.jevStore.edit { it[Keys.MODEL] = v.trim().ifEmpty { JevClient.DEFAULT_MODEL } }
    suspend fun setSendFileNames(v: Boolean) = context.jevStore.edit { it[Keys.SEND_NAMES] = v }
    suspend fun setOnlyWhileCharging(v: Boolean) = context.jevStore.edit { it[Keys.CHARGING] = v }
    suspend fun setOnlyOnWifi(v: Boolean) = context.jevStore.edit { it[Keys.WIFI] = v }
    suspend fun setWeeklyReminder(v: Boolean) = context.jevStore.edit { it[Keys.REMINDER] = v }
    suspend fun setThresholds(t: JevProtocol.Thresholds) = context.jevStore.edit {
        it[Keys.T_JUNK_SAFE] = t.junkSafeToDelete.coerceIn(0f, 1f)
        it[Keys.T_JUNK_IMP] = t.junkMaxImportance.coerceIn(0f, 1f)
        it[Keys.T_JUNK_CONF] = t.junkMinConfidence.coerceIn(0f, 1f)
        it[Keys.T_KEEP_IMP] = t.keepMinImportance.coerceIn(0f, 1f)
        it[Keys.T_KEEP_SAFE] = t.keepMaxSafeToDelete.coerceIn(0f, 1f)
    }
}
