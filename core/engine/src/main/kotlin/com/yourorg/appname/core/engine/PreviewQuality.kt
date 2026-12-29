package com.yourorg.appname.core.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

enum class PreviewQuality(val label: String) {
    AUTO("Auto"), PERFORMANCE("Performance"), BALANCED("Balanced"), HIGH("High quality")
}

class PreviewSettings(context: Context) {
    private val prefs = context.getSharedPreferences("editor_preview", Context.MODE_PRIVATE)
    var quality: PreviewQuality
        get() = PreviewQuality.entries.firstOrNull { it.name == prefs.getString("quality", null) }
            ?: PreviewQuality.AUTO
        set(value) { prefs.edit().putString("quality", value.name).apply() }
}

data class PreviewBudget(val edge: Int, val cacheMb: Int, val allowBackgroundWork: Boolean)

internal fun previewBudget(
    quality: PreviewQuality, constrained: Boolean, strong: Boolean,
    lowMemory: Boolean, hot: Boolean, slowSeeks: Boolean, powerSaver: Boolean,
): PreviewBudget {
    val edge = when (quality) {
        PreviewQuality.PERFORMANCE -> 360
        PreviewQuality.BALANCED -> 540
        PreviewQuality.HIGH -> 720
        PreviewQuality.AUTO -> when {
            lowMemory || hot || slowSeeks || powerSaver || constrained -> 360
            strong -> 720
            else -> 540
        }
    }
    return PreviewBudget(edge, when {
        lowMemory -> 0
        constrained || hot -> 8
        edge == 360 -> 12
        else -> 24
    }, !hot && !lowMemory)
}

fun devicePreviewBudget(context: Context, quality: PreviewQuality, slowSeeks: Boolean): PreviewBudget {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val ram = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val gib = 1024L * 1024 * 1024
    val hot = Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    return previewBudget(quality,
        constrained = am.isLowRamDevice || ram.totalMem < 4 * gib || am.memoryClass < 192,
        strong = ram.totalMem >= 8 * gib && Runtime.getRuntime().availableProcessors() >= 8,
        lowMemory = ram.lowMemory || ram.availMem < ram.threshold * 2,
        hot = hot, slowSeeks = slowSeeks, powerSaver = power.isPowerSaveMode)
}
