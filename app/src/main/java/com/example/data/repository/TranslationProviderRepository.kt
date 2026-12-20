package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.TranslationProvider
import com.example.core.web.BuiltInTranslationProviders
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.translationDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_translation")

data class TranslationSettings(
    val selectedProviderId: String = "google",
    val customProviders: List<TranslationProvider> = emptyList()
) {
    val allProviders: List<TranslationProvider>
        get() = BuiltInTranslationProviders.all + customProviders

    val activeProvider: TranslationProvider
        get() = allProviders.find { it.id == selectedProviderId } ?: BuiltInTranslationProviders.google
}

class TranslationProviderRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val SELECTED_ID = stringPreferencesKey("selected_provider_id")
        val CUSTOM_PROVIDERS = stringPreferencesKey("custom_providers")
    }

    val settings: Flow<TranslationSettings> = context.translationDataStore.data.map { prefs ->
        val custom = prefs[Keys.CUSTOM_PROVIDERS]?.let {
            runCatching { json.decodeFromString<List<TranslationProvider>>(it) }.getOrDefault(emptyList())
        } ?: emptyList()
        TranslationSettings(
            selectedProviderId = prefs[Keys.SELECTED_ID] ?: "google",
            customProviders = custom
        )
    }

    suspend fun selectProvider(providerId: String) {
        context.translationDataStore.edit { it[Keys.SELECTED_ID] = providerId }
    }

    suspend fun upsertCustomProvider(name: String, pageTemplate: String, textTemplate: String, existingId: String? = null): Boolean {
        val cleanName = name.trim()
        val page = pageTemplate.trim()
        val text = textTemplate.trim()
        if (cleanName.isEmpty()) return false
        val validPage = page.isEmpty() || (page.startsWith("https://") && page.contains("{url}"))
        val validText = text.isEmpty() || (text.startsWith("https://") && text.contains("{text}"))
        if (!validPage || !validText || (page.isEmpty() && text.isEmpty())) return false

        context.translationDataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_PROVIDERS]?.let {
                runCatching { json.decodeFromString<List<TranslationProvider>>(it) }.getOrDefault(emptyList())
            }.orEmpty().toMutableList()
            val id = existingId ?: "custom-${UUID.randomUUID().toString().take(8)}"
            val item = TranslationProvider(
                id = id,
                name = cleanName,
                pageUrlTemplate = page,
                textUrlTemplate = text,
                builtIn = false
            )
            val idx = current.indexOfFirst { it.id == id }
            if (idx >= 0) current[idx] = item else current.add(item)
            prefs[Keys.CUSTOM_PROVIDERS] = json.encodeToString(current)
            prefs[Keys.SELECTED_ID] = id
        }
        return true
    }

    suspend fun deleteCustomProvider(providerId: String) {
        context.translationDataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_PROVIDERS]?.let {
                runCatching { json.decodeFromString<List<TranslationProvider>>(it) }.getOrDefault(emptyList())
            }.orEmpty().filterNot { it.id == providerId }
            prefs[Keys.CUSTOM_PROVIDERS] = json.encodeToString(current)
            if (prefs[Keys.SELECTED_ID] == providerId) {
                prefs[Keys.SELECTED_ID] = "google"
            }
        }
    }
}
