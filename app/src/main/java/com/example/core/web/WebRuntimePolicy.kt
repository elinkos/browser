package com.example.core.web

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context

object WebRuntimePolicy {

    fun maxLiveWebViews(context: Context, lowMemoryMode: Boolean): Int {
        if (lowMemoryMode) return 1
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        if (memInfo.lowMemory) return 2
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        return when {
            totalGb <= 3.2 -> 3
            totalGb <= 6.2 -> 4
            else -> 5
        }
    }

    fun targetCapacityOnTrim(level: Int, normalCapacity: Int): Int {
        return when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> 1
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> 1
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> (normalCapacity / 2).coerceAtLeast(1)
            else -> normalCapacity
        }
    }
}
