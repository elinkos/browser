package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.PermissionState
import com.example.common.SitePermissionEntry
import com.example.common.SitePermissionType
import com.example.common.SiteSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.siteSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_site_settings")
private val Context.sitePermissionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_site_permissions")

class SiteConfigRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val SITE_SETTINGS = stringPreferencesKey("site_settings_map")
        val SITE_PERMISSIONS = stringPreferencesKey("site_permissions_list")
    }

    val siteSettingsMap: Flow<Map<String, SiteSettings>> = context.siteSettingsDataStore.data.map { prefs ->
        prefs[Keys.SITE_SETTINGS]?.let {
            runCatching { json.decodeFromString<Map<String, SiteSettings>>(it) }.getOrDefault(emptyMap())
        } ?: emptyMap()
    }

    val sitePermissions: Flow<List<SitePermissionEntry>> = context.sitePermissionsDataStore.data.map { prefs ->
        prefs[Keys.SITE_PERMISSIONS]?.let {
            runCatching { json.decodeFromString<List<SitePermissionEntry>>(it) }.getOrDefault(emptyList())
        } ?: emptyList()
    }

    suspend fun updateSiteSettings(host: String, transform: (SiteSettings) -> SiteSettings) {
        if (host.isBlank()) return
        val normalized = host.lowercase()
        context.siteSettingsDataStore.edit { prefs ->
            val map = prefs[Keys.SITE_SETTINGS]?.let {
                runCatching { json.decodeFromString<Map<String, SiteSettings>>(it) }.getOrDefault(emptyMap())
            }.orEmpty().toMutableMap()
            val current = map[normalized] ?: SiteSettings(host = normalized)
            map[normalized] = transform(current)
            prefs[Keys.SITE_SETTINGS] = json.encodeToString(map)
        }
    }

    suspend fun resetSiteSettings(host: String) {
        val normalized = host.lowercase()
        context.siteSettingsDataStore.edit { prefs ->
            val map = prefs[Keys.SITE_SETTINGS]?.let {
                runCatching { json.decodeFromString<Map<String, SiteSettings>>(it) }.getOrDefault(emptyMap())
            }.orEmpty().toMutableMap()
            map.remove(normalized)
            prefs[Keys.SITE_SETTINGS] = json.encodeToString(map)
        }
    }

    suspend fun setPermission(spaceId: String, host: String, type: SitePermissionType, state: PermissionState) {
        if (host.isBlank()) return
        val normalized = host.lowercase()
        context.sitePermissionsDataStore.edit { prefs ->
            val list = prefs[Keys.SITE_PERMISSIONS]?.let {
                runCatching { json.decodeFromString<List<SitePermissionEntry>>(it) }.getOrDefault(emptyList())
            }.orEmpty().toMutableList()
            val idx = list.indexOfFirst { it.spaceId == spaceId && it.host == normalized }
            val current = if (idx >= 0) list[idx] else SitePermissionEntry(host = normalized, spaceId = spaceId)
            val updated = when (type) {
                SitePermissionType.LOCATION -> current.copy(location = state)
                SitePermissionType.CAMERA -> current.copy(camera = state)
                SitePermissionType.MICROPHONE -> current.copy(microphone = state)
                SitePermissionType.NOTIFICATIONS -> current.copy(notifications = state)
            }
            if (idx >= 0) list[idx] = updated else list.add(updated)
            prefs[Keys.SITE_PERMISSIONS] = json.encodeToString(list)
        }
    }

    suspend fun clearAllPermissions() {
        context.sitePermissionsDataStore.edit { it.clear() }
    }
}
