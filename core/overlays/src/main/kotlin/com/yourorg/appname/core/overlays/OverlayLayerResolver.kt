package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.atTime

import com.yourorg.appname.core.model.ImageOverlay
import java.util.Locale

/**
 * Pure, JVM-testable overlay layer resolution and frame signature calculation.
 *
 * Designed so Step 9B can add `TextOverlay` and `LyricCue` resolution in the
 * exact same pass without changing the compositor contract.
 */
object OverlayLayerResolver {

    const val MIN_VISIBLE_OPACITY: Float = 0.001f

    /**
     * Returns image overlays active at [presentationTimeUs] with visible opacity,
     * sorted back-to-front by [ImageOverlay.zIndex] ascending then [ImageOverlay.id].
     */
    fun resolveActiveImageOverlays(
        overlays: List<ImageOverlay>,
        presentationTimeUs: Long,
    ): List<ImageOverlay> {
        if (overlays.isEmpty()) return emptyList()
        return overlays
            .mapNotNull { layer ->
                if (presentationTimeUs !in layer.startUs until layer.endUs) null
                else layer.atTime(presentationTimeUs).takeIf { it.opacity > MIN_VISIBLE_OPACITY }
            }
            .sortedWith(compareBy<ImageOverlay> { it.zIndex }.thenBy { it.id })
    }

    /**
     * Computes a deterministic signature for the current frame's active image overlays
     * so identical consecutive frames skip Canvas redraws and GPU texture re-uploads.
     *
     * [imageBitmapTokens] maps `sourceUri -> non-zero token` when decoded (`0` when missing),
     * preventing an unloaded frame from poisoning the cache signature.
     */
    fun computeOverlayFrameSignature(
        activeImages: List<ImageOverlay>,
        imageBitmapTokens: Map<String, Int> = emptyMap(),
    ): String {
        if (activeImages.isEmpty()) return ""
        val sb = StringBuilder(activeImages.size * 72)
        for (i in activeImages.indices) {
            val img = activeImages[i]
            val token = imageBitmapTokens[img.sourceUri] ?: 0
            if (i > 0) sb.append('|')
            sb.append(img.id)
                .append(':')
                .append(img.sourceUri)
                .append(":tok=")
                .append(token)
                .append(':')
                .append(img.zIndex)
                .append(':')
                .append(formatQuantized(img.xNorm))
                .append(':')
                .append(formatQuantized(img.yNorm))
                .append(':')
                .append(formatQuantized(img.scale))
                .append(':')
                .append(formatQuantized(img.rotationDegrees))
                .append(':')
                .append(formatQuantized(img.opacity))
        }
        return sb.toString()
    }

    private fun formatQuantized(value: Float): String =
        String.format(Locale.US, "%.4f", value)
}
