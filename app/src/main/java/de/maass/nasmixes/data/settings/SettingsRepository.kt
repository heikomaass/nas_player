package de.maass.nasmixes.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class SmbSettings(
    val host: String = "",
    val share: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    /** Only SMB 3.x with encryption – refuse plaintext connections. */
    val requireEncryption: Boolean = true,
) {
    val isConfigured get() = host.isNotBlank() && share.isNotBlank()
}

data class MixSettings(
    val selectedGenres: Set<String> = emptySet(),
    /** Genres that get no mix of their own; their tracks still go into "Dein Mix". */
    val noOwnMix: Set<String> = emptySet(),
    val refreshIntervalHours: Int = 24,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val combinedMix: Boolean = true,
    /** Number of genre mixes per refresh; distributed by how much music each genre has. */
    val mixCount: Int = 8,
)

data class LibraryStatus(
    val lastScanAt: Long = 0,
    val lastRefreshAt: Long = 0,
    val lastError: String? = null,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object K {
        val HOST = stringPreferencesKey("smb_host")
        val SHARE = stringPreferencesKey("smb_share")
        val PATH = stringPreferencesKey("smb_path")
        val USER = stringPreferencesKey("smb_user")
        val PASS = stringPreferencesKey("smb_pass_enc")
        val DOMAIN = stringPreferencesKey("smb_domain")
        val REQUIRE_ENC = booleanPreferencesKey("smb_require_encryption")
        val GENRES = stringSetPreferencesKey("genres")
        val NO_OWN_MIX = stringSetPreferencesKey("no_own_mix")
        val INTERVAL = intPreferencesKey("refresh_hours")
        val WIFI = booleanPreferencesKey("wifi_only")
        val CHARGING = booleanPreferencesKey("charging_only")
        val COMBINED = booleanPreferencesKey("combined_mix")
        val MIX_COUNT = intPreferencesKey("mix_count")
        val LAST_SCAN = longPreferencesKey("last_scan")
        val LAST_REFRESH = longPreferencesKey("last_refresh")
        val LAST_ERROR = stringPreferencesKey("last_error")
    }

    private val data = context.dataStore.data

    /** SMB settings without the decrypted password (safe for the UI). */
    val smb: Flow<SmbSettings> = data.map { it.toSmb(decrypt = false) }

    val mix: Flow<MixSettings> = data.map {
        MixSettings(
            selectedGenres = it[K.GENRES] ?: emptySet(),
            noOwnMix = it[K.NO_OWN_MIX] ?: emptySet(),
            refreshIntervalHours = it[K.INTERVAL] ?: 24,
            wifiOnly = it[K.WIFI] ?: true,
            chargingOnly = it[K.CHARGING] ?: false,
            combinedMix = it[K.COMBINED] ?: true,
            mixCount = it[K.MIX_COUNT] ?: 8,
        )
    }

    val status: Flow<LibraryStatus> = data.map {
        LibraryStatus(it[K.LAST_SCAN] ?: 0, it[K.LAST_REFRESH] ?: 0, it[K.LAST_ERROR])
    }

    val hasPassword: Flow<Boolean> = data.map { !it[K.PASS].isNullOrEmpty() }

    /** Full credentials including the decrypted password – only for the SMB client. */
    suspend fun smbWithPassword(): SmbSettings = withContext(Dispatchers.IO) {
        data.first().toSmb(decrypt = true)
    }

    private fun Preferences.toSmb(decrypt: Boolean) = SmbSettings(
        host = this[K.HOST].orEmpty(),
        share = this[K.SHARE].orEmpty(),
        basePath = this[K.PATH].orEmpty(),
        username = this[K.USER].orEmpty(),
        password = if (decrypt) CredentialCipher.decrypt(this[K.PASS].orEmpty()) else "",
        domain = this[K.DOMAIN].orEmpty(),
        requireEncryption = this[K.REQUIRE_ENC] ?: true,
    )

    /** [password] == null keeps the stored password. */
    suspend fun saveSmb(s: SmbSettings, password: String?) = withContext(Dispatchers.IO) {
        val enc = password?.let(CredentialCipher::encrypt)
        context.dataStore.edit {
            it[K.HOST] = s.host.trim()
            it[K.SHARE] = s.share.trim().trim('/', '\\')
            it[K.PATH] = s.basePath.trim().trim('/', '\\')
            it[K.USER] = s.username.trim()
            it[K.DOMAIN] = s.domain.trim()
            it[K.REQUIRE_ENC] = s.requireEncryption
            if (enc != null) it[K.PASS] = enc
        }
    }

    suspend fun setSelectedGenres(genres: Set<String>) = context.dataStore.edit { it[K.GENRES] = genres }

    suspend fun setOwnMix(genre: String, enabled: Boolean) = context.dataStore.edit {
        val current = it[K.NO_OWN_MIX] ?: emptySet()
        it[K.NO_OWN_MIX] = if (enabled) current - genre else current + genre
    }

    suspend fun saveMixSettings(m: MixSettings) = context.dataStore.edit {
        it[K.INTERVAL] = m.refreshIntervalHours
        it[K.WIFI] = m.wifiOnly
        it[K.CHARGING] = m.chargingOnly
        it[K.COMBINED] = m.combinedMix
        it[K.MIX_COUNT] = m.mixCount
    }

    suspend fun markScanned() = context.dataStore.edit {
        it[K.LAST_SCAN] = System.currentTimeMillis(); it.remove(K.LAST_ERROR)
    }

    suspend fun markRefreshed() = context.dataStore.edit {
        it[K.LAST_REFRESH] = System.currentTimeMillis(); it.remove(K.LAST_ERROR)
    }

    suspend fun setError(message: String?) = context.dataStore.edit {
        if (message == null) it.remove(K.LAST_ERROR) else it[K.LAST_ERROR] = message
    }
}
