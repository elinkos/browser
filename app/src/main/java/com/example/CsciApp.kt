package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.webkit.WebView
import com.example.app.BrowserAppRuntime
import com.example.common.CrashLogManager

class CsciApp : Application() {

    lateinit var runtime: BrowserAppRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching { WebView.enableSlowWholeDocumentDraw() }
        CrashLogManager(this).installUncaughtHandler()
        com.example.core.web.InPageTranslator.initDiskCache(this)
        runtime = BrowserAppRuntime(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::runtime.isInitialized) {
            runtime.onTrimMemory(level)
        }
    }
}
