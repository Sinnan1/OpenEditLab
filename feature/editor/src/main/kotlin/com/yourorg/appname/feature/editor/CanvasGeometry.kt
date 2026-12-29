package com.yourorg.appname.feature.editor

import kotlin.math.*

internal data class CanvasBox(
    val id: String, val text: Boolean, val x: Float, val y: Float,
    val width: Float, val height: Float, val angle: Float,
) {
    private val radians = Math.toRadians(angle.toDouble())
    val c = cos(radians).toFloat()
    val s = sin(radians).toFloat()
    val halfX = (abs(c) * width + abs(s) * height) / 2
    val halfY = (abs(s) * width + abs(c) * height) / 2
    fun contains(px: Float, py: Float, pad: Float = 0f): Boolean {
        val dx = px - x
        val dy = py - y
        return abs(dx*c + dy*s) <= width/2 + pad && abs(dy*c - dx*s) <= height/2 + pad
    }
}

internal data class AlignmentResult(
    val center: Float, val guide: Float? = null,
    val gaps: List<ClosedFloatingPointRange<Float>> = emptyList(),
)

internal fun alignAxis(
    raw: Float, half: Float, length: Float, others: List<ClosedFloatingPointRange<Float>>, radius: Float,
): AlignmentResult {
    var result = AlignmentResult(raw)
    if (radius <= 0f) return result
    var best = radius
    fun offer(center: Float, line: Float, gaps: List<ClosedFloatingPointRange<Float>> = emptyList()) {
        val distance = abs(raw - center)
        if (distance <= best && (distance < best || result.guide == null)) {
            result = AlignmentResult(center, line, gaps)
            best = distance
        }
    }
    offer(length / 2, length / 2)
    if (half * 2 <= length) {
        for (margin in listOf(0f, length * .05f)) {
            offer(margin + half, margin)
            offer(length - margin - half, length - margin)
        }
    }
    for (span in others) {
        offer((span.start + span.endInclusive) / 2, (span.start + span.endInclusive) / 2)
        offer(span.start + half, span.start)
        offer(span.endInclusive - half, span.endInclusive)
        offer(span.endInclusive + half, span.endInclusive)
        offer(span.start - half, span.start)
    }
    // Only adjacent neighbours can form a clear equal gap.
    for (i in 1 until others.size) {
        val a = others[i-1]
        val b = others[i]
        val gap = b.start - a.endInclusive
        if (gap <= 0f) continue
        val mid = (a.endInclusive + b.start) / 2
        if (gap > 2 * half && abs(raw - mid) <= best)
            offer(mid, mid, listOf(a.endInclusive..mid-half, mid+half..b.start))
        val after = b.endInclusive + gap
        if (abs(raw - (after + half)) <= best)
            offer(after + half, after, listOf(a.endInclusive..b.start, b.endInclusive..after))
        val before = a.start - gap
        if (abs(raw - (before - half)) <= best)
            offer(before - half, before, listOf(before..a.start, a.endInclusive..b.start))
    }
    return result
}
