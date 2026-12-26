package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.LocalSecretCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_password_vault")

@Serializable
data class SavedCredential(
    val id: String = UUID.randomUUID().toString(),
    val host: String,
    val username: String,
    val encryptedPassword: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun decryptedPassword(): String = LocalSecretCipher.decrypt(encryptedPassword)
}

class PasswordVaultRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val CREDENTIALS_JSON = stringPreferencesKey("credentials_json")
    }

    val credentials: Flow<List<SavedCredential>> = context.vaultDataStore.data.map { prefs ->
        decodeList(prefs[Keys.CREDENTIALS_JSON])
    }

    suspend fun saveCredential(host: String, username: String, plainPassword: String) {
        val cleanHost = host.trim().lowercase()
        val cleanUser = username.trim()
        if (cleanHost.isEmpty() || plainPassword.isEmpty()) return
        val encrypted = LocalSecretCipher.encrypt(plainPassword)
        context.vaultDataStore.edit { prefs ->
            val list = decodeList(prefs[Keys.CREDENTIALS_JSON]).toMutableList()
            val idx = list.indexOfFirst { it.host == cleanHost && it.username == cleanUser }
            val entry = SavedCredential(
                id = if (idx >= 0) list[idx].id else UUID.randomUUID().toString(),
                host = cleanHost,
                username = cleanUser,
                encryptedPassword = encrypted,
                updatedAt = System.currentTimeMillis()
            )
            if (idx >= 0) list[idx] = entry else list.add(0, entry)
            prefs[Keys.CREDENTIALS_JSON] = json.encodeToString(list)
        }
    }

    suspend fun deleteCredential(id: String) {
        context.vaultDataStore.edit { prefs ->
            val next = decodeList(prefs[Keys.CREDENTIALS_JSON]).filterNot { it.id == id }
            prefs[Keys.CREDENTIALS_JSON] = json.encodeToString(next)
        }
    }

    suspend fun clearAll() {
        context.vaultDataStore.edit { it.clear() }
    }

    private fun decodeList(raw: String?): List<SavedCredential> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SavedCredential>>(raw) }.getOrDefault(emptyList())
    }
}
