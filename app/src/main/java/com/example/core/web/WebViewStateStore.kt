package com.example.core.web

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Bundle
import android.os.Parcel
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class WebViewStateStore(private val context: Context) {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
                val bytes = parcel.marshall()
                if (bytes.size <= 900_000) {
                    fileFor(tabId).writeBytes(bytes)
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
            val bytes = file.readBytes()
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
            val scale = 0.35f
            val tw = (w * scale).toInt().coerceAtLeast(120)
            val th = (h * scale).toInt().coerceAtLeast(160)
            val captured = Bitmap.createBitmap(tw, th, Bitmap.Config.RGB_565)
            val canvas = Canvas(captured)
            canvas.scale(tw.toFloat() / w, th.toFloat() / h)
            canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(canvas)
            captured
        }.getOrNull() ?: return

        val target = thumbFor(tabId)
        ioScope.launch {
            runCatching {
                FileOutputStream(target).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 68, out)
                }
            }
            bmp.recycle()
        }
    }

    fun loadThumbnail(tabId: String): Bitmap? {
        val file = thumbFor(tabId)
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    fun deleteState(tabId: String) {
        runCatching { fileFor(tabId).delete() }
        runCatching { thumbFor(tabId).delete() }
    }

    fun clearAll() {
        runCatching { stateDir.listFiles()?.forEach { it.delete() } }
        runCatching { thumbDir.listFiles()?.forEach { it.delete() } }
    }
}
