package app.anots.android.session

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("anots")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class UiPrefs(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Long = 0xFF4F7CFF,
    val autoLockSeconds: Int = 300,
    val secureScreen: Boolean = true,
    val trashRetentionDays: Int = 30,
)

/**
 * Preferences (DataStore). Non-sensitive settings are stored as is; the session token is stored only
 * sealed by the Android Keystore; the vault envelope cache is server ciphertext. No password is stored.
 */
class Prefs(private val context: Context) {
    private val ds get() = context.dataStore

    object K {
        val token = stringPreferencesKey("session_token_sealed")
        val accountId = stringPreferencesKey("account_id")
        val deviceId = stringPreferencesKey("device_id")
        val username = stringPreferencesKey("username")
        val envelope = stringPreferencesKey("vault_envelope_cache")
        val bioVmk = stringPreferencesKey("bio_vmk")
        val bioIv = stringPreferencesKey("bio_iv")
        val theme = stringPreferencesKey("theme")
        val accent = longPreferencesKey("accent")
        val autoLock = intPreferencesKey("auto_lock_s")
        val secureScreen = booleanPreferencesKey("secure_screen")
        val retention = intPreferencesKey("trash_retention_days")
        val lastSync = longPreferencesKey("last_sync_at")
        val sessionInvalid = booleanPreferencesKey("session_invalid")
        val deviceName = stringPreferencesKey("device_name")
    }

    val ui: Flow<UiPrefs> = ds.data.map { p ->
        UiPrefs(
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            accent = p[K.accent] ?: 0xFF4F7CFF,
            autoLockSeconds = p[K.autoLock] ?: 300,
            secureScreen = p[K.secureScreen] ?: true,
            trashRetentionDays = p[K.retention] ?: 30,
        )
    }

    val data: Flow<Preferences> = ds.data

    suspend fun snapshot(): Preferences = ds.data.first()

    suspend fun <T> set(key: Preferences.Key<T>, value: T?) {
        ds.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    suspend fun clearSession() {
        ds.edit {
            for (k in listOf(K.token, K.accountId, K.deviceId, K.username, K.envelope, K.bioVmk, K.bioIv, K.lastSync, K.sessionInvalid)) it.remove(k)
        }
    }
}
