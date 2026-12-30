package com.example.core.web

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Bundle
import android.os.Parcel
import android.util.LruCache
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class WebViewStateStore(private val context: Context) {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Tiny bounded LRU cache (~1.2 MB) so TabsScreen never re-decodes JPEGs while scrolling!
    private val thumbCache = object : LruCache<String, Bitmap>(24) {
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            // Do not manually recycle because Compose Image may still hold a reference briefly
        }
    }

    private val stateDir: File
        get() = File(context.cacheDir, "web-tab-state").apply { mkdirs() }

    private val thumbDir: File
        get() = File(context.cacheDir, "web-tab-thumbs").apply { mkdirs() }

    private fun fileFor(tabId: String): File = File(stateDir, "$tabId.bundle")
    private fun thumbFor(tabId: String): File = File(thumbDir, "$tabId.jpg")

    fun saveState(tabId: String, webView: WebView) {
        runCatching {
            val bundle = Bundle()
            webView.saveState(bundle)
            val parcel = Parcel.obtain()
            try {
                parcel.writeBundle(bundle)
                val rawBytes = parcel.marshall()
                if (rawBytes.size <= MAX_RAW_STATE_BYTES) {
                    val compressed = ByteArrayOutputStream().use { bos ->
                        GZIPOutputStream(bos).use { gzip -> gzip.write(rawBytes) }
                        bos.toByteArray()
                    }
                    if (compressed.size <= MAX_COMPRESSED_STATE_BYTES) {
                        val target = fileFor(tabId)
                        val tmp = File(target.parentFile, "${target.name}.tmp")
                        tmp.writeBytes(compressed)
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                }
            } finally {
                parcel.recycle()
            }
        }
    }

    fun restoreState(tabId: String, webView: WebView): Boolean {
        val file = fileFor(tabId)
        if (!file.exists()) return false
        return runCatching {
            val diskBytes = file.readBytes()
            if (diskBytes.isEmpty()) return false
            // Auto-detect GZIP magic bytes (0x1F 0x8B) so legacy uncompressed bundles still restore cleanly!
            val bytes = if (diskBytes.size >= 2 && diskBytes[0] == 0x1F.toByte() && diskBytes[1] == 0x8B.toByte()) {
                GZIPInputStream(ByteArrayInputStream(diskBytes)).use { it.readBytes() }
            } else {
                diskBytes
            }
            val parcel = Parcel.obtain()
            try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                val bundle = parcel.readBundle(WebView::class.java.classLoader)
                if (bundle != null) {
                    webView.restoreState(bundle) != null
                } else {
                    false
                }
            } finally {
                parcel.recycle()
            }
        }.getOrDefault(false)
    }

    fun saveThumbnail(tabId: String, webView: WebView) {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return
        val bmp = runCatching {
            val scale = 0.28f
            val tw = (w * scale).toInt().coerceIn(100, 320)
            val th = (h * scale).toInt().coerceIn(120, 480)
            val captured = Bitmap.createBitmap(tw, th, Bitmap.Config.RGB_565)
            val canvas = Canvas(captured)
            canvas.scale(tw.toFloat() / w, th.toFloat() / h)
            canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(canvas)
            captured
        }.getOrNull() ?: return

        thumbCache.put(tabId, bmp)
        val target = thumbFor(tabId)
        ioScope.launch {
            runCatching {
                FileOutputStream(target).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 64, out)
                }
            }
        }
    }

    fun loadThumbnail(tabId: String): Bitmap? {
        thumbCache.get(tabId)?.takeIf { !it.isRecycled }?.let { return it }
        val file = thumbFor(tabId)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching {
            BitmapFactory.decodeFile(file.absolutePath, opts)?.also { bmp ->
                thumbCache.put(tabId, bmp)
            }
        }.getOrNull()
    }

    fun deleteState(tabId: String) {
        thumbCache.remove(tabId)
        runCatching { fileFor(tabId).delete() }
        runCatching { thumbFor(tabId).delete() }
    }

    fun clearAll() {
        thumbCache.evictAll()
        runCatching { stateDir.listFiles()?.forEach { it.delete() } }
        runCatching { thumbDir.listFiles()?.forEach { it.delete() } }
    }

    /**
     * Prevents unbounded cache growth when users open hundreds of tabs over time.
     * Deletes orphaned files not in `liveTabIds` and caps both dirs to the most recent `maxFiles`.
     */
    fun pruneOldFiles(keepTabIds: Set<String>, maxFiles: Int = 40) {
        ioScope.launch {
            listOf(stateDir to ".bundle", thumbDir to ".jpg").forEach { (dir, ext) ->
                runCatching {
                    val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
                    val survivors = mutableListOf<File>()
                    for (f in files) {
                        val id = f.name.removeSuffix(ext)
                        if (keepTabIds.isNotEmpty() && id !in keepTabIds) {
                            f.delete()
                        } else {
                            survivors.add(f)
                        }
                    }
                    if (survivors.size > maxFiles) {
                        survivors.sortedByDescending { it.lastModified() }
                            .drop(maxFiles)
                            .forEach { it.delete() }
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_RAW_STATE_BYTES = 2_600_000 // 2.6 MB raw (handles heavy SPAs!)
        private const val MAX_COMPRESSED_STATE_BYTES = 1_200_000
    }
}
