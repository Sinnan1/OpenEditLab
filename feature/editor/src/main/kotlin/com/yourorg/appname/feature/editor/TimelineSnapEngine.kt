package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.Project
import kotlin.math.abs

/** Anchor categories for CapCut-style magnetic timeline snapping. */
enum class SnapAnchorKind(val priority: Int) {
    CTI(4),
    VIDEO_CUT(3),
    BEAT_MARKER(2),
    LAYER_EDGE(1),
}

/** A single magnetic snap target along the horizontal timeline axis. */
data class SnapAnchor(
    val timestampUs: Long,
    val kind: SnapAnchorKind,
)

/** Output of a snap query: adjusted timestamp plus the matched anchor (or `null`). */
data class SnapResult(
    val snappedUs: Long,
    val anchor: SnapAnchor?,
)

/**
 * Pure-Kotlin magnetic snapping engine (zero Android/Compose dependencies).
 */
object TimelineSnapEngine {
    internal class DragTargets(private val project: Project) {
        private var excluded: String? = null
        private var playhead: Long? = null
        private var cached: List<SnapAnchor>? = null

        fun get(id: String?, position: Long?): List<SnapAnchor> {
            if (excluded == id && playhead == position) cached?.let { return it }
            excluded = id
            playhead = position
            return collectSnapAnchors(project, position ?: 0L, position == null, id).also { cached = it }
        }
    }

    const val MIN_SNAP_THRESHOLD_US: Long = 25_000L
    const val MAX_SNAP_THRESHOLD_US: Long = 250_000L
    const val DEFAULT_SNAP_THRESHOLD_DP: Float = 10f
    const val MAX_SCRUB_SNAP_VELOCITY_DP_PER_SEC: Float = 280f

    /**
     * Converts a visual snap distance ([thresholdDp]) at the active zoom level ([pixelsPerSecond])
     * into microseconds, clamped cleanly to `[25ms, 250ms]`.
     */
    fun computeZoomAwareSnapThresholdUs(
        pixelsPerSecond: Float,
        density: Float = 1f,
        thresholdDp: Float = DEFAULT_SNAP_THRESHOLD_DP,
    ): Long {
        val safePxPerSec = pixelsPerSecond.coerceAtLeast(1f)
        val thresholdPx = thresholdDp.coerceAtLeast(1f) * density.coerceAtLeast(0.5f)
        val rawUs = ((thresholdPx / safePxPerSec) * 1_000_000f).toLong()
        return rawUs.coerceIn(MIN_SNAP_THRESHOLD_US, MAX_SNAP_THRESHOLD_US)
    }

    /**
     * Collects all active magnetic anchors across video cuts, CTI playhead, secondary layer edges,
     * and visible beat markers while honoring [excludePlayhead] and [excludeLayerId].
     */
    fun collectSnapAnchors(
        project: Project,
        playheadUs: Long,
        excludePlayhead: Boolean = false,
        excludeLayerId: String? = null,
    ): List<SnapAnchor> {
        val totalDurationUs = project.totalDurationUs.coerceAtLeast(0L)
        val anchors = ArrayList<SnapAnchor>(32)

        // 1. Video cuts (0, every clip boundary, total duration)
        anchors.add(SnapAnchor(0L, SnapAnchorKind.VIDEO_CUT))
        var cursorUs = 0L
        for (clip in project.videoClips) {
            cursorUs += clip.trimmedDurationUs
            anchors.add(SnapAnchor(cursorUs, SnapAnchorKind.VIDEO_CUT))
        }
        if (totalDurationUs > 0L && totalDurationUs != cursorUs) {
            anchors.add(SnapAnchor(totalDurationUs, SnapAnchorKind.VIDEO_CUT))
        }

        // 2. Playhead (CTI)
        if (!excludePlayhead && playheadUs >= 0L) {
            anchors.add(SnapAnchor(playheadUs, SnapAnchorKind.CTI))
        }

        // 3. Secondary layer edges
        for (img in project.imageOverlays) {
            if (img.id == excludeLayerId) continue
            anchors.add(SnapAnchor(img.startUs.coerceAtLeast(0L), SnapAnchorKind.LAYER_EDGE))
            anchors.add(SnapAnchor(img.endUs.coerceAtLeast(0L), SnapAnchorKind.LAYER_EDGE))
        }
        for (txt in project.textOverlays) {
            if (txt.id == excludeLayerId) continue
            anchors.add(SnapAnchor(txt.startUs.coerceAtLeast(0L), SnapAnchorKind.LAYER_EDGE))
            anchors.add(SnapAnchor(txt.endUs.coerceAtLeast(0L), SnapAnchorKind.LAYER_EDGE))
        }
        for (cue in project.lyricCues) {
            if (cue.id == excludeLayerId) continue
            anchors.add(SnapAnchor(cue.startUs.coerceAtLeast(0L), SnapAnchorKind.LAYER_EDGE))
            anchors.add(SnapAnchor(cue.endUs.coerceAtLeast(0L), SnapAnchorKind.LAYER_EDGE))
        }
        for (audio in project.audioClips) {
            if (audio.id == excludeLayerId) continue
            val startUs = audio.timelineStartUs.coerceAtLeast(0L)
            val endUs = if (totalDurationUs > 0L) {
                audio.timelineEndUs.coerceAtMost(totalDurationUs)
            } else {
                audio.timelineEndUs
            }.coerceAtLeast(startUs)
            anchors.add(SnapAnchor(startUs, SnapAnchorKind.LAYER_EDGE))
            anchors.add(SnapAnchor(endUs, SnapAnchorKind.LAYER_EDGE))
        }

        // 4. Visible yellow beat markers
        val beats = TimelineGeometry.resolveTimelineBeatMarkersUs(project.audioClips, totalDurationUs)
        for (beatUs in beats) {
            anchors.add(SnapAnchor(beatUs, SnapAnchorKind.BEAT_MARKER))
        }

        return anchors
    }

