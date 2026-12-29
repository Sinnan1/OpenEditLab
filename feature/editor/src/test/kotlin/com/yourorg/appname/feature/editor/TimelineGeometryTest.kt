package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineGeometryTest {
    @Test
    fun scrubPreviewSkipsRepeatedSnapPointsAndCoalescesFastSwipes() {
        assertTrue(TimelineGeometry.shouldPreviewScrub(null, 0, 0, false))
        assertTrue(!TimelineGeometry.shouldPreviewScrub(42, 42, 500, true))
        assertTrue(!TimelineGeometry.shouldPreviewScrub(42, 99, 80, false))
        assertTrue(TimelineGeometry.shouldPreviewScrub(42, 99, 80, true))
        assertTrue(TimelineGeometry.shouldPreviewScrub(42, 99, 125, false))
    }

    @Test
    fun longClipDecodesOnlyNearbyTiles() {
        val window = TimelineGeometry.renderWindow(7200, 400)
        assertEquals(window, TimelineGeometry.renderWindow(7299, 400))
        assertEquals(170..190, TimelineGeometry.visibleTiles(window, 0f, 14400f, 360))
        assertTrue(TimelineGeometry.visibleTiles(window, 9000f, 500f, 10).isEmpty())
        assertEquals(0..0, TimelineGeometry.visibleTiles(window, 7000f, 20f, 1))
    }

    @Test
    fun renderWindowCoversViewportAcrossBucketBoundaries() {
        for (scroll in 0..2500) {
            val window = TimelineGeometry.renderWindow(scroll, 393)
            assertTrue((scroll - 197).coerceAtLeast(0) in window)
            assertTrue(scroll + 197 in window)
        }
    }


    @Test
    fun waveformPreservesNegativeTransientsAndPartialBins() {
        val pcm = FloatArray(321)
        pcm[159] = -.85f
        pcm[160] = .15f
        pcm[320] = 2f
        assertEquals(listOf(.85f,.15f,1f), waveformPeaks(pcm).toList())
        assertTrue(waveformPeaks(floatArrayOf()).isEmpty())
    }

    @Test
    fun waveformWindowsRespectTrimAndExcludeOffscreenChunks() {
        assertEquals(0L..0L, waveformWindows(0,16_000_000,4_000_000,4_000_000))
        assertEquals(1L..2L, waveformWindows(8_000_000,17_000_000,16_000_000,9_000_000))
        assertTrue(waveformWindows(0,2_000_000,6_000_000,1_000_000).isEmpty())
    }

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
        val pxPerSec = TimelineGeometry.defaultPxPerSec(density = 3f)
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
    fun computeRulerStepAdaptsAcrossZoomLevelsAndHighDpi() {
        // 1x density baseline
        assertEquals(500_000L, TimelineGeometry.computeRulerStepUs(140f, minLabelSpacingPx = 64f))
        assertEquals(2_000_000L, TimelineGeometry.computeRulerStepUs(48f, minLabelSpacingPx = 64f))
        assertEquals(5_000_000L, TimelineGeometry.computeRulerStepUs(16f, minLabelSpacingPx = 64f))

        // 3x high-DPI display (e.g. Xiaomi 13): minLabelSpacingPx = 64dp * 3 = 192px
        val highDensity = 3f
        val minSpacingPx = TimelineGeometry.DEFAULT_MIN_LABEL_SPACING_DP * highDensity
        val minPx = TimelineGeometry.minPxPerSec(highDensity)     // 48px/s
        val defaultPx = TimelineGeometry.defaultPxPerSec(highDensity) // 144px/s
        val maxPx = TimelineGeometry.maxPxPerSec(highDensity)     // 420px/s

        assertEquals(5_000_000L, TimelineGeometry.computeRulerStepUs(minPx, minSpacingPx))
        assertEquals(2_000_000L, TimelineGeometry.computeRulerStepUs(defaultPx, minSpacingPx))
        assertEquals(500_000L, TimelineGeometry.computeRulerStepUs(maxPx, minSpacingPx))

        for (pxPerSec in listOf(minPx, defaultPx, maxPx)) {
            val step = TimelineGeometry.computeRulerStepUs(pxPerSec, minSpacingPx)
            assertTrue(TimelineGeometry.timeUsToPx(step, pxPerSec) >= minSpacingPx)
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

    @Test
    fun timelineBoundsStayClampedToVideoDurationEvenWithLongAudioTrack() {
        val videoDurationUs = 11_600_000L // 11.6s video
        val longAudioEndUs = 285_000_000L // 285s audio track

        val boundUs = TimelineGeometry.computeTimelineBoundUs(videoDurationUs)
        assertEquals(videoDurationUs, boundUs)

        // Long audio starting at 0s is clipped visually to [0, 11.6s]
        assertEquals(
            0L to 11_600_000L,
            TimelineGeometry.clampSpanToTimeline(0L, longAudioEndUs, boundUs),
        )
        // Audio starting at 5s is clipped to [5s, 11.6s]
        assertEquals(
            5_000_000L to 11_600_000L,
            TimelineGeometry.clampSpanToTimeline(5_000_000L, longAudioEndUs, boundUs),
        )
        // Overlay wholly past end returns null
        assertEquals(
            null,
            TimelineGeometry.clampSpanToTimeline(12_000_000L, 15_000_000L, boundUs),
        )
    }

    @Test
    fun resolvesVisibleBeatMarkersAfterSlipAndMoveAndSnapsWithinThreshold() {
        val audio = AudioClip(
            id = "a1",
            sourceUri = "file:///song.m4a",
            sourceDurationUs = 60_000_000L,
            timelineStartUs = 1_000_000L,
            trimStartUs = 10_000_000L,
            trimEndUs = 25_000_000L,
            beatMarkersUs = listOf(
                9_500_000L,  // before trimStart -> hidden
                10_500_000L, // -> timeline 1.5s
                12_000_000L, // -> timeline 3.0s
                22_000_000L, // -> timeline 13.0s (past 10s video end -> clipped)
            ),
        )

        val resolved = TimelineGeometry.resolveTimelineBeatMarkersUs(
            audioClips = listOf(audio),
            maxTimelineDurationUs = 10_000_000L,
        )
        assertEquals(listOf(1_500_000L, 3_000_000L), resolved)

        // Magnetic snap within 60ms
        assertEquals(1_500_000L, TimelineGeometry.snapToNearestBeatUs(1_545_000L, resolved))
        assertEquals(3_000_000L, TimelineGeometry.snapToNearestBeatUs(2_940_000L, resolved))
        // Outside 60ms -> null
        assertEquals(null, TimelineGeometry.snapToNearestBeatUs(1_600_000L, resolved))
    }
}
