package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextOverlay
import java.util.Locale

/** Resolved [TextOverlay] paired with its quantized entrance animation progress (`0f..1f`). */
data class ActiveTextOverlay(
    val overlay: TextOverlay,
    val animProgress: Float,
)

/** Resolved active [LyricCue] paired with the active word index (`-1` if none). */
data class ActiveLyric(
    val cue: LyricCue,
    val wordIndex: Int,
)

/**
 * Pure, JVM-testable resolver for styled text overlays, entrance animation timing,
 * kinetic lyric word highlighting, and deterministic frame-cache signatures.
 */
object TextAndLyricResolver {

    const val ENTRANCE_ANIM_DURATION_US: Long = 250_000L
    const val ANIM_BUCKET_US: Long = 30_000L
    const val MIN_VISIBLE_OPACITY: Float = 0.001f

    fun resolveActiveTextOverlays(
        overlays: List<TextOverlay>,
        presentationTimeUs: Long,
    ): List<ActiveTextOverlay> {
        if (overlays.isEmpty()) return emptyList()
        return overlays
            .filter { overlay ->
                overlay.text.isNotBlank() &&
                    presentationTimeUs >= overlay.startUs &&
                    presentationTimeUs < overlay.endUs &&
                    overlay.opacity > MIN_VISIBLE_OPACITY
            }
            .sortedWith(compareBy<TextOverlay> { it.zIndex }.thenBy { it.id })
            .map { overlay ->
                ActiveTextOverlay(
                    overlay = overlay,
                    animProgress = computeEntranceProgress(
                        animation = overlay.animation,
                        elapsedUs = (presentationTimeUs - overlay.startUs).coerceAtLeast(0L),
                    ),
                )
            }
    }

    fun computeEntranceProgress(
        animation: TextAnimation,
        elapsedUs: Long,
    ): Float {
        if (animation == TextAnimation.NONE) return 1f
        if (elapsedUs >= ENTRANCE_ANIM_DURATION_US) return 1f
        val quantizedUs = (elapsedUs.coerceAtLeast(0L) / ANIM_BUCKET_US) * ANIM_BUCKET_US
        return (quantizedUs.toFloat() / ENTRANCE_ANIM_DURATION_US.toFloat()).coerceIn(0f, 1f)
    }

    fun resolveActiveLyric(
        cues: List<LyricCue>,
        presentationTimeUs: Long,
    ): ActiveLyric? {
        if (cues.isEmpty()) return null
        val cue = cues.firstOrNull { candidate ->
            candidate.text.isNotBlank() &&
                presentationTimeUs >= candidate.startUs &&
                presentationTimeUs < candidate.endUs
        } ?: return null

        val wordIndex = if (cue.words.isEmpty()) {
            -1
        } else {
            cue.words.indexOfFirst { word ->
                presentationTimeUs >= word.startUs && presentationTimeUs < word.endUs
            }
        }
        return ActiveLyric(cue = cue, wordIndex = wordIndex)
    }

    fun computeTextAndLyricSignature(
        activeTexts: List<ActiveTextOverlay>,
        activeLyric: ActiveLyric?,
        lyricStyle: LyricStyleConfig,
    ): String {
        if (activeTexts.isEmpty() && activeLyric == null) return ""
        val sb = StringBuilder(160)

        for (i in activeTexts.indices) {
            if (i > 0) sb.append('|')
            val item = activeTexts[i]
            val o = item.overlay
            sb.append("T:")
                .append(o.id).append(':')
                .append(o.text).append(':')
                .append(o.fontId).append(':')
                .append(fmt(o.fontSizeSp)).append(':')
                .append(o.colorArgb).append(':')
                .append(o.strokeColorArgb).append(':')
                .append(fmt(o.strokeWidthPx)).append(':')
                .append(o.backgroundColorArgb).append(':')
                .append(fmt(o.xNorm)).append(':')
                .append(fmt(o.yNorm)).append(':')
                .append(fmt(o.scale)).append(':')
                .append(fmt(o.rotationDegrees)).append(':')
                .append(fmt(o.opacity)).append(':')
                .append(o.animation.ordinal).append(':')
                .append(fmt(item.animProgress)).append(':')
                .append(o.zIndex)
        }

        if (activeLyric != null) {
            if (sb.isNotEmpty()) sb.append("||")
            sb.append("L:")
                .append(activeLyric.cue.id).append(':')
                .append(activeLyric.cue.text).append(':')
                .append(activeLyric.wordIndex).append(':')
                .append(lyricStyle.preset.ordinal).append(':')
                .append(lyricStyle.fontId).append(':')
                .append(fmt(lyricStyle.yNorm)).append(':')
                .append(fmt(lyricStyle.textSizeSp)).append(':')
                .append(lyricStyle.textColorArgb).append(':')
                .append(lyricStyle.highlightColorArgb)
        }

        return sb.toString()
    }

    private fun fmt(value: Float): String = String.format(Locale.US, "%.3f", value)
}
