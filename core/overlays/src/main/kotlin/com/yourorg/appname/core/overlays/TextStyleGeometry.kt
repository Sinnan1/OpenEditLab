package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.TextBackgroundConfig
import com.yourorg.appname.core.model.TextCase
import com.yourorg.appname.core.model.TextOverlay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Arc parameters used to lay text along a circular path cleanly. */
data class CurveArcGeometry(
    val radius: Float,
    val sweepDegrees: Float,
    val archDown: Boolean,
)

/**
 * Pure-Kotlin typography geometry and text-case helpers (zero Android imports, JVM unit-testable).
 */
object TextStyleGeometry {

    const val MIN_CURVE_THRESHOLD: Float = 0.01f

    fun applyTextCase(text: String, textCase: TextCase): String = when (textCase) {
        TextCase.NORMAL -> text
        TextCase.UPPERCASE -> text.uppercase(Locale.getDefault())
        TextCase.LOWERCASE -> text.lowercase(Locale.getDefault())
        TextCase.TITLE -> text.split(' ').joinToString(" ") { word ->
            if (word.isEmpty()) {
                word
            } else {
                word.lowercase(Locale.getDefault()).replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                }
            }
        }
    }

    /**
     * Converts polar shadow distance & angle (`0°` = right, `45°` = bottom-right, `90°` = down,
     * `-90°` = up) into screen-down `(dx, dy)` pixel offsets.
     */
    fun computeShadowOffset(
        distance: Float,
        angleDegrees: Float,
    ): Pair<Float, Float> {
        val safeDist = distance.coerceAtLeast(0f)
        val rad = angleDegrees.toDouble() * PI / 180.0
        val dx = (safeDist * cos(rad)).toFloat()
        val dy = (safeDist * sin(rad)).toFloat()
        return dx to dy
    }

    /**
     * Computes circular arc radius and sweep angle for curved text.
     * - `curveAmount > 0` arches downward like a rainbow (center below baseline).
     * - `curveAmount < 0` arches upward like a smile (center above baseline).
     * - Returns `null` when near-straight (`abs(curveAmount) <= 0.01f`) or textWidth <= 0.
     */
    fun computeCurveArcGeometry(
        textWidth: Float,
        curveAmount: Float,
    ): CurveArcGeometry? {
        val safeWidth = textWidth.coerceAtLeast(0f)
        val clampedCurve = curveAmount.coerceIn(-1f, 1f)
        if (safeWidth <= 1f || abs(clampedCurve) <= MIN_CURVE_THRESHOLD) {
            return null
        }
        // Sweep maps linearly from ~0° to 300° (never collapses to zero radius).
        val sweepDegrees = (abs(clampedCurve) * 300f).coerceIn(1f, 300f)
        val sweepRad = (sweepDegrees * PI / 180.0).toFloat()
        val radius = (safeWidth / sweepRad).coerceAtLeast(safeWidth * 0.2f)
        return CurveArcGeometry(
            radius = radius,
            sweepDegrees = sweepDegrees,
            archDown = clampedCurve > 0f,
        )
    }

    /**
     * Resolves the effective [TextBackgroundConfig], migrating legacy non-transparent
     * `backgroundColorArgb` values cleanly when the new structured `background` is disabled.
     */
    fun resolveEffectiveBackground(overlay: TextOverlay): TextBackgroundConfig {
        if (overlay.background.enabled) return overlay.background
        val legacyAlpha = (overlay.backgroundColorArgb ushr 24) and 0xFFL
        return if (legacyAlpha > 0L) {
            TextBackgroundConfig(
                enabled = true,
                colorArgb = overlay.backgroundColorArgb,
                opacity = (legacyAlpha.toFloat() / 255f).coerceIn(0f, 1f),
                cornerRadius = 10f,
                paddingH = 14f,
                paddingV = 7f,
            )
        } else {
            overlay.background
        }
    }
}
