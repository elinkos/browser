package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.AdBlockSettings
import com.example.common.AdBlockSubscription
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val Context.adblockDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_adblock")

class AdBlockRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val SETTINGS_JSON = stringPreferencesKey("adblock_settings_json")
    }

    val rulesDir: File
        get() = File(context.filesDir, "adblock_rules").apply { mkdirs() }

    val settings: Flow<AdBlockSettings> = context.adblockDataStore.data.map { prefs ->
        val raw = prefs[Keys.SETTINGS_JSON]
        if (raw.isNullOrBlank()) AdBlockSettings()
        else runCatching { json.decodeFromString<AdBlockSettings>(raw) }.getOrDefault(AdBlockSettings())
    }

    suspend fun update(transform: (AdBlockSettings) -> AdBlockSettings) {
        context.adblockDataStore.edit { prefs ->
            val current = prefs[Keys.SETTINGS_JSON]?.let {
                runCatching { json.decodeFromString<AdBlockSettings>(it) }.getOrNull()
            } ?: AdBlockSettings()
            prefs[Keys.SETTINGS_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun addCustomSubscription(name: String, rawUrl: String): Boolean {
        val url = normalizeGithubRawUrl(rawUrl.trim())
        if (!url.startsWith("https://")) return false
        var added = false
        update { current ->
            val customCount = current.subscriptions.count { !it.builtIn }
            if (customCount >= 12 || current.subscriptions.any { it.url == url }) return@update current
            added = true
            val sub = AdBlockSubscription(
                id = "sub-${UUID.randomUUID().toString().take(8)}",
                name = name.trim().ifEmpty { url.substringAfterLast('/').ifEmpty { "Custom List" } },
                url = url,
                enabled = true,
                builtIn = false
            )
            current.copy(subscriptions = current.subscriptions + sub)
        }
        return added
    }

    suspend fun recordBlockedHit() {
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        update { current ->
            val mutableDays = current.dailyBlocked.toMutableMap()
            mutableDays[dayKey] = (mutableDays[dayKey] ?: 0L) + 1L
            // Keep latest 8 days
            val trimmed = mutableDays.entries
                .sortedByDescending { it.key }
                .take(8)
                .associate { it.key to it.value }
            current.copy(
                totalBlocked = current.totalBlocked + 1L,
                dailyBlocked = trimmed
            )
        }
    }

    fun ruleFileFor(subscriptionId: String): File = File(rulesDir, "$subscriptionId.txt")

    companion object {
        fun normalizeGithubRawUrl(url: String): String {
            // Convert https://github.com/user/repo/blob/branch/path -> https://raw.githubusercontent.com/user/repo/branch/path
            val regex = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$")
            val match = regex.matchEntire(url) ?: return url
            val (user, repo, rest) = match.destructured
            return "https://raw.githubusercontent.com/$user/$repo/$rest"
        }
    }
}
