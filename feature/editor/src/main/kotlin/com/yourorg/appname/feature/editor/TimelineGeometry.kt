package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.VideoClip
import kotlin.math.abs

/** Layout geometry of a single video clip along the horizontal timeline axis. */
data class ClipLayout(
    val clip: VideoClip,
    val startUs: Long,
    val endUs: Long,
    val leftPx: Float,
    val widthPx: Float,
)

/** Which handle of a selected clip is currently being dragged. */
enum class TrimEdge {
    LEFT,
    RIGHT,
}

/** Transient clamped trim range computed during a handle drag gesture. */
data class TrimPreview(
    val trimStartUs: Long,
    val trimEndUs: Long,
)

/**
 * Pure timeline coordinate and trim-clamping math (zero Android or Compose dependencies).
 */
object TimelineGeometry {
    // A long song's visible handle can be minutes before its actual source end.
    fun audioTrimEdgeUs(
        clip: AudioClip, left: Boolean, deltaUs: Long, boundUs: Long,
        snap: (Long) -> Long,
    ): Long {
        val start = clip.timelineStartUs
        val end = start + clip.trimmedDurationUs
        val limit = if (boundUs > 0L) boundUs else Long.MAX_VALUE
        val visibleEnd = minOf(end, limit)
        val minimum = TimelineOperations.MIN_CLIP_DURATION_US
        if (visibleEnd - start < minimum) return if (left) clip.trimStartUs else clip.trimEndUs
        val origin = start - clip.trimStartUs
        val lower = if (left) maxOf(0L, origin) else start + minimum
        val upper = if (left) visibleEnd - minimum else minOf(limit, origin + clip.sourceDurationUs)
        val edge = if (left) start else visibleEnd
        val target = snap((edge + deltaUs).coerceIn(lower, upper)).coerceIn(lower, upper)
        // Preserve the hidden tail when the user returns to the original edge.
        if (!left && target == visibleEnd) return clip.trimEndUs
        return target - origin
    }

    internal fun shouldPreviewScrub(previousUs: Long?, nextUs: Long, elapsedMs: Long, precise: Boolean): Boolean {
        if (previousUs == null) return true
        val intervalMs = if (precise) 66L else 125L
        return previousUs != nextUs && elapsedMs >= intervalMs
    }

    // Keep a stable render window for a quarter-screen of scrolling in either direction.
    internal fun renderWindow(scrollPx: Int, viewportPx: Int): IntRange {
        val stride = (viewportPx / 4).coerceAtLeast(1)
        val center = scrollPx / stride * stride
        val radius = viewportPx / 2 + stride * 2
        return (center - radius).coerceAtLeast(0)..(center + radius)
    }

    internal fun visibleTiles(window: IntRange, left: Float, width: Float, count: Int): IntRange {
        if (width <= 0 || count <= 0 || left > window.last || left + width < window.first) {
            return IntRange.EMPTY
        }
        val tile = width / count
        val first = ((window.first - left) / tile).toInt().coerceIn(0, count - 1)
        val last = ((window.last - left) / tile).toInt().coerceIn(first, count - 1)
        return first..last
    }

    const val MIN_DP_PER_SEC: Float = 16f
    const val MAX_DP_PER_SEC: Float = 140f
    const val DEFAULT_DP_PER_SEC: Float = 48f
    const val DEFAULT_MIN_LABEL_SPACING_DP: Float = 64f

    private const val US_PER_SEC: Float = 1_000_000f
    private const val MIN_SAFE_PX_PER_SEC: Float = 1f

    private val RULER_STEP_CANDIDATES_US = longArrayOf(
        500_000L,    // 0.5s
        1_000_000L,  // 1s
        2_000_000L,  // 2s
        5_000_000L,  // 5s
        10_000_000L, // 10s
        15_000_000L, // 15s
        30_000_000L, // 30s
    )

    fun minPxPerSec(density: Float): Float = MIN_DP_PER_SEC * density.coerceAtLeast(1f)

    fun maxPxPerSec(density: Float): Float = MAX_DP_PER_SEC * density.coerceAtLeast(1f)

    fun defaultPxPerSec(density: Float): Float = DEFAULT_DP_PER_SEC * density.coerceAtLeast(1f)

    fun timeUsToPx(timeUs: Long, pxPerSec: Float): Float =
        (timeUs.coerceAtLeast(0L) / US_PER_SEC) * pxPerSec.coerceAtLeast(MIN_SAFE_PX_PER_SEC)

    fun pxToTimeUs(px: Float, pxPerSec: Float): Long {
        val safePxPerSec = pxPerSec.coerceAtLeast(MIN_SAFE_PX_PER_SEC)
        return ((px.coerceAtLeast(0f) / safePxPerSec) * US_PER_SEC).toLong()
    }

    /**
     * Selects the finest clean ruler interval whose pixel spacing meets [minLabelSpacingPx]
     * so timestamps never overlap on high-DPI displays.
     */
    fun computeRulerStepUs(
        pxPerSec: Float,
        minLabelSpacingPx: Float = DEFAULT_MIN_LABEL_SPACING_DP,
    ): Long {
        val requiredSpacing = minLabelSpacingPx.coerceAtLeast(1f)
        for (candidateUs in RULER_STEP_CANDIDATES_US) {
            if (timeUsToPx(candidateUs, pxPerSec) >= requiredSpacing) {
                return candidateUs
            }
        }
        return RULER_STEP_CANDIDATES_US.last()
    }

