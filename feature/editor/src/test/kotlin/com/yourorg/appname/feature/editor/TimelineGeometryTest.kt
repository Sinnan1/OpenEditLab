package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineGeometryTest {

    private fun clip(
        id: String,
        sourceDurationUs: Long = 5_000_000L,
        trimStartUs: Long = 0L,
        trimEndUs: Long = sourceDurationUs,
    ): VideoClip = VideoClip(
        id = id,
        sourceUri = "file:///$id.mp4",
        sourceDurationUs = sourceDurationUs,
        trimStartUs = trimStartUs,
        trimEndUs = trimEndUs,
    )

    @Test
    fun timeAndPixelConversionsRoundTrip() {
        val pxPerSec = TimelineGeometry.DEFAULT_PX_PER_SEC
        val timesUs = listOf(0L, 500_000L, 1_250_000L, 10_000_000L)

        for (timeUs in timesUs) {
            val px = TimelineGeometry.timeUsToPx(timeUs, pxPerSec)
            val roundTripUs = TimelineGeometry.pxToTimeUs(px, pxPerSec)
            assertEquals(timeUs.toDouble(), roundTripUs.toDouble(), 2.0)
        }
        assertEquals(0f, TimelineGeometry.timeUsToPx(-500_000L, pxPerSec))
        assertEquals(0L, TimelineGeometry.pxToTimeUs(-100f, pxPerSec))
    }

    @Test
    fun computeRulerStepAdaptsAcrossZoomLevels() {
        assertEquals(500_000L, TimelineGeometry.computeRulerStepUs(TimelineGeometry.MAX_PX_PER_SEC))
        assertEquals(500_000L, TimelineGeometry.computeRulerStepUs(128f))
        assertEquals(1_000_000L, TimelineGeometry.computeRulerStepUs(64f))
        assertEquals(2_000_000L, TimelineGeometry.computeRulerStepUs(32f))
        assertEquals(5_000_000L, TimelineGeometry.computeRulerStepUs(TimelineGeometry.MIN_PX_PER_SEC))

        // Every chosen interval must satisfy spacing to prevent label overlap
        for (pxPerSec in listOf(24f, 32f, 48f, 64f, 128f, 240f)) {
            val step = TimelineGeometry.computeRulerStepUs(pxPerSec)
            assertTrue(TimelineGeometry.timeUsToPx(step, pxPerSec) >= 64f)
        }
    }

    @Test
    fun computeClipLayoutsProducesCumulativeOffsets() {
        val c1 = clip("c1", sourceDurationUs = 4_000_000L, trimStartUs = 1_000_000L, trimEndUs = 3_000_000L)
        val c2 = clip("c2", sourceDurationUs = 1_500_000L)
        val layouts = TimelineGeometry.computeClipLayouts(listOf(c1, c2), pxPerSec = 100f)

        assertEquals(2, layouts.size)
        assertEquals(0L, layouts[0].startUs)
        assertEquals(2_000_000L, layouts[0].endUs)
        assertEquals(0f, layouts[0].leftPx)
        assertEquals(200f, layouts[0].widthPx)

        assertEquals(2_000_000L, layouts[1].startUs)
        assertEquals(3_500_000L, layouts[1].endUs)
        assertEquals(200f, layouts[1].leftPx)
        assertEquals(150f, layouts[1].widthPx)
    }

    @Test
    fun computeTrimPreviewClampsBoundsAndMinDuration() {
        val c = clip("c1", sourceDurationUs = 2_000_000L, trimStartUs = 500_000L, trimEndUs = 1_500_000L)

        // Left handle dragged past 0
        val leftClampedZero = TimelineGeometry.computeTrimPreview(c, TrimEdge.LEFT, deltaUs = -900_000L)
        assertEquals(0L, leftClampedZero.trimStartUs)
        assertEquals(1_500_000L, leftClampedZero.trimEndUs)

        // Left handle dragged past right handle minus MIN_CLIP_DURATION_US
        val leftClampedMin = TimelineGeometry.computeTrimPreview(c, TrimEdge.LEFT, deltaUs = 950_000L)
        assertEquals(1_500_000L - TimelineOperations.MIN_CLIP_DURATION_US, leftClampedMin.trimStartUs)
        assertEquals(1_500_000L, leftClampedMin.trimEndUs)

        // Right handle dragged past sourceDurationUs
        val rightClampedMax = TimelineGeometry.computeTrimPreview(c, TrimEdge.RIGHT, deltaUs = 1_000_000L)
        assertEquals(500_000L, rightClampedMax.trimStartUs)
        assertEquals(2_000_000L, rightClampedMax.trimEndUs)

        // Right handle dragged before left handle plus MIN_CLIP_DURATION_US
        val rightClampedMin = TimelineGeometry.computeTrimPreview(c, TrimEdge.RIGHT, deltaUs = -950_000L)
        assertEquals(500_000L, rightClampedMin.trimStartUs)
        assertEquals(500_000L + TimelineOperations.MIN_CLIP_DURATION_US, rightClampedMin.trimEndUs)
    }
}
