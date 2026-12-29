package com.yourorg.appname.core.engine

import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.*
import org.junit.Test

class PreviewQualityTest {
    private fun budget(quality: PreviewQuality = PreviewQuality.AUTO, small: Boolean = false,
                       strong: Boolean = false, low: Boolean = false, hot: Boolean = false,
                       slow: Boolean = false, saver: Boolean = false) =
        previewBudget(quality, small, strong, low, hot, slow, saver)

    @Test fun autoRespondsToDeviceAndLoad() {
        assertEquals(540, budget().edge)
        assertEquals(720, budget(strong = true).edge)
        assertEquals(360, budget(strong = true, slow = true).edge)
        assertEquals(360, budget(saver = true).edge)
        assertEquals(360, budget(small = true).edge)
        assertEquals(8, budget(small = true).cacheMb)
    }

    @Test fun manualQualityStillLimitsBackgroundWorkUnderPressure() {
        assertEquals(360, budget(PreviewQuality.PERFORMANCE, strong = true).edge)
        assertEquals(540, budget(PreviewQuality.BALANCED, slow = true).edge)
        val high = budget(PreviewQuality.HIGH, low = true)
        assertEquals(720, high.edge)
        assertEquals(0, high.cacheMb)
        assertFalse(high.allowBackgroundWork)
        assertFalse(budget(hot = true).allowBackgroundWork)
    }

    @Test fun projectTimeSurvivesTrimAndSplit() {
        val clip = VideoClip("a", "source", 9_000_000, 2_000_000, 3_100_000)
        val project = Project(id = "p", name = "test", createdAtEpochMs = 0, updatedAtEpochMs = 0,
            videoClips = listOf(clip, clip.copy(id = "b", trimStartUs = 500_000)))
        assertEquals(ScrubTarget(0, 2_000_000, -2_000_000), project.scrubTarget(0))
        assertEquals(ScrubTarget(1, 500_000, 600_000), project.scrubTarget(1_100_000))
        assertNull(project.scrubTarget(project.totalDurationUs))
        assertNull(project.scrubTarget(-1))
    }
}
