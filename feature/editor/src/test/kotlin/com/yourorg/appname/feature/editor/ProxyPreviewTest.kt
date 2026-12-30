package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.*
import org.junit.Assert.*
import org.junit.Test

class ProxyPreviewTest {
    private val first = VideoClip("first", "original", 8_000_000, 1_000_000, 3_000_000, width = 640, height = 360)
    private val second = first.copy(id = "second", trimStartUs = 5_000_000, trimEndUs = 7_000_000)
    private val project = Project(id = "test", name = "test", createdAtEpochMs = 0, updatedAtEpochMs = 0,
        videoClips = listOf(first, second))
    private val files = mapOf("original" to "proxy")

    @Test fun reuseOnlyOutsideBothOldAndNewOverlaySpans() {
        val layer = ImageOverlay("a", "photo", startUs = 100, endUs = 300)
        val old = project.copy(imageOverlays = listOf(layer))
        val moved = old.copy(imageOverlays = listOf(layer.copy(startUs = 500, endUs = 700)))
        val keep = reusableSamples(old, moved)
        assertTrue(keep(99))
        assertFalse(keep(100))
        assertTrue(keep(300))
        assertFalse(keep(699))
        assertTrue(keep(700))
        assertFalse(reusableSamples(old, old.copy(imageOverlays = listOf(layer.copy(xNorm = .7f))))(200))
        assertFalse(reusableSamples(old, project)(200))
        assertFalse(reusableSamples(project, old)(200))
    }

    @Test fun changesThatAffectTheWholeCanvasDiscardAllSamples() {
        assertFalse(reusableSamples(project, project.copy(videoClips = listOf(second)))(0))
        assertFalse(reusableSamples(project, project.copy(aspectRatio = AspectRatio.SQUARE_1_1))(0))
        val title = TextOverlay("a", "Title", 50, 90)
        val keep = reusableSamples(project, project.copy(textOverlays = listOf(title)))
        assertTrue(keep(49))
        assertFalse(keep(50))
        assertTrue(keep(90))
    }

    @Test fun pausedRetryCannotInterruptNewGestureOrPlayback() {
        assertTrue(needsOverlaySeek(false, false, false, 500, 500))
        assertFalse(needsOverlaySeek(true, false, false, 500, 500))
        assertFalse(needsOverlaySeek(false, true, false, 500, 500))
        assertFalse(needsOverlaySeek(false, false, true, 500, 500))
        assertFalse(needsOverlaySeek(false, false, false, 500, 600))
    }

    @Test fun previewCopyPreservesTimingAndOriginalMedia() {
        val preview = project.previewCopy(files)
        assertEquals(project.totalDurationUs, preview.totalDurationUs)
        assertEquals(second.copy(sourceUri = "proxy"), preview.videoClips[1])
        assertEquals("original", project.videoClips[1].sourceUri)
        assertSame(project, project.previewCopy(emptyMap()))
    }

    @Test fun mapsCutToNextTrimWithoutSamplingBeyondClip() {
        val layers = project.scrubLayers(files, 144, 256)!!
        assertEquals(1_000_000L, layers[0].videoTimeUs(0))
        assertNull(layers[0].videoTimeUs(2_000_000))
        assertEquals(5_000_000L, layers[1].videoTimeUs(2_000_000))
        assertNull(layers[1].videoTimeUs(4_000_000))
        assertEquals("proxy", layers[1].sourceUri)
    }

    @Test fun neverCoverAdjustedPreviewWithRawFrame() {
        val edited = first.copy(adjustments = AdjustmentParams(exposure = 0.5f))
        assertNull(project.copy(videoClips = listOf(edited)).scrubLayers(files, 144, 256))
        assertNull(project.scrubLayers(emptyMap(), 144, 256))
    }

    @Test fun prefetchStaysBoundedAndCoversBothDirections() {
        val samples = scrubOrder(200, 400)
        assertEquals(150, samples.distinct().size)
        assertEquals(200L, samples.first())
        assertEquals((0L..5L).toSet(), scrubOrder(4, 5).toSet())
    }
    @Test fun pictureInPictureUsesItsOwnProxyAndRetainsSourceTrim() {
        val pip = ImageOverlay(id = "pip", sourceUri = "second-video", startUs = 500_000,
            endUs = 3_000_000, video = OverlayVideo(7_000_000, 360, 640, trimStartUs = 2_000_000))
        val layered = project.copy(imageOverlays = listOf(pip))
        val cached = layered.scrubLayers(files + ("second-video" to "pip-proxy"), 144, 256)!!
        assertEquals("pip-proxy", cached.last().sourceUri)
        assertEquals(2_500_000L, cached.last().videoTimeUs(1_000_000))
        assertEquals("second-video", layered.imageOverlays.single().sourceUri)
        val masked = pip.copy(style = OverlayStyle(mask = MaskShape.CIRCLE))
        assertNull(layered.copy(imageOverlays = listOf(masked)).scrubLayers(files, 144, 256))
    }
    @Test fun cacheIncludesCutsBetweenRegularSamples() {
        val times = ScrubTimes(project.copy(videoClips = listOf(first.copy(trimEndUs = 2_950_000), second)))
        assertEquals(listOf(1_800_000L, 1_950_000L), times.samples(9))
        assertEquals(1_800_000L, times.at(1_949_999))
        assertEquals(1_950_000L, times.at(1_950_000))
        assertEquals(2_000_000L, times.at(2_050_000))
    }
}
