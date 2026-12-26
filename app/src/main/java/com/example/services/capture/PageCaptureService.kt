package com.example.services.capture

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.R
import com.example.common.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

object PageCaptureService {

    suspend fun saveScreenshot(context: Context, webView: WebView, title: String, longCapture: Boolean = false): String? {
        val bitmap = captureWebViewBitmap(webView, longCapture) ?: return null
        val fileName = "${UrlUtils.sanitizeFilename(title)}_${System.currentTimeMillis()}.png"
        return withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "image/png")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CSCI")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching null
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                    fileName
                } else {
                    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "CSCI").apply { mkdirs() }
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                    file.name
                }
            }.getOrNull().also {
                bitmap.recycle()
            }
        }
    }

    private fun captureWebViewBitmap(webView: WebView, longCapture: Boolean): Bitmap? {
        val width = webView.width.coerceAtLeast(1)
        val viewportHeight = webView.height.coerceAtLeast(1)
        val targetHeight = if (longCapture) {
            val contentHeightPx = (webView.contentHeight * webView.scale).toInt().coerceAtLeast(viewportHeight)
            val maxHeightPx = (24_000_000L / width.toLong()).toInt().coerceAtLeast(viewportHeight)
            contentHeightPx.coerceAtMost(maxHeightPx)
        } else {
            viewportHeight
        }
        return runCatching {
            val bitmap = Bitmap.createBitmap(width, targetHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (!longCapture) {
                canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            }
            webView.draw(canvas)
            bitmap
        }.getOrNull()
    }

    suspend fun saveOfflineArchive(
        context: Context,
        webView: WebView,
        title: String,
        targetDir: File? = null
    ): String? {
        val cleanName = "${UrlUtils.sanitizeFilename(title)}_${System.currentTimeMillis()}.mht"
        val tempFile = File(targetDir ?: context.cacheDir, cleanName)
        val savedPath = suspendCancellableCoroutine<String?> { cont ->
            webView.saveWebArchive(tempFile.absolutePath, false) { path ->
                if (cont.isActive) cont.resume(path)
            }
        } ?: return null

        if (targetDir != null) return savedPath

        return withContext(Dispatchers.IO) {
            runCatching {
                val src = File(savedPath)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                        put(MediaStore.Downloads.MIME_TYPE, "multipart/related")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CSCI")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching null
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { input -> input.copyTo(out) }
                    }
                    src.delete()
                    cleanName
                } else {
                    savedPath
                }
            }.getOrNull()
        }
    }

    fun printWebPage(context: Context, webView: WebView, title: String) {
        runCatching {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
            val jobName = title.ifBlank { context.getString(R.string.app_name) }
            val adapter = webView.createPrintDocumentAdapter(jobName)
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
        }
    }

    fun pinShortcutToHomeScreen(context: Context, url: String, title: String, favicon: Bitmap?): Boolean {
        return runCatching {
            val cleanTitle = title.ifBlank { UrlUtils.extractHost(url).ifBlank { url } }
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(context.packageName)
            }
            val icon = if (favicon != null && !favicon.isRecycled) {
                IconCompat.createWithBitmap(favicon)
            } else {
                IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            }
            val shortcut = ShortcutInfoCompat.Builder(context, "pin_${url.hashCode()}")
                .setShortLabel(cleanTitle.take(24))
                .setLongLabel(cleanTitle.take(48))
                .setIcon(icon)
                .setIntent(intent)
                .build()
            if (ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
                ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
                true
            } else {
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
                false
            }
        }.getOrDefault(false)
    }

    fun enqueueSystemDownload(
        context: Context,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        overrideFileName: String? = null
    ): Pair<Long, String>? {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
        val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val fileName = overrideFileName?.trim()?.takeIf { it.isNotEmpty() }
            ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            ?: guessed
        return runCatching {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                if (mimeType.isNotBlank()) setMimeType(mimeType)
                if (userAgent.isNotBlank()) addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setDescription(url)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                } else {
                    setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
                }
            }
            val id = dm.enqueue(request)
            id to fileName
        }.getOrNull()
    }
}
