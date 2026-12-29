package com.yourorg.appname.core.model

import kotlin.math.abs

enum class CutStyle(val label: String, val shaderId: Int) {
    FLASH("Flash", 1), ZOOM_IN("Zoom in", 2), ZOOM_OUT("Zoom out", 3),
    WHIP("Whip pan", 4), BLUR("Cross blur", 5), SPIN("Spin", 6),
    GLITCH("Glitch", 7), BLACK("Dip to black", 8);

    companion object {
        fun parse(id: String?) = entries.find { it.name.equals(id, ignoreCase = true) }
    }
}

data class CutWindow(val centerUs: Long, val halfUs: Long, val style: CutStyle) {
    fun strength(timeUs: Long): Float {
        val t = (1f - abs(timeUs - centerUs).toFloat() / halfUs).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }
}

// Reserve at most half of each shot for each of its neighbours, even after later trims.
fun Project.transitionWindows(): List<CutWindow> = buildList {
    var center = 0L
    for (i in 0 until videoClips.lastIndex) {
        val left = videoClips[i]
        center += left.trimmedDurationUs
        val node = left.outTransition ?: continue
        val style = CutStyle.parse(node.transitionId) ?: continue
        val half = minOf(node.durationUs, left.trimmedDurationUs, videoClips[i + 1].trimmedDurationUs) / 2
        if (half > 0L) add(CutWindow(center, half, style))
    }
}
