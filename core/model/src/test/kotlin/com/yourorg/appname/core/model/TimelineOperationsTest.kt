package com.yourorg.appname.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineOperationsTest {

    private fun baseProject(clips: List<VideoClip> = emptyList()): Project = Project(
        id = "p1",
        name = "Test",
        createdAtEpochMs = 100L,
        updatedAtEpochMs = 100L,
        videoClips = clips,
    )

    private fun clip(
        id: String,
        sourceDurationUs: Long = 2_000_000L,
        trimStartUs: Long = 0L,
        trimEndUs: Long = sourceDurationUs,
        adjustments: AdjustmentParams = AdjustmentParams(),
        effects: List<EffectNode> = emptyList(),
        outTransition: TransitionNode? = null,
    ): VideoClip = VideoClip(
        id = id,
        sourceUri = "file:///$id.mp4",
        sourceDurationUs = sourceDurationUs,
        trimStartUs = trimStartUs,
        trimEndUs = trimEndUs,
        adjustments = adjustments,
        effects = effects,
        outTransition = outTransition,
    )

    @Test
    fun appendAndCalculateTotalDurationAndStartPositions() {
        val c1 = clip("c1", sourceDurationUs = 3_000_000L, trimStartUs = 500_000L, trimEndUs = 2_500_000L)
        val c2 = clip("c2", sourceDurationUs = 1_500_000L)

        var project = baseProject()
        project = TimelineOperations.appendClip(project, c1)
        project = TimelineOperations.appendClip(project, c2)

        assertEquals(2, project.videoClips.size)
        assertEquals(3_500_000L, project.totalDurationUs)
        assertEquals(0L, TimelineOperations.clipStartPositionUs(project, "c1"))
        assertEquals(2_000_000L, TimelineOperations.clipStartPositionUs(project, "c2"))
        assertNull(TimelineOperations.clipStartPositionUs(project, "missing"))
    }

    @Test
    fun trimClampsToBoundsAndEnforcesMinDuration() {
        val c1 = clip("c1", sourceDurationUs = 1_000_000L, trimStartUs = 200_000L, trimEndUs = 800_000L)
        val project = baseProject(listOf(c1))

        val outOfBounds = TimelineOperations.trimClip(project, "c1", -500_000L, 5_000_000L)
        assertEquals(0L, outOfBounds.videoClips.single().trimStartUs)
        assertEquals(1_000_000L, outOfBounds.videoClips.single().trimEndUs)

        val tooShortStartMove = TimelineOperations.trimClip(project, "c1", 750_000L, 800_000L)
        assertEquals(600_000L, tooShortStartMove.videoClips.single().trimStartUs)
        assertEquals(800_000L, tooShortStartMove.videoClips.single().trimEndUs)
        assertEquals(TimelineOperations.MIN_CLIP_DURATION_US, tooShortStartMove.totalDurationUs)

        val tooShortEndMove = TimelineOperations.trimClip(project, "c1", 200_000L, 250_000L)
        assertEquals(200_000L, tooShortEndMove.videoClips.single().trimStartUs)
        assertEquals(400_000L, tooShortEndMove.videoClips.single().trimEndUs)
        assertEquals(TimelineOperations.MIN_CLIP_DURATION_US, tooShortEndMove.totalDurationUs)
    }

    @Test
    fun splitPreservesAdjustmentsAndEffects() {
        val adj = AdjustmentParams(exposure = 0.5f, vignette = 0.3f)
        val fx = listOf(EffectNode(id = "fx1", effectId = "mono", intensity = 0.8f))
        val tr = TransitionNode(id = "tr1", transitionId = "fade", durationUs = 300_000L)
        val c1 = clip("c1", sourceDurationUs = 2_000_000L, trimStartUs = 200_000L, trimEndUs = 1_800_000L, adjustments = adj, effects = fx, outTransition = tr)
        val project = baseProject(listOf(c1))

        val split = TimelineOperations.splitClipAtTimelinePosition(project, 600_000L, "c2")

        assertEquals(2, split.videoClips.size)
        val first = split.videoClips[0]
        val second = split.videoClips[1]

        assertEquals("c1", first.id)
        assertEquals(200_000L, first.trimStartUs)
        assertEquals(800_000L, first.trimEndUs)
        assertEquals(adj, first.adjustments)
        assertEquals(fx, first.effects)
        assertNull(first.outTransition)

        assertEquals("c2", second.id)
        assertEquals(800_000L, second.trimStartUs)
        assertEquals(1_800_000L, second.trimEndUs)
        assertEquals(adj, second.adjustments)
        assertEquals(fx, second.effects)
        assertEquals(tr, second.outTransition)

        assertEquals(project.totalDurationUs, split.totalDurationUs)
    }

    @Test
    fun splitIsNoOpNearEdgesOrOutOfRange() {
        val project = baseProject(listOf(clip("c1", sourceDurationUs = 1_000_000L)))

        val nearStart = TimelineOperations.splitClipAtTimelinePosition(project, 199_999L, "c2")
        val nearEnd = TimelineOperations.splitClipAtTimelinePosition(project, 800_001L, "c2")
        val outOfRange = TimelineOperations.splitClipAtTimelinePosition(project, 2_000_000L, "c2")

        assertEquals(project, nearStart)
        assertEquals(project, nearEnd)
        assertEquals(project, outOfRange)
    }

    @Test
    fun deleteClipAndUpdateAdjustments() {
        val project = baseProject(listOf(clip("c1", 1_000_000L), clip("c2", 2_000_000L)))

        val adjusted = TimelineOperations.updateClipAdjustments(
            project,
            "c2",
            AdjustmentParams(contrast = 0.4f),
        )
        assertTrue(adjusted.videoClips[0].adjustments.isNeutral())
        assertEquals(0.4f, adjusted.videoClips[1].adjustments.contrast)

        val deleted = TimelineOperations.deleteClip(adjusted, "c1")
        assertEquals(listOf("c2"), deleted.videoClips.map { it.id })
        assertEquals(2_000_000L, deleted.totalDurationUs)
    }
}
