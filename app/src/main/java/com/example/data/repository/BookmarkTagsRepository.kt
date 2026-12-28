package com.example.data.repository

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Lightweight bookmark multi-tag store (inspired by utags & karakeep).
 * Persisted as a compact atomic JSON sidecar so NO Room DB schema migration is required.
 */
class BookmarkTagsRepository(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val storeFile: File by lazy { File(context.filesDir, "csci_bookmark_tags.json") }

    private val _tagsMap = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val tagsMap: StateFlow<Map<String, List<String>>> = _tagsMap.asStateFlow()

    init {
        scope.launch {
            runCatching {
                if (storeFile.exists()) {
                    val raw = storeFile.readText(Charsets.UTF_8)
                    if (raw.isNotBlank()) {
                        _tagsMap.value = json.decodeFromString<Map<String, List<String>>>(raw)
                    }
                }
            }
        }
    }

    fun getTags(bookmarkId: String): List<String> = _tagsMap.value[bookmarkId].orEmpty()

    fun getAllUniqueTags(): List<String> {
        return _tagsMap.value.values.flatten().distinct().sorted()
    }

    fun setTags(bookmarkId: String, tags: List<String>) {
        val clean = tags.map { it.trim().removePrefix("#") }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
        _tagsMap.update { cur ->
            val next = cur.toMutableMap()
            if (clean.isEmpty()) next.remove(bookmarkId) else next[bookmarkId] = clean
            next
        }
        persist()
    }

    fun mergeTags(entries: Map<String, List<String>>) {
        if (entries.isEmpty()) return
        _tagsMap.update { cur ->
            val next = cur.toMutableMap()
            entries.forEach { (id, list) ->
                val clean = (next[id].orEmpty() + list)
                    .map { it.trim().removePrefix("#") }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .take(8)
                if (clean.isNotEmpty()) next[id] = clean
            }
            next
        }
        persist()
    }

    fun removeTagsFor(bookmarkId: String) {
        if (bookmarkId !in _tagsMap.value) return
        _tagsMap.update { it - bookmarkId }
        persist()
    }

    private fun persist() {
        val snapshot = _tagsMap.value
        scope.launch {
            synchronized(lock) {
                runCatching {
                    val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
                    tmp.writeText(json.encodeToString(snapshot), Charsets.UTF_8)
                    if (!tmp.renameTo(storeFile)) {
                        tmp.copyTo(storeFile, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }
    }
}
