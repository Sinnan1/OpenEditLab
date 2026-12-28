package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineSnapEngineTest {

    private fun sampleProject(): Project = Project(
        id = "p1",
        name = "Snap Test",
        createdAtEpochMs = 0L,
        updatedAtEpochMs = 0L,
        videoClips = listOf(
            VideoClip(id = "v1", sourceUri = "file:///v1.mp4", sourceDurationUs = 4_000_000L, trimEndUs = 4_000_000L),
            VideoClip(id = "v2", sourceUri = "file:///v2.mp4", sourceDurationUs = 4_000_000L, trimEndUs = 4_000_000L),
        ),
        imageOverlays = listOf(
            ImageOverlay(id = "img1", sourceUri = "file:///i.png", startUs = 1_000_000L, endUs = 2_500_000L),
        ),
        textOverlays = listOf(
            TextOverlay(id = "txt1", text = "Title", startUs = 3_000_000L, endUs = 5_000_000L),
        ),
        lyricCues = listOf(
            LyricCue(id = "cue1", text = "Line", startUs = 5_500_000L, endUs = 7_000_000L),
        ),
        audioClips = listOf(
            AudioClip(
                id = "aud1",
                sourceUri = "file:///a.m4a",
                sourceDurationUs = 10_000_000L,
                timelineStartUs = 0L,
                trimStartUs = 0L,
                trimEndUs = 10_000_000L,
                beatMarkersUs = listOf(1_500_000L, 6_000_000L),
            ),
        ),
    )

    @Test
    fun zoomAwareThresholdShrinksWhenZoomedInAndClampsBounds() {
        val zoomedOut = TimelineSnapEngine.computeZoomAwareSnapThresholdUs(pixelsPerSecond = 16f, density = 1f)
        val zoomedMid = TimelineSnapEngine.computeZoomAwareSnapThresholdUs(pixelsPerSecond = 100f, density = 1f)
        val zoomedIn = TimelineSnapEngine.computeZoomAwareSnapThresholdUs(pixelsPerSecond = 600f, density = 1f)

        assertEquals(TimelineSnapEngine.MAX_SNAP_THRESHOLD_US, zoomedOut)
        assertEquals(100_000L, zoomedMid)
        assertEquals(TimelineSnapEngine.MIN_SNAP_THRESHOLD_US, zoomedIn)
        assertTrue(zoomedIn < zoomedMid && zoomedMid < zoomedOut)
    }

    @Test
    fun collectSnapAnchorsIncludesAllKindsAndHonorsExclusions() {
        val project = sampleProject()
        val all = TimelineSnapEngine.collectSnapAnchors(
            project = project,
            playheadUs = 2_000_000L,
            excludePlayhead = false,
            excludeLayerId = "txt1",
        )

        assertTrue(all.any { it.kind == SnapAnchorKind.VIDEO_CUT && it.timestampUs == 4_000_000L })
        assertTrue(all.any { it.kind == SnapAnchorKind.CTI && it.timestampUs == 2_000_000L })
        assertTrue(all.any { it.kind == SnapAnchorKind.LAYER_EDGE && it.timestampUs == 1_000_000L })
        assertTrue(all.any { it.kind == SnapAnchorKind.BEAT_MARKER && it.timestampUs == 1_500_000L })
        // Excluded txt1 edges (3s and 5s) must not appear
        assertTrue(all.none { it.kind == SnapAnchorKind.LAYER_EDGE && it.timestampUs == 3_000_000L })
        assertTrue(all.none { it.kind == SnapAnchorKind.LAYER_EDGE && it.timestampUs == 5_000_000L })

        val noCti = TimelineSnapEngine.collectSnapAnchors(
            project = project,
            playheadUs = 2_000_000L,
            excludePlayhead = true,
        )
        assertTrue(noCti.none { it.kind == SnapAnchorKind.CTI })
    }

    @Test
    fun snapSingleEdgeRespectsThresholdAndPriorityOnTies() {
        val anchors = listOf(
            SnapAnchor(2_000_000L, SnapAnchorKind.LAYER_EDGE),
            SnapAnchor(2_000_000L, SnapAnchorKind.BEAT_MARKER),
            SnapAnchor(2_000_000L, SnapAnchorKind.VIDEO_CUT),
            SnapAnchor(2_000_000L, SnapAnchorKind.CTI),
        )

        val snapped = TimelineSnapEngine.snapSingleEdge(2_040_000L, anchors, thresholdUs = 60_000L)
        assertEquals(2_000_000L, snapped.snappedUs)
        assertNotNull(snapped.anchor)
        assertEquals(SnapAnchorKind.CTI, snapped.anchor!!.kind)

        val noSnap = TimelineSnapEngine.snapSingleEdge(2_200_000L, anchors, thresholdUs = 60_000L)
        assertEquals(2_200_000L, noSnap.snappedUs)
        assertNull(noSnap.anchor)
    }

    @Test
    fun snapSpanMoveSnapsCloserLeadingOrTrailingEdge() {
        val anchors = listOf(
            SnapAnchor(1_000_000L, SnapAnchorKind.VIDEO_CUT),
            SnapAnchor(5_000_000L, SnapAnchorKind.BEAT_MARKER),
        )

        // Leading edge closer to 1.0s (dist 30ms vs trailing far away)
        val leadResult = TimelineSnapEngine.snapSpanMove(
            rawStartUs = 1_030_000L,
            durationUs = 2_000_000L,
            anchors = anchors,
            thresholdUs = 80_000L,
        )
        assertEquals(1_000_000L, leadResult.snappedUs)
        assertEquals(SnapAnchorKind.VIDEO_CUT, leadResult.anchor?.kind)

        // Trailing edge closer to 5.0s (start 2.98s -> end 4.98s, dist 20ms)
        val trailResult = TimelineSnapEngine.snapSpanMove(
            rawStartUs = 2_980_000L,
            durationUs = 2_000_000L,
            anchors = anchors,
            thresholdUs = 80_000L,
        )
        assertEquals(3_000_000L, trailResult.snappedUs)
        assertEquals(SnapAnchorKind.BEAT_MARKER, trailResult.anchor?.kind)
    }
}
