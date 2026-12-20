package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.LocalSecretCipher
import com.example.common.SyncConfig
import com.example.common.SyncProviderType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.syncDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_sync_config_g2")

class SyncConfigRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val SYNC_CONFIG_JSON = stringPreferencesKey("sync_config_json")
    }

    val config: Flow<SyncConfig> = context.syncDataStore.data.map { prefs ->
        prefs[Keys.SYNC_CONFIG_JSON]?.let {
            runCatching { json.decodeFromString<SyncConfig>(it) }.getOrNull()
        } ?: SyncConfig()
    }

    suspend fun update(transform: (SyncConfig) -> SyncConfig) {
        context.syncDataStore.edit { prefs ->
            val current = prefs[Keys.SYNC_CONFIG_JSON]?.let {
                runCatching { json.decodeFromString<SyncConfig>(it) }.getOrNull()
            } ?: SyncConfig()
            prefs[Keys.SYNC_CONFIG_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun saveWebDavCredentials(url: String, username: String, plainPassword: String) {
        update {
            it.copy(
                providerType = SyncProviderType.WEBDAV,
                webdavUrl = url.trim().trimEnd('/'),
                webdavUsername = username.trim(),
                encryptedWebdavPassword = if (plainPassword.isEmpty()) it.encryptedWebdavPassword else LocalSecretCipher.encrypt(plainPassword)
            )
        }
    }

    suspend fun savePersonalServerToken(serverUrl: String, plainToken: String) {
        update {
            it.copy(
                providerType = SyncProviderType.PERSONAL_SERVER,
                personalServerUrl = serverUrl.trim().trimEnd('/'),
                encryptedBearerToken = LocalSecretCipher.encrypt(plainToken)
            )
        }
    }
}
