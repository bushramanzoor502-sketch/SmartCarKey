package com.smartgarage.android.ui.components

import android.app.ActivityManager
import android.content.Context

/** Phones with little memory or few cores get calmer animation and smaller pictures, so nothing stutters. */
object Device {
    @Volatile private var weak: Boolean? = null

    fun isWeak(context: Context): Boolean = weak ?: run {
        val am = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem
        (am.isLowRamDevice || memory < 3_200_000_000L || Runtime.getRuntime().availableProcessors() <= 4).also { weak = it }
    }
}
