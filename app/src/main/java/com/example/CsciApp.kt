package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import com.example.app.BrowserAppRuntime
import com.example.common.CrashLogManager

class CsciApp : Application() {

    lateinit var runtime: BrowserAppRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLogManager(this).installUncaughtHandler()
        runtime = BrowserAppRuntime(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::runtime.isInitialized) {
            runtime.onTrimMemory(level)
        }
    }
}
