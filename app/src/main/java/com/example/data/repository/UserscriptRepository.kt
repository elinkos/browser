package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.UserScript
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.userscriptDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_userscripts")

class UserscriptRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val SCRIPTS_JSON = stringPreferencesKey("scripts_json")
    }

    val scripts: Flow<List<UserScript>> = context.userscriptDataStore.data.map { prefs ->
        val raw = prefs[Keys.SCRIPTS_JSON]
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<UserScript>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun upsertScript(
        spaceId: String,
        name: String,
        matchPattern: String,
        runAt: UserScript.RunAt,
        code: String,
        existingId: String? = null
    ) {
        if (name.isBlank() || matchPattern.isBlank() || code.isBlank()) return
        context.userscriptDataStore.edit { prefs ->
            val current = decode(prefs[Keys.SCRIPTS_JSON]).toMutableList()
            val id = existingId ?: UUID.randomUUID().toString()
            val existing = current.find { it.id == id }
            val updated = UserScript(
                id = id,
                spaceId = spaceId,
                name = name.trim(),
                matchPattern = matchPattern.trim(),
                runAt = runAt,
                enabled = existing?.enabled ?: true,
                code = code,
                updatedAt = System.currentTimeMillis()
            )
            val idx = current.indexOfFirst { it.id == id }
            if (idx >= 0) current[idx] = updated else current.add(updated)
            prefs[Keys.SCRIPTS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun toggleScript(scriptId: String, enabled: Boolean) {
        context.userscriptDataStore.edit { prefs ->
            val updated = decode(prefs[Keys.SCRIPTS_JSON]).map {
                if (it.id == scriptId) it.copy(enabled = enabled) else it
            }
            prefs[Keys.SCRIPTS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun deleteScript(scriptId: String) {
        context.userscriptDataStore.edit { prefs ->
            val updated = decode(prefs[Keys.SCRIPTS_JSON]).filterNot { it.id == scriptId }
            prefs[Keys.SCRIPTS_JSON] = json.encodeToString(updated)
        }
    }

    private fun decode(raw: String?): List<UserScript> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<UserScript>>(raw) }.getOrDefault(emptyList())
    }
}
