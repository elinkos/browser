package com.example.services.capture

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.URLUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@Serializable
enum class DownloadTaskStatus(val labelZh: String) {
    PENDING("等待中"),
    RUNNING("下载中"),
    PAUSED("已暂停"),
    COMPLETED("已完成"),
    FAILED("失败")
}

@Serializable
data class MultiThreadDownloadTask(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val fileName: String,
    val mimeType: String = "",
    val threadCount: Int = 4,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val supportsRange: Boolean = false,
    val status: DownloadTaskStatus = DownloadTaskStatus.PENDING,
    val errorMessage: String? = null,
    val savedLocation: String = "",
    val savedUri: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val progressPercent: Int
        get() = if (totalBytes > 0) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
}

data class LocalDownloadFile(
    val name: String,
    val uriString: String,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val mimeType: String,
    val displayPath: String
)

/**
 * Lightweight IDM/ADM-style multi-threaded resumable downloader.
 * Supports:
 * - thunder:// Base64 link decoding
 * - HTTP Range multi-part parallel downloads (1/2/4/8 threads)
 * - Pause & resume using persisted .part files
 * - Automatic fallback to single-stream download when Range is unsupported
 */
class MultiThreadDownloader(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    // Transient session headers kept ONLY in memory (never written to disk!) for authenticated downloads.
    private data class RequestHeaders(val userAgent: String = "", val cookie: String = "", val referer: String = "")
    private val runtimeHeaders = java.util.concurrent.ConcurrentHashMap<String, RequestHeaders>()
    private val persistLock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    private val stateFile: File by lazy { File(context.filesDir, "mt_downloads_state.json") }
    private var lastPersistAtMs: Long = 0L
    private val client = com.example.common.SharedHttpClient.base.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _tasks = MutableStateFlow<List<MultiThreadDownloadTask>>(emptyList())
    val tasks: StateFlow<List<MultiThreadDownloadTask>> = _tasks.asStateFlow()

    private val partsDir: File by lazy {
        File(context.cacheDir, "mt_downloads").apply { mkdirs() }
    }

    init {
        scope.launch {
            val loaded = loadPersistedTasks()
            if (loaded.isNotEmpty()) {
                _tasks.value = loaded
            }
        }
    }

    fun parseDownloadUrl(rawInput: String): String {
        val trimmed = rawInput.trim().trim('"', '\'')
        if (trimmed.startsWith("thunder://", ignoreCase = true)) {
            val encoded = trimmed.substring(10)
            val decoded = runCatching {
                String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrDefault("")
            if (decoded.startsWith("AA") && decoded.endsWith("ZZ") && decoded.length > 4) {
                return decoded.substring(2, decoded.length - 2)
            }
        }
        return trimmed
    }

    fun enqueue(
        rawUrl: String,
        overrideFileName: String? = null,
        mimeType: String = "",
        threads: Int = 4,
        userAgent: String = "",
        cookie: String = "",
        referer: String = ""
    ): MultiThreadDownloadTask? {
        val url = parseDownloadUrl(rawUrl)
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        val guessed = runCatching { URLUtil.guessFileName(url, null, mimeType.ifBlank { null }) }
            .getOrDefault("download.bin")
        val cleanName = overrideFileName?.trim()?.takeIf { it.isNotEmpty() }
            ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            ?: guessed
        val task = MultiThreadDownloadTask(
            url = url,
            fileName = cleanName,
            mimeType = mimeType,
            threadCount = threads.coerceIn(1, 8),
            status = DownloadTaskStatus.PENDING
        )
        if (userAgent.isNotBlank() || cookie.isNotBlank() || referer.isNotBlank()) {
            runtimeHeaders[task.id] = RequestHeaders(userAgent = userAgent, cookie = cookie, referer = referer)
        }
        _tasks.update { listOf(task) + it }
        persistTasks(force = true)
        startTask(task.id)
        return task
    }

    /**
     * Decodes a `data:` URI (or blob converted via FileReader.readAsDataURL) and saves directly to Downloads/CSCI.
     */
    fun saveDataUrlToDownloads(
        dataUrl: String,
        suggestedName: String,
        fallbackMimeType: String = "",
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        scope.launch {
            val res = runCatching {
                val commaIdx = dataUrl.indexOf(',')
                if (commaIdx <= 0) error("无效的数据链接")
                val meta = dataUrl.substring(5, commaIdx) // after "data:"
                val isBase64 = meta.contains(";base64", ignoreCase = true)
                val mime = meta.substringBefore(";").ifBlank { fallbackMimeType.ifBlank { "application/octet-stream" } }
                val payload = dataUrl.substring(commaIdx + 1)
                val bytes = if (isBase64) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    java.net.URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
                }
                val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
                val rawName = suggestedName.trim().ifBlank { "download_${System.currentTimeMillis()}" }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                val finalName = if (rawName.contains(".") || ext.isBlank()) rawName else "$rawName.$ext"
                val tmpFile = File(partsDir, "data_${UUID.randomUUID().toString().take(8)}.bin")
                try {
                    tmpFile.writeBytes(bytes)
                    val saved = exportMergedToDownloads(finalName, mime, listOf(tmpFile))
                    val task = MultiThreadDownloadTask(
                        url = "blob://local/$finalName",
                        fileName = finalName,
                        mimeType = mime,
                        threadCount = 1,
                        totalBytes = bytes.size.toLong(),
                        downloadedBytes = bytes.size.toLong(),
                        status = DownloadTaskStatus.COMPLETED,
                        savedLocation = saved.first,
                        savedUri = saved.second
                    )
                    _tasks.update { listOf(task) + it }
                    persistTasks(force = true)
                    finalName
                } finally {
                    runCatching { tmpFile.delete() }
                }
            }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                res.onSuccess { name -> onDone(true, name) }
                    .onFailure { err -> onDone(false, err.message ?: "保存失败") }
            }
        }
    }

    fun startTask(taskId: String) {
        if (jobs[taskId]?.isActive == true) return
        val task = _tasks.value.find { it.id == taskId } ?: return
        if (task.status == DownloadTaskStatus.COMPLETED) return

        updateTask(taskId) { it.copy(status = DownloadTaskStatus.RUNNING, errorMessage = null, speedBytesPerSec = 0L) }
        val job = scope.launch {
            try {
                executeTask(taskId)
            } catch (_: CancellationException) {
                // Paused or removed by user
            } catch (ex: Exception) {
                updateTask(taskId) {
                    it.copy(
                        status = DownloadTaskStatus.FAILED,
                        speedBytesPerSec = 0L,
                        errorMessage = ex.message ?: "下载失败"
                    )
                }
            } finally {
                jobs.remove(taskId)
            }
        }
        jobs[taskId] = job
    }

    fun pauseTask(taskId: String) {
        jobs.remove(taskId)?.cancel()
        updateTask(taskId) {
            if (it.status == DownloadTaskStatus.RUNNING || it.status == DownloadTaskStatus.PENDING) {
                it.copy(status = DownloadTaskStatus.PAUSED, speedBytesPerSec = 0L)
            } else it
        }
        persistTasks(force = true)
    }

    fun removeTask(taskId: String, deleteLocalFile: Boolean = false) {
        jobs.remove(taskId)?.cancel()
        val victim = _tasks.value.find { it.id == taskId }
        if (deleteLocalFile && victim != null && victim.savedUri.isNotBlank()) {
            deleteFileByUri(victim.savedUri)
        }
        runtimeHeaders.remove(taskId)
        cleanupParts(taskId)
        _tasks.update { list -> list.filterNot { it.id == taskId } }
        persistTasks(force = true)
    }

    fun deleteFileByUri(uriString: String): Boolean {
        return runCatching {
            if (uriString.startsWith("content://")) {
                context.contentResolver.delete(Uri.parse(uriString), null, null) > 0
            } else {
                val f = File(uriString)
                f.exists() && f.delete()
            }
        }.getOrDefault(false)
    }

    fun checkFileExists(uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return runCatching {
            if (uriString.startsWith("content://")) {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(uriString), "r")?.use { true } ?: false
            } else {
                File(uriString).exists()
            }
        }.getOrDefault(false)
    }

    suspend fun scanLocalDownloadedFiles(): List<LocalDownloadFile> = withContext(Dispatchers.IO) {
        val result = mutableListOf<LocalDownloadFile>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.DATE_MODIFIED,
                    MediaStore.Downloads.MIME_TYPE,
                    MediaStore.Downloads.RELATIVE_PATH
                )
                val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/CSCI%")
                val sort = "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                context.contentResolver.query(collection, projection, selection, args, sort)?.use { c ->
                    val idIdx = c.getColumnIndex(MediaStore.Downloads._ID)
                    val nameIdx = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(MediaStore.Downloads.SIZE)
                    val modIdx = c.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
                    val mimeIdx = c.getColumnIndex(MediaStore.Downloads.MIME_TYPE)
                    val relIdx = c.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                    while (c.moveToNext()) {
                        val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                        val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else continue
                        val size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                        val modSec = if (modIdx >= 0) c.getLong(modIdx) else 0L
                        val mime = if (mimeIdx >= 0) c.getString(mimeIdx).orEmpty() else ""
                        val rel = if (relIdx >= 0) c.getString(relIdx).orEmpty() else "Downloads/CSCI/"
                        val uri = android.content.ContentUris.withAppendedId(collection, id)
                        result.add(
                            LocalDownloadFile(
                                name = name,
                                uriString = uri.toString(),
                                sizeBytes = size,
                                modifiedAtMs = modSec * 1000L,
                                mimeType = mime,
                                displayPath = "$rel$name"
                            )
                        )
                    }
                }
            }
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CSCI")
            if (dir.exists()) {
                dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.forEach { f ->
                    val mime = when {
                        f.name.endsWith(".apk", true) -> "application/vnd.android.package-archive"
                        f.name.endsWith(".png", true) -> "image/png"
                        f.name.endsWith(".jpg", true) || f.name.endsWith(".jpeg", true) -> "image/jpeg"
                        f.name.endsWith(".mht", true) -> "multipart/related"
                        else -> "application/octet-stream"
                    }
                    result.add(
                        LocalDownloadFile(
                            name = f.name,
                            uriString = f.absolutePath,
                            sizeBytes = f.length(),
                            modifiedAtMs = f.lastModified(),
                            mimeType = mime,
                            displayPath = f.absolutePath
                        )
                    )
                }
            }
        }
        result
    }

    private fun loadPersistedTasks(): List<MultiThreadDownloadTask> {
        return runCatching {
            if (!stateFile.exists()) return emptyList()
            val raw = stateFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            json.decodeFromString<List<MultiThreadDownloadTask>>(raw).map { task ->
                // Convert interrupted active tasks into PAUSED so the user can resume cleanly after restart
                if (task.status == DownloadTaskStatus.RUNNING || task.status == DownloadTaskStatus.PENDING) {
                    task.copy(status = DownloadTaskStatus.PAUSED, speedBytesPerSec = 0L)
                } else {
                    task.copy(speedBytesPerSec = 0L)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistTasks(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPersistAtMs < 2000L) return
        lastPersistAtMs = now
        val snapshot = _tasks.value.take(200)
        scope.launch {
            synchronized(persistLock) {
                runCatching {
                    val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
                    tmp.writeText(json.encodeToString(snapshot), Charsets.UTF_8)
                    if (!tmp.renameTo(stateFile)) {
                        tmp.copyTo(stateFile, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }
    }

    private suspend fun executeTask(taskId: String) {
        val current = _tasks.value.find { it.id == taskId } ?: return
        val hdr = runtimeHeaders[taskId]
        fun Request.Builder.applySessionHeaders(): Request.Builder {
            if (hdr != null) {
                if (hdr.userAgent.isNotBlank()) header("User-Agent", hdr.userAgent)
                if (hdr.cookie.isNotBlank()) header("Cookie", hdr.cookie)
                if (hdr.referer.isNotBlank() && (hdr.referer.startsWith("http://", true) || hdr.referer.startsWith("https://", true))) {
                    header("Referer", hdr.referer)
                }
            }
            return this
        }
        // Probe Content-Length & Range support
        var totalLen = current.totalBytes
        var supportsRange = current.supportsRange
        if (totalLen <= 0L) {
            runCatching {
                val headReq = Request.Builder().url(current.url).applySessionHeaders().head().build()
                client.newCall(headReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        totalLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        supportsRange = resp.header("Accept-Ranges")?.contains("bytes", true) == true
                    }
                }
            }
            if (!supportsRange || totalLen <= 0L) {
                // Try a 1-byte range probe
                runCatching {
                    val probeReq = Request.Builder().url(current.url).applySessionHeaders().header("Range", "bytes=0-0").get().build()
                    client.newCall(probeReq).execute().use { resp ->
                        if (resp.code == 206) {
                            supportsRange = true
                            val cr = resp.header("Content-Range").orEmpty()
                            totalLen = cr.substringAfter("/", "").toLongOrNull() ?: totalLen
                        }
                    }
                }
            }
        }

        val useThreads = if (supportsRange && totalLen >= 1024L * 1024L) current.threadCount else 1
        val taskDir = File(partsDir, taskId).apply { mkdirs() }
        updateTask(taskId) { it.copy(totalBytes = totalLen, supportsRange = supportsRange, threadCount = useThreads) }

        val downloadedCounter = AtomicLong(0L)
        var lastSampleTime = System.currentTimeMillis()
        var lastSampleBytes = 0L

        fun reportProgress(delta: Long) {
            val totalDone = downloadedCounter.addAndGet(delta)
            val now = System.currentTimeMillis()
            val dt = now - lastSampleTime
            if (dt >= 450L) {
                val speed = ((totalDone - lastSampleBytes) * 1000L) / dt.coerceAtLeast(1L)
                lastSampleTime = now
                lastSampleBytes = totalDone
                updateTask(taskId) { it.copy(downloadedBytes = totalDone, speedBytesPerSec = speed.coerceAtLeast(0L)) }
            }
        }

        if (useThreads == 1) {
            val partFile = File(taskDir, "part_0")
            val existing = if (supportsRange && partFile.exists()) partFile.length() else 0L
            downloadedCounter.set(existing)
            val reqBuilder = Request.Builder().url(current.url).applySessionHeaders()
            if (supportsRange && existing > 0L) {
                reqBuilder.header("Range", "bytes=$existing-")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) error("HTTP ${resp.code}")
                val append = supportsRange && resp.code == 206 && existing > 0L
                val bodyStream = resp.body?.byteStream() ?: error("空响应体")
                FileOutputStream(partFile, append).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = bodyStream.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        reportProgress(n.toLong())
                    }
                }
            }
            val saved = exportMergedToDownloads(current.fileName, current.mimeType, listOf(partFile))
            runtimeHeaders.remove(taskId)
        cleanupParts(taskId)
            updateTask(taskId) {
                it.copy(
                    status = DownloadTaskStatus.COMPLETED,
                    downloadedBytes = if (totalLen > 0) totalLen else downloadedCounter.get(),
                    totalBytes = if (totalLen > 0) totalLen else downloadedCounter.get(),
                    speedBytesPerSec = 0L,
                    savedLocation = saved.first,
                    savedUri = saved.second
                )
            }
        } else {
            val chunkSize = totalLen / useThreads
            val partFiles = (0 until useThreads).map { File(taskDir, "part_$it") }
            val initialTotal = partFiles.sumOf { if (it.exists()) it.length() else 0L }
            downloadedCounter.set(initialTotal)
            lastSampleBytes = initialTotal

            coroutineScope {
                (0 until useThreads).map { idx ->
                    async(Dispatchers.IO) {
                        val start = idx * chunkSize
                        val end = if (idx == useThreads - 1) totalLen - 1 else (start + chunkSize - 1)
                        val partFile = partFiles[idx]
                        val have = if (partFile.exists()) partFile.length() else 0L
                        val expected = end - start + 1
                        if (have >= expected) return@async

                        val req = Request.Builder()
                            .url(current.url)
                            .applySessionHeaders()
                            .header("Range", "bytes=${start + have}-$end")
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.code != 206 && resp.code != 200) error("分片 $idx HTTP ${resp.code}")
                            val bodyStream = resp.body?.byteStream() ?: error("分片 $idx 空响应")
                            RandomAccessFile(partFile, "rw").use { raf ->
                                raf.seek(have)
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = bodyStream.read(buf)
                                    if (n <= 0) break
                                    raf.write(buf, 0, n)
                                    reportProgress(n.toLong())
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            val saved = exportMergedToDownloads(current.fileName, current.mimeType, partFiles)
            runtimeHeaders.remove(taskId)
        cleanupParts(taskId)
            updateTask(taskId) {
                it.copy(
                    status = DownloadTaskStatus.COMPLETED,
                    downloadedBytes = totalLen,
                    speedBytesPerSec = 0L,
                    savedLocation = saved.first,
                    savedUri = saved.second
                )
            }
        }
    }

    private fun exportMergedToDownloads(fileName: String, mimeType: String, parts: List<File>): Pair<String, String> {
        val safeMime = mimeType.ifBlank {
            if (fileName.endsWith(".apk", true)) "application/vnd.android.package-archive" else "application/octet-stream"
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, safeMime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CSCI")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建下载文件")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    parts.forEach { p ->
                        if (p.exists()) p.inputStream().use { inp -> inp.copyTo(out) }
                    }
                } ?: error("无法写入下载文件")
            } catch (ex: Exception) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw ex
            }
            "Downloads/CSCI/$fileName" to uri.toString()
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CSCI").apply { mkdirs() }
            val dest = File(dir, fileName)
            FileOutputStream(dest).use { out ->
                parts.forEach { p ->
                    if (p.exists()) p.inputStream().use { inp -> inp.copyTo(out) }
                }
            }
            dest.absolutePath to dest.absolutePath
        }
    }

    private fun cleanupParts(taskId: String) {
        runCatching { File(partsDir, taskId).deleteRecursively() }
    }

    private fun updateTask(taskId: String, transform: (MultiThreadDownloadTask) -> MultiThreadDownloadTask) {
        var shouldForcePersist = false
        _tasks.update { list ->
            list.map {
                if (it.id == taskId) {
                    val updated = transform(it)
                    if (updated.status != it.status) shouldForcePersist = true
                    updated
                } else it
            }
        }
        if (shouldForcePersist) {
            val completed = _tasks.value.find { it.id == taskId }?.status == DownloadTaskStatus.COMPLETED
            if (completed) runtimeHeaders.remove(taskId)
        }
        persistTasks(force = shouldForcePersist)
    }
}
