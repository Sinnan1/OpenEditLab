package com.yourorg.appname.core.model

import kotlinx.serialization.Serializable

/** Sorted snapshots, measured in source microseconds for clips and layer-local time for overlays. */
@Serializable
data class MotionKey(
    val timeUs: Long, val x: Float, val y: Float, val scale: Float, val rotation: Float,
    val opacity: Float = 1f, val maskX: Float = .5f, val maskY: Float = .5f,
    val maskSize: Float = .85f, val maskAngle: Float = 0f, val feather: Float = 0f,
    val curve: MotionCurve = MotionCurve(),
)

fun ImageOverlay.pose(timeUs: Long) = MotionKey(timeUs, xNorm, yNorm, scale, rotationDegrees,
    opacity, style.cx, style.cy, style.size, style.angle, style.feather)
fun TextOverlay.pose(timeUs: Long) = MotionKey(timeUs, xNorm, yNorm, scale, rotationDegrees, opacity)
fun VideoTransform.pose(timeUs: Long) = MotionKey(timeUs, offsetXNorm, offsetYNorm, scale, rotationDegrees)

fun List<MotionKey>.sample(timeUs: Long): MotionKey? {
    if (isEmpty()) return null
    val index = binarySearchBy(timeUs) { it.timeUs }
    if (index >= 0) return this[index]
    val right = -index - 1
    if (right == 0) return first()
    if (right == size) return last()
    val a = this[right - 1]
    val b = this[right]
    val fraction = a.curve.map((timeUs - a.timeUs).toFloat() / (b.timeUs - a.timeUs))
    fun mix(start: Float, end: Float) = start + (end - start) * fraction
    return MotionKey(timeUs, mix(a.x,b.x), mix(a.y,b.y), mix(a.scale,b.scale),
        mix(a.rotation,b.rotation), mix(a.opacity,b.opacity), mix(a.maskX,b.maskX),
        mix(a.maskY,b.maskY), mix(a.maskSize,b.maskSize), mix(a.maskAngle,b.maskAngle),
        mix(a.feather,b.feather))
}

fun ImageOverlay.atTime(us: Long): ImageOverlay {
    val p = keys.sample(us - startUs) ?: return this
    return copy(xNorm = p.x, yNorm = p.y, scale = p.scale, rotationDegrees = p.rotation,
        opacity = p.opacity, style = style.copy(cx = p.maskX, cy = p.maskY, size = p.maskSize,
            angle = p.maskAngle, feather = p.feather))
}

fun TextOverlay.atTime(us: Long): TextOverlay {
    val p = keys.sample(us - startUs) ?: return this
    return copy(xNorm = p.x, yNorm = p.y, scale = p.scale, rotationDegrees = p.rotation, opacity = p.opacity)
}

fun VideoClip.transformAt(localUs: Long): VideoTransform {
    val p = keys.sample(localUs + trimStartUs) ?: return transform
    return VideoTransform(p.scale, p.x, p.y, p.rotation)
}

internal fun List<MotionKey>.shift(delta: Long) = map { it.copy(timeUs = it.timeUs + delta) }

/** The player seeks in milliseconds. Use the same tolerance for navigation and replacing a key. */
data class MotionTrack(val keys: List<MotionKey>, val origin: Long, val start: Long, val end: Long) {
    val times = keys.map { origin + it.timeUs }.filter { it in start until end }
    fun current(us: Long) = times.minByOrNull { kotlin.math.abs(it-us) }?.takeIf { kotlin.math.abs(it-us) < 1_000L }
    // A diamond edits its outgoing interval. At the last diamond edit the incoming one.
    fun segment(us: Long): Int? {
        val t = current(us) ?: us
        val available = (0 until keys.lastIndex).filter {
            keys[it].timeUs + origin < end && keys[it+1].timeUs + origin > start
        }
        return available.lastOrNull { keys[it].timeUs + origin <= t } ?: available.firstOrNull()
    }

    fun edit(us: Long, pose: MotionKey, toggle: Boolean): List<MotionKey> {
        if (us !in start until end) return keys
        val hit = current(us)
        val local = (hit ?: us) - origin
        val rest = keys.filterNot { it.timeUs == local }
        if (toggle && hit != null) return rest
        val curve = keys.firstOrNull { it.timeUs == local }?.curve ?: pose.curve
        return (rest + pose.copy(timeUs = local, curve = curve)).sortedBy { it.timeUs }
    }
}

fun ImageOverlay.motion() = MotionTrack(keys,startUs,startUs,endUs)
fun TextOverlay.motion() = MotionTrack(keys,startUs,startUs,endUs)
fun VideoClip.motion(start: Long) = MotionTrack(keys,start-trimStartUs,start,start+trimmedDurationUs)
