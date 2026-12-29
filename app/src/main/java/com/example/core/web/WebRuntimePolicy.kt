package com.example.core.web

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context

object WebRuntimePolicy {

    fun maxLiveWebViews(context: Context, lowMemoryMode: Boolean): Int {
        if (lowMemoryMode) return 2
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        if (memInfo.lowMemory) return 3
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        return when {
            totalGb <= 3.2 -> 4
            totalGb <= 6.2 -> 6
            totalGb <= 8.5 -> 8
            else -> 10
        }
    }

    fun targetCapacityOnTrim(level: Int, normalCapacity: Int): Int {
        return when {
            // Never kill open tabs simply because user switched to another app (TRIM_MEMORY_UI_HIDDEN)!
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> 1
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> 2
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> 2
            else -> normalCapacity
        }
    }
}
