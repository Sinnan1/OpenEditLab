package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.atTime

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
            .mapNotNull { layer ->
                if (layer.text.isBlank() || presentationTimeUs !in layer.startUs until layer.endUs) null
                else layer.atTime(presentationTimeUs).takeIf { it.opacity > MIN_VISIBLE_OPACITY }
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
            val sh = o.shadow
            val gl = o.glow
            val bg = o.background
            sb.append("T:")
                .append(o.id).append(':')
                .append(o.text).append(':')
                .append(o.fontId).append(':')
                .append(fmt(o.fontSizeSp)).append(':')
                .append(o.colorArgb).append(':')
                .append(o.strokeColorArgb).append(':')
                .append(fmt(o.strokeWidthPx)).append(':')
                .append(fmt(o.strokeOpacity)).append(':')
                .append(o.backgroundColorArgb).append(':')
                .append(fmt(o.xNorm)).append(':')
                .append(fmt(o.yNorm)).append(':')
                .append(fmt(o.scale)).append(':')
                .append(fmt(o.rotationDegrees)).append(':')
                .append(fmt(o.opacity)).append(':')
                .append(o.animation.ordinal).append(':')
                .append(fmt(item.animProgress)).append(':')
                .append(o.zIndex).append(':')
                .append(o.alignment.ordinal).append(':')
                .append(fmt(o.letterSpacingEm)).append(':')
                .append(fmt(o.lineSpacingMultiplier)).append(':')
                .append(o.isBold).append(':')
                .append(o.isItalic).append(':')
                .append(o.isUnderline).append(':')
                .append(o.textCase.ordinal).append(':')
                .append(fmt(o.curveAmount)).append(':')
                .append(sh.enabled).append(',').append(sh.colorArgb).append(',').append(fmt(sh.opacity)).append(',')
                .append(fmt(sh.blurRadius)).append(',').append(fmt(sh.distance)).append(',').append(fmt(sh.angleDegrees)).append(':')
                .append(gl.enabled).append(',').append(gl.colorArgb).append(',').append(fmt(gl.intensity)).append(',').append(fmt(gl.radius)).append(':')
                .append(bg.enabled).append(',').append(bg.colorArgb).append(',').append(fmt(bg.opacity)).append(',')
                .append(fmt(bg.cornerRadius)).append(',').append(fmt(bg.paddingH)).append(',').append(fmt(bg.paddingV))
        }

        if (activeLyric != null) {
            if (sb.isNotEmpty()) sb.append("||")
            val ls = lyricStyle.shadow
            val lg = lyricStyle.glow
            sb.append("L:")
                .append(activeLyric.cue.id).append(':')
                .append(activeLyric.cue.text).append(':')
                .append(activeLyric.cue.translatedText.orEmpty()).append(':')
                .append(activeLyric.wordIndex).append(':')
                .append(lyricStyle.preset.ordinal).append(':')
                .append(lyricStyle.displayMode.ordinal).append(':')
                .append(fmt(lyricStyle.translationFontScale)).append(':')
                .append(lyricStyle.translationColorArgb).append(':')
                .append(lyricStyle.fontId).append(':')
                .append(fmt(lyricStyle.yNorm)).append(':')
                .append(fmt(lyricStyle.textSizeSp)).append(':')
                .append(lyricStyle.textColorArgb).append(':')
                .append(lyricStyle.highlightColorArgb).append(':')
                .append(fmt(lyricStyle.strokeWidthPx)).append(':')
                .append(lyricStyle.strokeColorArgb).append(':')
                .append(fmt(lyricStyle.letterSpacingEm)).append(':')
                .append(ls.enabled).append(',').append(ls.colorArgb).append(',').append(fmt(ls.opacity)).append(',')
                .append(fmt(ls.blurRadius)).append(',').append(fmt(ls.distance)).append(',').append(fmt(ls.angleDegrees)).append(':')
                .append(lg.enabled).append(',').append(lg.colorArgb).append(',').append(fmt(lg.intensity)).append(',').append(fmt(lg.radius))
        }

        return sb.toString()
    }

    private fun fmt(value: Float): String = String.format(Locale.US, "%.3f", value)
}
