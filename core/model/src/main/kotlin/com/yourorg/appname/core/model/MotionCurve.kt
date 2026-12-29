package com.yourorg.appname.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CurveType { LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, BOUNCE, BEZIER }

/** Timing for the interval from this key to the next. Both axes are normalized. */
@Serializable
data class MotionCurve(
    val type: CurveType = CurveType.LINEAR,
    val x1: Float = .42f, val y1: Float = 0f,
    val x2: Float = .58f, val y2: Float = 1f,
) {
    fun map(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        if (t == 0f || t == 1f) return t
        return when (type) {
            CurveType.LINEAR -> t
            CurveType.EASE_IN -> t*t
            CurveType.EASE_OUT -> t*(2f-t)
            CurveType.EASE_IN_OUT -> t*t*(3f-2f*t)
            CurveType.BOUNCE -> {
                val u = t*2.75f
                val (delta, floor) = when {
                    u < 1f -> u to 0f
                    u < 2f -> u-1.5f to .75f
                    u < 2.5f -> u-2.25f to .9375f
                    else -> u-2.625f to .984375f
                }
                delta*delta + floor
            }
            CurveType.BEZIER -> {
                // Solve x(s) = elapsed time before sampling y(s). Bisection tolerates flat tangents.
                var lo = 0f
                var hi = 1f
                repeat(20) {
                    val mid = (lo+hi)*.5f
                    if (coordinate(mid,x1,x2) < t) lo = mid else hi = mid
                }
                coordinate((lo+hi)*.5f,y1,y2)
            }
        }.coerceIn(0f,1f)
    }

    private fun coordinate(s: Float, a: Float, b: Float): Float {
        val v = 1f-s
        return 3f*v*v*s*a.coerceIn(0f,1f) + 3f*v*s*s*b.coerceIn(0f,1f) + s*s*s
    }
}
