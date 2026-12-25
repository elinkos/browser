package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.SpaceData
import com.example.core.web.SpaceFingerprint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.UUID

private val Context.spacesDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_spaces")

data class SpacesState(
    val spaces: List<SpaceData> = emptyList(),
    val activeSpaceId: String = SpaceData.DEFAULT_SPACE_ID
) {
    val activeSpace: SpaceData?
        get() = spaces.find { it.id == activeSpaceId }
}

class SpaceRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    private object Keys {
        val SPACES_JSON = stringPreferencesKey("spaces_json")
        val ACTIVE_SPACE_ID = stringPreferencesKey("active_space_id")
    }

    val state: Flow<SpacesState> = context.spacesDataStore.data.map { prefs ->
        val raw = prefs[Keys.SPACES_JSON]
        val list = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<SpaceData>>(raw) }.getOrDefault(emptyList())
        }
        val active = prefs[Keys.ACTIVE_SPACE_ID] ?: SpaceData.DEFAULT_SPACE_ID
        val validActive = if (active == SpaceData.DEFAULT_SPACE_ID || list.any { it.id == active }) {
            active
        } else {
            SpaceData.DEFAULT_SPACE_ID
        }
        SpacesState(spaces = list, activeSpaceId = validActive)
    }

    suspend fun setActiveSpace(spaceId: String) {
        context.spacesDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SPACE_ID] = spaceId
        }
    }

    suspend fun createSpace(name: String, plainPin: String = ""): SpaceData? {
        var created: SpaceData? = null
        context.spacesDataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.SPACES_JSON]).toMutableList()
            if (current.size >= SpaceData.MAX_SPACES) return@edit
            val usedNames = current.map { it.name }.toSet()
            val cleanName = name.trim().ifEmpty { pickRandomSpaceName(usedNames) }
            val usedSeeds = current.map { it.seedHex }.toSet()
            val seedHex = SpaceFingerprint.pickSeedExcluding(usedSeeds, random)
            val id = UUID.randomUUID().toString().take(8)
            val pinHash = if (plainPin.trim().isNotEmpty()) hashPin(id, plainPin.trim()) else ""
            val space = SpaceData(
                id = id,
                name = cleanName,
                seedHex = seedHex,
                profileName = "space-$id",
                createdAt = System.currentTimeMillis(),
                pinHash = pinHash
            )
            current.add(space)
            prefs[Keys.SPACES_JSON] = json.encodeToString(current)
            prefs[Keys.ACTIVE_SPACE_ID] = space.id
            created = space
        }
        return created
    }

    fun verifyPin(space: SpaceData, plainPin: String): Boolean {
        if (!space.hasLock) return true
        return hashPin(space.id, plainPin.trim()) == space.pinHash
    }

    private fun hashPin(spaceId: String, plainPin: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val bytes = md.digest("$spaceId:$plainPin".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun pickRandomSpaceName(usedNames: Set<String>): String {
        val presets = listOf("静思", "松风", "清岚", "墨池", "星野", "竹窗", "云渡", "青屿", "听雨", "观澜", "素心", "栖霞")
        val available = presets.filterNot { it in usedNames }
        if (available.isNotEmpty()) return available[random.nextInt(available.size)]
        return "空间 ${usedNames.size + 1}"
    }

    suspend fun renameSpace(spaceId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || spaceId == SpaceData.DEFAULT_SPACE_ID) return
        context.spacesDataStore.edit { prefs ->
            val updated = decodeList(prefs[Keys.SPACES_JSON]).map {
                if (it.id == spaceId) it.copy(name = clean) else it
            }
            prefs[Keys.SPACES_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun updateSpaceConfig(
        spaceId: String,
        proxyUrl: String,
        searchEngineIdOverride: String?,
        blockWebRtc: Boolean,
        newPin: String? = null,
        clearPin: Boolean = false
    ) {
        if (spaceId == SpaceData.DEFAULT_SPACE_ID) return
        context.spacesDataStore.edit { prefs ->
            val updated = decodeList(prefs[Keys.SPACES_JSON]).map {
                if (it.id == spaceId) {
                    val nextPinHash = when {
                        clearPin -> ""
                        !newPin.isNullOrBlank() -> hashPin(spaceId, newPin.trim())
                        else -> it.pinHash
                    }
                    it.copy(
                        proxyUrl = proxyUrl.trim(),
                        searchEngineIdOverride = searchEngineIdOverride?.ifBlank { null },
                        blockWebRtc = blockWebRtc,
                        pinHash = nextPinHash
                    )
                } else it
            }
            prefs[Keys.SPACES_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun deleteSpace(spaceId: String) {
        if (spaceId == SpaceData.DEFAULT_SPACE_ID) return
        context.spacesDataStore.edit { prefs ->
            val updated = decodeList(prefs[Keys.SPACES_JSON]).filterNot { it.id == spaceId }
            prefs[Keys.SPACES_JSON] = json.encodeToString(updated)
            if (prefs[Keys.ACTIVE_SPACE_ID] == spaceId) {
                prefs[Keys.ACTIVE_SPACE_ID] = SpaceData.DEFAULT_SPACE_ID
            }
        }
    }

    private fun decodeList(raw: String?): List<SpaceData> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SpaceData>>(raw) }.getOrDefault(emptyList())
    }
}
