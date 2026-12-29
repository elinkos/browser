package com.example.services.sync

import android.os.Build
import com.example.common.LocalSecretCipher
import com.example.common.SyncConfig
import com.example.common.SyncProviderType
import com.example.data.repository.BookmarkRepository
import com.example.data.repository.BookmarkTagsRepository
import com.example.data.repository.HistoryRepository
import com.example.data.repository.SyncConfigRepository
import com.example.data.room.BookmarkEntity
import com.example.common.XbelBookmarksCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
data class BookmarkSnapshotV2(
    val version: Int = 2,
    val commitId: String,
    val parentCommitId: String,
    val deviceId: String,
    val updatedAt: Long,
    val items: List<SyncedBookmarkItem>
)

@Serializable
data class SyncedBookmarkItem(
    val id: String,
    val parentId: String,
    val isFolder: Boolean,
    val title: String,
    val url: String,
    val scope: String,
    val position: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
data class WellKnownCsci(
    val product: String = "",
    val protocolVersion: Int = 1,
    val capabilities: Map<String, Int> = emptyMap()
)

@Serializable
data class PairingExchangeReq(
    val code: String,
    val deviceId: String,
    val deviceName: String,
    val deviceKind: String = "phone"
)

@Serializable
data class PairingExchangeResp(
    val token: String = "",
    val credentialId: String = "",
    val instanceId: String = ""
)

class SyncCoordinator(
    private val syncConfigRepo: SyncConfigRepository,
    private val bookmarkRepo: BookmarkRepository,
    private val historyRepo: HistoryRepository,
    private val bookmarkTagsRepo: BookmarkTagsRepository
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val client = com.example.common.SharedHttpClient.base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun testWebDav(url: String, username: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().trimEnd('/')
        if (cleanUrl.isBlank()) return@withContext Result.failure(IllegalArgumentException("WebDAV 地址不能为空"))
        runCatching {
            val req = Request.Builder()
                .url("$cleanUrl/")
                .method("OPTIONS", null)
                .apply {
                    if (username.isNotBlank()) {
                        header("Authorization", Credentials.basic(username, password))
                    }
                }
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code in 200..299 || resp.code == 405) {
                    "连接成功 (HTTP ${resp.code})"
                } else {
                    error("HTTP ${resp.code}")
                }
            }
        }
    }

    suspend fun pairPersonalServer(serverUrl: String, pairingCode: String, deviceId: String): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = serverUrl.trim().trimEnd('/')
        if (baseUrl.isBlank() || pairingCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("地址与配对码不能为空"))
        }
        runCatching {
            val wkReq = Request.Builder().url("$baseUrl/.well-known/csci").get().build()
            client.newCall(wkReq).execute().use { resp ->
                if (!resp.isSuccessful) error("服务端发现失败: HTTP ${resp.code}")
                val wk = json.decodeFromString<WellKnownCsci>(resp.body?.string().orEmpty())
                if (wk.product != "csci-personal-server") error("非兼容的 Personal Server")
            }

            val payload = json.encodeToString(
                PairingExchangeReq(
                    code = pairingCode.trim(),
                    deviceId = deviceId,
                    deviceName = Build.MODEL ?: "Android"
                )
            )
            val pairReq = Request.Builder()
                .url("$baseUrl/v1/pairing/exchange")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(pairReq).execute().use { resp ->
                if (!resp.isSuccessful) error("配对失败: HTTP ${resp.code}")
                val parsed = json.decodeFromString<PairingExchangeResp>(resp.body?.string().orEmpty())
                if (parsed.token.isBlank()) error("服务端未返回有效凭证")
                syncConfigRepo.savePersonalServerToken(baseUrl, parsed.token)
                "配对成功 (${parsed.instanceId.ifBlank { baseUrl }})"
            }
        }
    }

    suspend fun syncNow(config: SyncConfig, deviceId: String): Result<String> = withContext(Dispatchers.IO) {
        when (config.providerType) {
            SyncProviderType.NONE -> Result.failure(IllegalStateException("未选择同步服务"))
            SyncProviderType.WEBDAV -> {
                if (config.webdavFormat == "xbel") syncWebDavXbel(config)
                else syncWebDavBookmarks(config, deviceId)
            }
            SyncProviderType.PERSONAL_SERVER -> syncPersonalServer(config, deviceId)
        }
    }

    private suspend fun syncWebDavBookmarks(config: SyncConfig, deviceId: String): Result<String> = runCatching {
        val baseUrl = config.webdavUrl.trimEnd('/')
        if (baseUrl.isBlank()) error("WebDAV 地址未配置")
        val password = LocalSecretCipher.decrypt(config.encryptedWebdavPassword)
        val auth = if (config.webdavUsername.isNotBlank()) Credentials.basic(config.webdavUsername, password) else null

        // Ensure remote directory chain csci/g3/bookmarks exists
        listOf("csci", "csci/g3", "csci/g3/bookmarks").forEach { dir ->
            val mkcol = Request.Builder().url("$baseUrl/$dir").method("MKCOL", null)
                .apply { if (auth != null) header("Authorization", auth) }
                .build()
            runCatching { client.newCall(mkcol).execute().close() }
        }

        val snapshotUrl = "$baseUrl/csci/g3/bookmarks/snapshot.json"
        var remoteETag: String? = null
        var remoteSnapshot: BookmarkSnapshotV2? = null

        val getReq = Request.Builder().url(snapshotUrl).get()
            .apply { if (auth != null) header("Authorization", auth) }
            .build()
        client.newCall(getReq).execute().use { resp ->
            if (resp.isSuccessful) {
                remoteETag = resp.header("ETag")
                val body = resp.body?.string().orEmpty()
                if (body.isNotBlank()) {
                    remoteSnapshot = runCatching { json.decodeFromString<BookmarkSnapshotV2>(body) }.getOrNull()
                }
            }
        }

        val merged = mergeSnapshots(bookmarkRepo.getAllIncludingTombstones(), remoteSnapshot)
        val newCommitId = UUID.randomUUID().toString().take(12)
        val nextSnapshot = BookmarkSnapshotV2(
            version = 2,
            commitId = newCommitId,
            parentCommitId = remoteSnapshot?.commitId.orEmpty(),
            deviceId = deviceId,
            updatedAt = System.currentTimeMillis(),
            items = merged.map {
                SyncedBookmarkItem(
                    id = it.id,
                    parentId = it.parentId,
                    isFolder = it.isFolder,
                    title = it.title,
                    url = it.url,
                    scope = it.scope,
                    position = it.position,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                    deletedAt = it.deletedAt
                )
            }
        )

        val putReq = Request.Builder()
            .url(snapshotUrl)
            .put(json.encodeToString(nextSnapshot).toRequestBody("application/json".toMediaType()))
            .apply {
                if (auth != null) header("Authorization", auth)
                if (!remoteETag.isNullOrBlank()) header("If-Match", remoteETag!!)
            }
            .build()

        client.newCall(putReq).execute().use { resp ->
            if (!resp.isSuccessful) error("WebDAV 写入冲突或失败: HTTP ${resp.code}")
        }

        bookmarkRepo.replaceAllFromSync(merged)
        syncConfigRepo.update {
            it.copy(
                lastBookmarkCommitId = newCommitId,
                lastSyncTimeMs = System.currentTimeMillis(),
                hasPendingChanges = false
            )
        }
        "WebDAV 同步完成 (${merged.count { it.deletedAt == null }} 条书签)"
    }

    /**
     * Floccus-compatible WebDAV XBEL sync (`bookmarks.xbel`).
     * Allows direct two-way bookmark sync with Chrome / Edge / Firefox via Floccus!
     */
    private suspend fun syncWebDavXbel(config: SyncConfig): Result<String> = runCatching {
        val baseUrl = config.webdavUrl.trimEnd('/')
        if (baseUrl.isBlank()) error("WebDAV 地址未配置")
        val password = LocalSecretCipher.decrypt(config.encryptedWebdavPassword)
        val auth = if (config.webdavUsername.isNotBlank()) Credentials.basic(config.webdavUsername, password) else null

        val xbelUrl = "$baseUrl/bookmarks.xbel"
        var remoteXml = ""
        val getReq = Request.Builder().url(xbelUrl).get()
            .apply { if (auth != null) header("Authorization", auth) }
            .build()
        client.newCall(getReq).execute().use { resp ->
            if (resp.isSuccessful) {
                remoteXml = resp.body?.string().orEmpty()
            }
        }

        val localActive = bookmarkRepo.getAllActive()
        val localUrls = localActive.filter { !it.isFolder }.map { it.url.trim().lowercase() }.toSet()
        val decodedRemote = if (remoteXml.isNotBlank()) {
            XbelBookmarksCodec.decode(remoteXml, existingUrls = localUrls)
        } else {
            XbelBookmarksCodec.DecodedXbel(emptyList(), emptyMap())
        }
        if (decodedRemote.bookmarks.isNotEmpty()) {
            bookmarkRepo.replaceAllFromSync(decodedRemote.bookmarks)
        }
        if (decodedRemote.tagsById.isNotEmpty()) {
            bookmarkTagsRepo.mergeTags(decodedRemote.tagsById)
        }

        val mergedAll = bookmarkRepo.getAllActive()
        val outXml = XbelBookmarksCodec.encode(mergedAll, bookmarkTagsRepo.tagsMap.value)
        val putReq = Request.Builder()
            .url(xbelUrl)
            .put(outXml.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .apply { if (auth != null) header("Authorization", auth) }
            .build()
        client.newCall(putReq).execute().use { resp ->
            if (!resp.isSuccessful) error("WebDAV XBEL 写入失败: HTTP ${resp.code}")
        }

        syncConfigRepo.update {
            it.copy(
                lastSyncTimeMs = System.currentTimeMillis(),
                hasPendingChanges = false
            )
        }
        "XBEL (Floccus) 同步完成 (${mergedAll.count { !it.isFolder }} 条书签)"
    }

    private suspend fun syncPersonalServer(config: SyncConfig, deviceId: String): Result<String> = runCatching {
        val baseUrl = config.personalServerUrl.trimEnd('/')
        val token = LocalSecretCipher.decrypt(config.encryptedBearerToken)
        if (baseUrl.isBlank() || token.isBlank()) error("请先完成 Personal Server 配对")

        var syncedBookmarksCount = 0
        if (config.bookmarkSyncEnabled) {
            val readReq = Request.Builder()
                .url("$baseUrl/v1/sync/bookmarks/read")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            var remoteSnapshot: BookmarkSnapshotV2? = null
            client.newCall(readReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isNotBlank()) {
                        remoteSnapshot = runCatching { json.decodeFromString<BookmarkSnapshotV2>(raw) }.getOrNull()
                    }
                }
            }
            val merged = mergeSnapshots(bookmarkRepo.getAllIncludingTombstones(), remoteSnapshot)
            val commitId = UUID.randomUUID().toString().take(12)
            val snapshot = BookmarkSnapshotV2(
                version = 2,
                commitId = commitId,
                parentCommitId = remoteSnapshot?.commitId.orEmpty(),
                deviceId = deviceId,
                updatedAt = System.currentTimeMillis(),
                items = merged.map {
                    SyncedBookmarkItem(it.id, it.parentId, it.isFolder, it.title, it.url, it.scope, it.position, it.createdAt, it.updatedAt, it.deletedAt)
                }
            )
            val writeReq = Request.Builder()
                .url("$baseUrl/v1/sync/bookmarks/write")
                .header("Authorization", "Bearer $token")
                .post(json.encodeToString(snapshot).toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(writeReq).execute().use { resp ->
                if (!resp.isSuccessful) error("书签写入失败: HTTP ${resp.code}")
            }
            bookmarkRepo.replaceAllFromSync(merged)
            syncedBookmarksCount = merged.count { it.deletedAt == null }
        }

        if (config.historySyncEnabled) {
            val unsynced = historyRepo.getUnsyncedVisits(200)
            if (unsynced.isNotEmpty()) {
                @Serializable
                data class HistItem(val id: String, val url: String, val title: String, val visitedAt: Long)
                @Serializable
                data class HistExchange(val deviceId: String, val visits: List<HistItem>)
                val payload = json.encodeToString(
                    HistExchange(deviceId, unsynced.map { HistItem(it.id, it.url, it.title, it.visitedAt) })
                )
                val histReq = Request.Builder()
                    .url("$baseUrl/v1/sync/history/exchange")
                    .header("Authorization", "Bearer $token")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(histReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        historyRepo.markSynced(unsynced.map { it.id })
                    }
                }
            }
        }

        syncConfigRepo.update {
            it.copy(lastSyncTimeMs = System.currentTimeMillis(), hasPendingChanges = false)
        }
        "Personal Server 同步完成 ($syncedBookmarksCount 条书签)"
    }

    private fun mergeSnapshots(
        local: List<BookmarkEntity>,
        remote: BookmarkSnapshotV2?
    ): List<BookmarkEntity> {
        val map = LinkedHashMap<String, BookmarkEntity>()
        local.forEach { map[it.id] = it }
        remote?.items?.forEach { r ->
            val remoteEntity = BookmarkEntity(
                id = r.id,
                parentId = r.parentId,
                isFolder = r.isFolder,
                title = r.title,
                url = r.url,
                scope = r.scope,
                position = r.position,
                createdAt = r.createdAt,
                updatedAt = r.updatedAt,
                deletedAt = r.deletedAt
            )
            val existing = map[r.id]
            if (existing == null || remoteEntity.updatedAt > existing.updatedAt) {
                map[r.id] = remoteEntity
            }
        }
        return map.values.toList()
    }
}