    /** Computes cumulative timeline offsets and pixel spans for every clip. */
    fun computeClipLayouts(
        clips: List<VideoClip>,
        pxPerSec: Float,
    ): List<ClipLayout> {
        var cursorUs = 0L
        return clips.map { clip ->
            val durationUs = clip.trimmedDurationUs
            val startUs = cursorUs
            val endUs = startUs + durationUs
            val leftPx = timeUsToPx(startUs, pxPerSec)
            val widthPx = timeUsToPx(durationUs, pxPerSec)
            cursorUs = endUs
            ClipLayout(
                clip = clip,
                startUs = startUs,
                endUs = endUs,
                leftPx = leftPx,
                widthPx = widthPx,
            )
        }
    }

    /**
     * Computes a clamped trim range while dragging either the left or right trim handle.
     */
    fun computeTrimPreview(
        clip: VideoClip,
        edge: TrimEdge,
        deltaUs: Long,
        minDurationUs: Long = TimelineOperations.MIN_CLIP_DURATION_US,
    ): TrimPreview {
        val sourceDurationUs = clip.sourceDurationUs.coerceAtLeast(0L)
        if (sourceDurationUs <= minDurationUs) {
            return TrimPreview(trimStartUs = 0L, trimEndUs = sourceDurationUs)
        }

        val currentStart = clip.trimStartUs.coerceIn(0L, sourceDurationUs)
        val currentEnd = clip.trimEndUs.coerceIn(currentStart, sourceDurationUs)

        return when (edge) {
            TrimEdge.LEFT -> {
                val maxStart = (currentEnd - minDurationUs).coerceAtLeast(0L)
                val newStart = (currentStart + deltaUs).coerceIn(0L, maxStart)
                TrimPreview(trimStartUs = newStart, trimEndUs = currentEnd)
            }

            TrimEdge.RIGHT -> {
                val minEnd = (currentStart + minDurationUs).coerceAtMost(sourceDurationUs)
                val newEnd = (currentEnd + deltaUs).coerceIn(minEnd, sourceDurationUs)
                TrimPreview(trimStartUs = currentStart, trimEndUs = newEnd)
            }
        }
    }

    /**
     * Timeline scrollable extent is bounded strictly by the main video track duration
     * so long auxiliary audio tracks or overflowing overlays never push the playhead
     * past the actual end of the composition.
     */
    fun computeTimelineBoundUs(videoTotalDurationUs: Long): Long =
        videoTotalDurationUs.coerceAtLeast(0L)

    /**
     * Clips an auxiliary layer span `[startUs, endUs]` to `[0L, timelineDurationUs]` for
     * timeline rendering matching `CompositionCompiler`'s duration clamping.
     * Returns `null` if the span lies entirely outside the timeline bounds.
     */
    fun clampSpanToTimeline(
        startUs: Long,
        endUs: Long,
        timelineDurationUs: Long,
    ): Pair<Long, Long>? {
        val safeBound = timelineDurationUs.coerceAtLeast(0L)
        if (safeBound <= 0L) return null
        if (startUs >= safeBound || endUs <= 0L) return null
        val clampedStart = startUs.coerceIn(0L, safeBound)
        val clampedEnd = endUs.coerceIn(clampedStart, safeBound)
        if (clampedEnd <= clampedStart) return null
        return clampedStart to clampedEnd
    }

    const val DEFAULT_BEAT_SNAP_THRESHOLD_US: Long = 60_000L

    /**
     * Converts source-relative [AudioClip.beatMarkersUs] into visible, sorted,
     * timeline-relative timestamps bounded strictly to `[0L, maxTimelineDurationUs]`.
     */
    fun resolveTimelineBeatMarkersUs(
        audioClips: List<AudioClip>,
        maxTimelineDurationUs: Long,
    ): List<Long> {
        val safeBound = maxTimelineDurationUs.coerceAtLeast(0L)
        if (audioClips.isEmpty() || safeBound <= 0L) return emptyList()
        val result = ArrayList<Long>()
        for (clip in audioClips) {
            if (clip.beatMarkersUs.isEmpty()) continue
            val clipEndSource = clip.trimEndUs.coerceAtLeast(clip.trimStartUs)
            for (sourceUs in clip.beatMarkersUs) {
                if (sourceUs in clip.trimStartUs..clipEndSource) {
                    val timelineUs = clip.timelineStartUs + (sourceUs - clip.trimStartUs)
                    if (timelineUs in 0L..safeBound) {
                        result.add(timelineUs)
                    }
                }
            }
        }
        return result.sorted()
    }

    /** Returns the nearest beat marker timestamp within [snapThresholdUs], or `null` if none. */
    fun snapToNearestBeatUs(
        targetUs: Long,
        beatMarkersUs: List<Long>,
        snapThresholdUs: Long = DEFAULT_BEAT_SNAP_THRESHOLD_US,
    ): Long? {
        if (beatMarkersUs.isEmpty() || snapThresholdUs <= 0L) return null
        var bestMarker: Long? = null
        var bestDist = Long.MAX_VALUE
        for (marker in beatMarkersUs) {
            val dist = abs(marker - targetUs)
            if (dist <= snapThresholdUs && dist < bestDist) {
                bestDist = dist
                bestMarker = marker
            }
        }
        return bestMarker
    }
}