    /**
     * Finds the closest anchor within [thresholdUs]. On exact distance ties, prefers
     * `CTI > VIDEO_CUT > BEAT_MARKER > LAYER_EDGE`.
     */
    fun snapSingleEdge(
        rawUs: Long,
        anchors: List<SnapAnchor>,
        thresholdUs: Long,
        held: SnapAnchor? = null,
    ): SnapResult {
        if (anchors.isEmpty() || thresholdUs <= 0L) {
            return SnapResult(rawUs, null)
        }
        // Release slightly farther out than acquisition to avoid flicker near a cut.
        if (held != null && held in anchors && abs(held.timestampUs - rawUs) <= thresholdUs * 5 / 4) {
            return SnapResult(held.timestampUs, held)
        }
        var bestAnchor: SnapAnchor? = null
        var bestDist = Long.MAX_VALUE

        for (anchor in anchors) {
            val dist = abs(anchor.timestampUs - rawUs)
            if (dist > thresholdUs) continue
            val isBetter = dist < bestDist ||
                (dist == bestDist && anchor.kind.priority > (bestAnchor?.kind?.priority ?: -1))
            if (isBetter) {
                bestDist = dist
                bestAnchor = anchor
            }
        }

        return if (bestAnchor != null) {
            SnapResult(bestAnchor.timestampUs, bestAnchor)
        } else {
            SnapResult(rawUs, null)
        }
    }

    /**
     * Evaluates snapping BOTH leading edge (`rawStartUs`) and trailing edge
     * (`rawStartUs + durationUs`) against [anchors], returning the closer valid snap
     * adjusted to a non-negative leading start timestamp.
     */
    fun snapSpanMove(
        rawStartUs: Long,
        durationUs: Long,
        anchors: List<SnapAnchor>,
        thresholdUs: Long,
        held: SnapAnchor? = null,
    ): SnapResult {
        val safeRawStart = rawStartUs.coerceAtLeast(0L)
        val safeDuration = durationUs.coerceAtLeast(0L)
        if (anchors.isEmpty() || thresholdUs <= 0L) {
            return SnapResult(safeRawStart, null)
        }

        if (held != null && held in anchors) {
            val trailingStart = held.timestampUs - safeDuration
            val nearest = if (trailingStart >= 0 && abs(trailingStart - safeRawStart) <
                abs(held.timestampUs - safeRawStart)) trailingStart else held.timestampUs
            if (abs(nearest - safeRawStart) <= thresholdUs * 5 / 4) return SnapResult(nearest, held)
        }
        val leadingSnap = snapSingleEdge(safeRawStart, anchors, thresholdUs)
        val rawEnd = safeRawStart + safeDuration
        val trailingSnap = snapSingleEdge(rawEnd, anchors, thresholdUs)

        val leadAnchor = leadingSnap.anchor
        val trailAnchor = trailingSnap.anchor?.takeIf { it.timestampUs >= safeDuration }

        return when {
            leadAnchor == null && trailAnchor == null -> SnapResult(safeRawStart, null)
            leadAnchor != null && trailAnchor == null -> SnapResult(leadingSnap.snappedUs.coerceAtLeast(0L), leadAnchor)
            leadAnchor == null && trailAnchor != null -> {
                val adjustedStart = (trailingSnap.snappedUs - safeDuration).coerceAtLeast(0L)
                SnapResult(adjustedStart, trailAnchor)
            }
            else -> {
                val leadDist = abs(leadAnchor!!.timestampUs - safeRawStart)
                val trailDist = abs(trailAnchor!!.timestampUs - rawEnd)
                val preferTrail = trailDist < leadDist ||
                    (trailDist == leadDist && trailAnchor.kind.priority > leadAnchor.kind.priority)
                if (preferTrail) {
                    val adjustedStart = (trailingSnap.snappedUs - safeDuration).coerceAtLeast(0L)
                    SnapResult(adjustedStart, trailAnchor)
                } else {
                    SnapResult(leadingSnap.snappedUs.coerceAtLeast(0L), leadAnchor)
                }
            }
        }
    }
}
