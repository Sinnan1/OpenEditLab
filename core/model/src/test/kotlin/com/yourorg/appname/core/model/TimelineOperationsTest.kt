package com.yourorg.appname.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineOperationsTest {

    @Test
    fun easingUsesOutgoingIntervalAndSurvivesPoseEditsAndSave() {
        val ease = MotionCurve(CurveType.EASE_IN)
        val a = MotionKey(0,0f,0f,1f,0f,curve = ease)
        val b = a.copy(timeUs = 1_000_000, x = 1f, curve = MotionCurve())
        val c = b.copy(timeUs = 2_000_000, x = 0f)
        val track = MotionTrack(listOf(a,b,c), 0, 0, 3_000_000)
        assertEquals(.25f, track.keys.sample(500_000)!!.x,.001f)
        assertEquals(.5f, track.keys.sample(1_500_000)!!.x,.001f)
        assertEquals(ease,track.edit(0,b,false).first().curve)
        assertEquals(0,track.segment(500_000))
        assertEquals(1,track.segment(2_000_000))
        val saved = ProjectJson.encodeToString(MotionKey.serializer(), a)
        assertEquals(a,ProjectJson.decodeFromString(MotionKey.serializer(),saved))
    }

    @Test
    fun curvesRespectTimeAxisBoundsAndEndpoints() {
        val bezier = MotionCurve(CurveType.BEZIER,0f,0f,0f,1f)
        assertEquals(.5f,bezier.map(.125f),.001f)
        for (type in CurveType.entries) {
            val curve = MotionCurve(type)
            assertEquals(0f,curve.map(0f),0f)
            assertEquals(1f,curve.map(1f),0f)
            repeat(101) { assertTrue(curve.map(it / 100f) in 0f..1f) }
        }
        assertTrue(MotionCurve(CurveType.BOUNCE).map(.37f) > MotionCurve(CurveType.BOUNCE).map(.52f))
    }

    @Test
    fun splitPreservesSourceTimeAndNavigationOnlyShowsVisibleKeys() {
        val start = MotionKey(0,0f,0f,1f,0f)
        val end = start.copy(timeUs = 4_000_000, scale = 3f)
        val source = clip("main",5_000_000).copy(keys = listOf(start,end))
        val project = TimelineOperations.splitClipAtTimelinePosition(baseProject(listOf(source)),2_000_000,"tail")
        val tail = project.videoClips.last()
        assertEquals(source.transformAt(2_500_000),tail.transformAt(500_000))
        val track = tail.motion(2_000_000)
        assertEquals(listOf(4_000_000L),track.times)
        assertEquals(track.keys,track.edit(5_000_000,start,false))
        assertEquals(listOf(start),track.edit(3_999_500,end,true))
    }

    @Test
    fun motionUsesLayerTimeAndHoldsTheEndpoints() {
        val first = MotionKey(0, .1f, .2f, 1f, 0f, 0f, maskSize = .4f)
        val last = first.copy(timeUs = 2_000_000, x = .9f, rotation = 180f, opacity = 1f, maskSize = 1f)
        val track = listOf(first, last)
        val layer = ImageOverlay("layer","uri",startUs = 1_000_000,endUs = 4_000_000, keys = track)
        val mid = layer.atTime(2_000_000)
        assertEquals(.5f, mid.xNorm, .0001f)
        assertEquals(.7f, mid.style.size, .0001f)
        assertEquals(90f, mid.rotationDegrees, .0001f)
        assertEquals(1f, layer.atTime(3_500_000).opacity, .0001f)
        val text = TextOverlay("t","Title",1_000_000,4_000_000,keys = track)
        assertEquals(.5f,text.atTime(2_000_000).opacity,.0001f)
        val video = clip("main",5_000_000).copy(trimStartUs = 500_000, keys = track)
        assertEquals(.5f,video.transformAt(500_000).offsetXNorm,.0001f)
        val p = TimelineOperations.addImageOverlay(baseProject(listOf(video)),layer)
        val trimmed = TimelineOperations.trimImageOverlay(p,"layer",1_500_000,4_000_000)
        assertEquals(mid.xNorm,trimmed.imageOverlays.single().atTime(2_000_000).xNorm,.0001f)
        val moved = TimelineOperations.moveImageOverlay(trimmed,"layer",0)
        assertEquals(mid.xNorm,moved.imageOverlays.single().atTime(500_000).xNorm,.0001f)
        assertEquals(moved,ProjectJson.decodeFromString(Project.serializer(),ProjectJson.encodeToString(Project.serializer(),moved)))
    }

    @Test
    fun layerEffectsSurviveTimelineEditsAndLegacyLayersDefaultToNormal() {
        val layer = ImageOverlay("one", "photo", startUs = 0, endUs = 2_000_000)
        val legacy = ProjectJson.decodeFromString(ImageOverlay.serializer(),
            """{"id":"one","sourceUri":"photo","startUs":0,"endUs":2000000}""")
        assertEquals(layer, legacy)
        val fx = OverlayStyle(mask = MaskShape.HEART, inverted = true, feather = .3f,
            blend = LayerBlend.DIFFERENCE, keyColor = 0x00ff00, intensity = .25f)
        val p = TimelineOperations.addImageOverlay(baseProject(listOf(clip("main", 8_000_000))),
            layer.copy(style = fx))
        val moved = TimelineOperations.moveImageOverlay(p, "one", 500_000)
        val saved = ProjectJson.encodeToString(Project.serializer(), moved)
        assertEquals(fx, ProjectJson.decodeFromString(Project.serializer(), saved).imageOverlays.single().style)
    }

    @Test
    fun maskDragFollowsRotatedLayerAndClampsBounds() {
        val moved = OverlayStyle().drag(0f, 20f, 100f, 50f, 90f)
        assertEquals(.7f, moved.cx, .001f)
        assertEquals(.5f, moved.cy, .001f)
        assertEquals(0f, moved.drag(-500f, 0f, 100f, 50f, 0f).cx, .001f)
    }

    @Test
    fun videoLayersHaveIndependentSourceClocksAcrossTrimMoveAndSave() {
        val video = ImageOverlay("one", "file:///a.mp4", startUs = 1_000_000, endUs = 5_000_000,
            video = OverlayVideo(4_000_000, 640, 360))
        val first = TimelineOperations.addImageOverlay(baseProject(listOf(clip("main", 8_000_000))), video)
        val both = TimelineOperations.addImageOverlay(first, video.copy(id = "two"))
        val trimmed = TimelineOperations.trimImageOverlay(both, "one", 2_000_000, 5_000_000)
        val moved = TimelineOperations.moveImageOverlay(trimmed, "one", 3_000_000)
        val saved = ProjectJson.encodeToString(Project.serializer(), moved)
        val loaded = ProjectJson.decodeFromString(Project.serializer(), saved)
        val (a, b) = loaded.imageOverlays
        assertEquals(1_500_000L, a.videoTimeUs(3_500_000))
        assertEquals(2_500_000L, b.videoTimeUs(3_500_000))
        assertNull(a.videoTimeUs(2_999_999))
        assertNull(a.videoTimeUs(6_000_000))
        val extended = TimelineOperations.trimImageOverlay(loaded, "one", 0, 6_000_000)
        assertEquals(2_000_000L, extended.imageOverlays.first().startUs)
        assertEquals(0L, extended.imageOverlays.first().videoTimeUs(2_000_000))
        val longer = TimelineOperations.trimImageOverlay(loaded, "one", 3_000_000, 8_000_000)
        assertEquals(6_000_000L, longer.imageOverlays.first().endUs)
        assertEquals(8_000_000L, longer.totalDurationUs)
    }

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
    fun transitionsAreBoundedAndLeaveTimelineIntact() {
        val source = baseProject().copy(videoClips = listOf(clip("a"), clip("b", 300_000L), clip("c")))
        val edited = TimelineOperations.setTransition(source, "a", CutStyle.FLASH, 900_000L, true)
        assertEquals(source.totalDurationUs, edited.totalDurationUs)
        val cuts = edited.transitionWindows()
        assertEquals(listOf(2_000_000L, 2_300_000L), cuts.map { it.centerUs })
        assertEquals(150_000L, cuts.first().halfUs)
        assertEquals(1f, cuts.first().strength(2_000_000L), .001f)
        assertEquals(0f, cuts.first().strength(2_150_000L), .001f)
        assertNull(edited.videoClips.last().outTransition)
        assertEquals(source, TimelineOperations.setTransition(edited, "b", null, 0L, true))
        assertEquals(source, TimelineOperations.setTransition(source, "c", CutStyle.FLASH, 400_000L, false))
    }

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

    @Test
    fun setUpdateStackRemoveAndClearClipEffects() {
        val project = baseProject(listOf(clip("c1", 2_000_000L)))

        val bw = EffectNode(id = "e1", effectId = "bw_film", intensity = 0.8f)
        val grain = EffectNode(id = "e2", effectId = "film_grain", intensity = 0.5f)

        // Add first effect
        val withOne = TimelineOperations.setClipEffect(project, "c1", bw)
        assertEquals(listOf(bw), withOne.videoClips.single().effects)

        // Stack a second effect
        val withTwo = TimelineOperations.setClipEffect(withOne, "c1", grain)
        assertEquals(2, withTwo.videoClips.single().effects.size)
        assertEquals(listOf("bw_film", "film_grain"), withTwo.videoClips.single().effects.map { it.effectId })

        // Update existing effect intensity (preserves original node id)
        val updatedBw = TimelineOperations.setClipEffect(
            withTwo,
            "c1",
            EffectNode(id = "new-id", effectId = "bw_film", intensity = 0.35f),
        )
        assertEquals(2, updatedBw.videoClips.single().effects.size)
        assertEquals("e1", updatedBw.videoClips.single().effects[0].id)
        assertEquals(0.35f, updatedBw.videoClips.single().effects[0].intensity)

        // Remove single effect
        val removed = TimelineOperations.removeClipEffect(updatedBw, "c1", "bw_film")
        assertEquals(listOf("film_grain"), removed.videoClips.single().effects.map { it.effectId })

        // Removing missing effect is a no-op
        assertEquals(removed, TimelineOperations.removeClipEffect(removed, "c1", "does_not_exist"))

        // Clear all effects
        val cleared = TimelineOperations.clearClipEffects(removed, "c1")
        assertTrue(cleared.videoClips.single().effects.isEmpty())
        assertEquals(cleared, TimelineOperations.clearClipEffects(cleared, "c1"))
    }

    @Test
    fun correctingLyricsInvalidatesObsoleteWordTokens() {
        val cue = LyricCue("line", "Wrong", 0L, 100L, listOf(LyricWord("Wrong", 0L, 100L)), "English")
        val project = baseProject().copy(lyricCues = listOf(cue))
        val edited = TimelineOperations.updateLyricCue(project, "line", "Correct", 0L, 100L)
        assertEquals(cue.copy(text = "Correct", words = emptyList()), edited.lyricCues.single())
    }

    @Test
    fun setUpdateDeleteAndClearLyricCues() {
        val project = baseProject()
        val cue1 = LyricCue(id = "l1", text = "Hello", startUs = 0L, endUs = 1_500_000L)
        val cue2 = LyricCue(id = "l2", text = "World", startUs = 1_500_000L, endUs = 3_000_000L)

        val withCues = TimelineOperations.setLyricCues(project, listOf(cue1, cue2))
        assertEquals(listOf(cue1, cue2), withCues.lyricCues)
        assertEquals(withCues, TimelineOperations.setLyricCues(withCues, listOf(cue1, cue2)))

        val updated = TimelineOperations.updateLyricCue(
            withCues,
            cueId = "l1",
            newText = "Hello there",
            newStartUs = 100_000L,
            newEndUs = 1_600_000L,
        )
        assertEquals("Hello there", updated.lyricCues[0].text)
        assertEquals(100_000L, updated.lyricCues[0].startUs)
        assertEquals(1_600_000L, updated.lyricCues[0].endUs)

        // End before start clamps safely
        val clamped = TimelineOperations.updateLyricCue(
            updated,
            cueId = "l2",
            newText = "World!",
            newStartUs = 2_000_000L,
            newEndUs = 1_000_000L,
        )
        assertEquals(2_000_000L, clamped.lyricCues[1].endUs)

        val deleted = TimelineOperations.deleteLyricCue(clamped, "l1")
        assertEquals(listOf("l2"), deleted.lyricCues.map { it.id })
        assertEquals(deleted, TimelineOperations.deleteLyricCue(deleted, "missing"))

        val cleared = TimelineOperations.clearLyricCues(deleted)
        assertTrue(cleared.lyricCues.isEmpty())
        assertEquals(cleared, TimelineOperations.clearLyricCues(cleared))
    }

    @Test
    fun updateVideoClipVolumeClampsAndIgnoresNoOp() {
        val project = baseProject(listOf(clip("c1", 2_000_000L)))

        val boosted = TimelineOperations.updateVideoClipVolume(project, "c1", 5f)
        assertEquals(2f, boosted.videoClips.single().volume)

        val muted = TimelineOperations.updateVideoClipVolume(boosted, "c1", -1f)
        assertEquals(0f, muted.videoClips.single().volume)

        assertEquals(muted, TimelineOperations.updateVideoClipVolume(muted, "c1", 0f))
        assertEquals(muted, TimelineOperations.updateVideoClipVolume(muted, "missing", 1f))
    }

    @Test
    fun audioLayerAddLanePackMoveTrimVolumeAndDelete() {
        val base = baseProject(listOf(clip("v1", 10_000_000L)))

        val a1 = AudioClip(
            id = "a1",
            sourceUri = "file:///a1.m4a",
            sourceDurationUs = 4_000_000L,
            timelineStartUs = 1_000_000L,
            trimStartUs = 0L,
            trimEndUs = 3_000_000L,
        )
        val a2Overlapping = AudioClip(
            id = "a2",
            sourceUri = "file:///a2.m4a",
            sourceDurationUs = 4_000_000L,
            timelineStartUs = 2_000_000L,
            trimStartUs = 0L,
            trimEndUs = 2_000_000L,
        )
        val a3NonOverlapping = AudioClip(
            id = "a3",
            sourceUri = "file:///a3.m4a",
            sourceDurationUs = 4_000_000L,
            timelineStartUs = 5_000_000L,
            trimStartUs = 0L,
            trimEndUs = 2_000_000L,
        )

        var project = TimelineOperations.addAudioClip(base, a1)
        assertEquals(0, project.audioClips.first { it.id == "a1" }.laneIndex)

        project = TimelineOperations.addAudioClip(project, a2Overlapping)
        assertEquals(1, project.audioClips.first { it.id == "a2" }.laneIndex)

        project = TimelineOperations.addAudioClip(project, a3NonOverlapping)
        assertEquals(0, project.audioClips.first { it.id == "a3" }.laneIndex)

        // Move a2 after a3 -> packs back to lane 0
        project = TimelineOperations.moveAudioClip(project, "a2", 8_000_000L)
        assertEquals(8_000_000L, project.audioClips.first { it.id == "a2" }.timelineStartUs)
        assertEquals(0, project.audioClips.first { it.id == "a2" }.laneIndex)

        // Move clamps >= 0
        project = TimelineOperations.moveAudioClip(project, "a1", -500_000L)
        assertEquals(0L, project.audioClips.first { it.id == "a1" }.timelineStartUs)

        // Trim enforces MIN_CLIP_DURATION_US and bounds
        project = TimelineOperations.trimAudioClip(project, "a1", 3_950_000L, 4_000_000L)
        assertEquals(3_800_000L, project.audioClips.first { it.id == "a1" }.trimStartUs)
        assertEquals(TimelineOperations.MIN_CLIP_DURATION_US, project.audioClips.first { it.id == "a1" }.trimmedDurationUs)

        // Volume clamps 0..2
        project = TimelineOperations.updateAudioClipVolume(project, "a1", 3.5f)
        assertEquals(2f, project.audioClips.first { it.id == "a1" }.volume)

        // Delete
        project = TimelineOperations.deleteAudioClip(project, "a2")
        assertEquals(listOf("a1", "a3"), project.audioClips.map { it.id })
    }

    @Test
    fun imageOverlayAddMoveTrimTransformReorderAndDelete() {
        val base = baseProject(listOf(clip("v1", 10_000_000L)))

        val o1 = ImageOverlay(id = "o1", sourceUri = "file:///o1.png", startUs = 0L, endUs = 3_000_000L)
        val o2 = ImageOverlay(id = "o2", sourceUri = "file:///o2.png", startUs = 1_000_000L, endUs = 4_000_000L)

        var project = TimelineOperations.addImageOverlay(base, o1)
        project = TimelineOperations.addImageOverlay(project, o2)
        assertEquals(0, project.imageOverlays.first { it.id == "o1" }.zIndex)
        assertEquals(1, project.imageOverlays.first { it.id == "o2" }.zIndex)

        // Move preserves duration and clamps >= 0
        project = TimelineOperations.moveImageOverlay(project, "o1", 2_000_000L)
        assertEquals(2_000_000L, project.imageOverlays.first { it.id == "o1" }.startUs)
        assertEquals(5_000_000L, project.imageOverlays.first { it.id == "o1" }.endUs)

        project = TimelineOperations.moveImageOverlay(project, "o1", -500_000L)
        assertEquals(0L, project.imageOverlays.first { it.id == "o1" }.startUs)
        assertEquals(3_000_000L, project.imageOverlays.first { it.id == "o1" }.endUs)

        // Trim enforces MIN_CLIP_DURATION_US
        project = TimelineOperations.trimImageOverlay(project, "o1", 2_950_000L, 3_000_000L)
        assertEquals(2_800_000L, project.imageOverlays.first { it.id == "o1" }.startUs)
        assertEquals(TimelineOperations.MIN_CLIP_DURATION_US, project.imageOverlays.first { it.id == "o1" }.durationUs)

        // Transform clamps bounds
        project = TimelineOperations.updateImageOverlayTransform(
            project = project,
            overlayId = "o1",
            xNorm = 1.5f,
            yNorm = -0.2f,
            scale = 10f,
            rotationDegrees = 45f,
            opacity = 0.5f,
        )
        val transformed = project.imageOverlays.first { it.id == "o1" }
        assertEquals(1f, transformed.xNorm)
        assertEquals(0f, transformed.yNorm)
        assertEquals(TimelineOperations.MAX_OVERLAY_SCALE, transformed.scale)
        assertEquals(45f, transformed.rotationDegrees)
        assertEquals(0.5f, transformed.opacity)

        // Reorder o1 forward -> swaps zIndex with o2
        project = TimelineOperations.reorderImageOverlay(project, "o1", bringForward = true)
        assertEquals(1, project.imageOverlays.first { it.id == "o1" }.zIndex)
        assertEquals(0, project.imageOverlays.first { it.id == "o2" }.zIndex)

        // Reordering top item forward again is no-op
        assertEquals(project, TimelineOperations.reorderImageOverlay(project, "o1", bringForward = true))

        // Delete
        project = TimelineOperations.deleteImageOverlay(project, "o2")
        assertEquals(listOf("o1"), project.imageOverlays.map { it.id })
    }

    @Test
    fun textOverlayAddUpdateMoveTrimDeleteAndLyricStyle() {
        val base = baseProject(listOf(clip("v1", 10_000_000L)))

        val t1 = TextOverlay(id = "t1", text = "First", startUs = 0L, endUs = 2_000_000L)
        val t2 = TextOverlay(id = "t2", text = "Second", startUs = 1_000_000L, endUs = 3_000_000L)

        var project = TimelineOperations.addTextOverlay(base, t1)
        project = TimelineOperations.addTextOverlay(project, t2)
        assertEquals(0, project.textOverlays.first { it.id == "t1" }.zIndex)
        assertEquals(1, project.textOverlays.first { it.id == "t2" }.zIndex)

        // Update clamps fontSizeSp, opacity, scale
        project = TimelineOperations.updateTextOverlay(
            project,
            t1.copy(
                text = "Updated",
                fontSizeSp = 200f,
                opacity = 2f,
                scale = 0.001f,
                animation = TextAnimation.SLIDE_UP,
            ),
        )
        val updated = project.textOverlays.first { it.id == "t1" }
        assertEquals("Updated", updated.text)
        assertEquals(TimelineOperations.MAX_TEXT_FONT_SIZE_SP, updated.fontSizeSp)
        assertEquals(1f, updated.opacity)
        assertEquals(TimelineOperations.MIN_OVERLAY_SCALE, updated.scale)
        assertEquals(TextAnimation.SLIDE_UP, updated.animation)

        // Move preserves duration and clamps >= 0
        project = TimelineOperations.moveTextOverlay(project, "t1", 3_000_000L)
        assertEquals(3_000_000L, project.textOverlays.first { it.id == "t1" }.startUs)
        assertEquals(5_000_000L, project.textOverlays.first { it.id == "t1" }.endUs)

        project = TimelineOperations.moveTextOverlay(project, "t1", -400_000L)
        assertEquals(0L, project.textOverlays.first { it.id == "t1" }.startUs)
        assertEquals(2_000_000L, project.textOverlays.first { it.id == "t1" }.endUs)

        // Trim enforces MIN_CLIP_DURATION_US
        project = TimelineOperations.trimTextOverlay(project, "t1", 1_950_000L, 2_000_000L)
        assertEquals(1_800_000L, project.textOverlays.first { it.id == "t1" }.startUs)
        assertEquals(TimelineOperations.MIN_CLIP_DURATION_US, project.textOverlays.first { it.id == "t1" }.durationUs)

        // Delete
        project = TimelineOperations.deleteTextOverlay(project, "t2")
        assertEquals(listOf("t1"), project.textOverlays.map { it.id })

        // LyricStyle clamping & no-op guard
        val styled = TimelineOperations.updateLyricStyle(
            project,
            LyricStyleConfig(
                preset = LyricStylePreset.PILL_BOX,
                yNorm = 1.5f,
                textSizeSp = 2f,
            ),
        )
        assertEquals(LyricStylePreset.PILL_BOX, styled.lyricStyle.preset)
        assertEquals(TimelineOperations.MAX_LYRIC_Y_NORM, styled.lyricStyle.yNorm)
        assertEquals(TimelineOperations.MIN_LYRIC_FONT_SIZE_SP, styled.lyricStyle.textSizeSp)
        assertEquals(styled, TimelineOperations.updateLyricStyle(styled, styled.lyricStyle))
    }

    @Test
    fun slipAudioClipSourceClampsToSourceBoundsAndPreservesTimelineStart() {
        val base = baseProject(listOf(clip("v1", 11_600_000L)))
        val song = AudioClip(
            id = "a1",
            sourceUri = "file:///song.m4a",
            sourceDurationUs = 285_100_000L,
            timelineStartUs = 0L,
            trimStartUs = 0L,
            trimEndUs = 285_100_000L,
        )
        val withSong = TimelineOperations.addAudioClip(base, song)

        // Slipping to 00:16 preserves timelineStartUs=0 and clips window to 11.6s video length
        val at16s = TimelineOperations.slipAudioClipSource(withSong, "a1", 16_000_000L)
        val c1 = at16s.audioClips.single()
        assertEquals(0L, c1.timelineStartUs)
        assertEquals(16_000_000L, c1.trimStartUs)
        assertEquals(27_600_000L, c1.trimEndUs)

        // Slipping past end clamps to sourceDurationUs - windowDurationUs
        val pastEnd = TimelineOperations.slipAudioClipSource(at16s, "a1", 500_000_000L)
        val c2 = pastEnd.audioClips.single()
        assertEquals(285_100_000L - 11_600_000L, c2.trimStartUs)
        assertEquals(285_100_000L, c2.trimEndUs)

        // Slipping negative clamps to 0
        val negative = TimelineOperations.slipAudioClipSource(c2.let { pastEnd }, "a1", -5_000_000L)
        val c3 = negative.audioClips.single()
        assertEquals(0L, c3.trimStartUs)
        assertEquals(11_600_000L, c3.trimEndUs)

        // No-op returns exact same project
        assertEquals(negative, TimelineOperations.slipAudioClipSource(negative, "a1", 0L))
    }

    @Test
    fun audioBeatMarkerSetAddRemoveAndClear() {
        val base = baseProject(listOf(clip("v1", 10_000_000L)))
        val song = AudioClip(
            id = "a1",
            sourceUri = "file:///song.m4a",
            sourceDurationUs = 10_000_000L,
            timelineStartUs = 0L,
            trimStartUs = 0L,
            trimEndUs = 10_000_000L,
        )
        var project = TimelineOperations.addAudioClip(base, song)

        // setAudioBeatMarkers clamps, sorts, and deduplicates within MIN_BEAT_MARKER_SPACING_US (80ms)
        project = TimelineOperations.setAudioBeatMarkers(
            project = project,
            clipId = "a1",
            markersUs = listOf(2_000_000L, -500_000L, 1_000_000L, 1_050_000L, 12_000_000L),
            bpm = 120.5f,
        )
        val afterSet = project.audioClips.single()
        assertEquals(listOf(0L, 1_000_000L, 2_000_000L, 10_000_000L), afterSet.beatMarkersUs)
        assertEquals(120.5f, afterSet.detectedBpm)

        // addAudioBeatMarker inserts new marker and ignores near-duplicate
        project = TimelineOperations.addAudioBeatMarker(project, "a1", 1_500_000L)
        assertEquals(
            listOf(0L, 1_000_000L, 1_500_000L, 2_000_000L, 10_000_000L),
            project.audioClips.single().beatMarkersUs,
        )
        assertEquals(project, TimelineOperations.addAudioBeatMarker(project, "a1", 1_540_000L))

        // removeAudioBeatMarkerNear removes within tolerance and ignores far timestamp
        assertEquals(project, TimelineOperations.removeAudioBeatMarkerNear(project, "a1", 5_000_000L))
        project = TimelineOperations.removeAudioBeatMarkerNear(project, "a1", 1_420_000L, toleranceUs = 150_000L)
        assertEquals(
            listOf(0L, 1_000_000L, 2_000_000L, 10_000_000L),
            project.audioClips.single().beatMarkersUs,
        )

        // clearAudioBeatMarkers clears both markers and bpm
        project = TimelineOperations.clearAudioBeatMarkers(project, "a1")
        assertTrue(project.audioClips.single().beatMarkersUs.isEmpty())
        assertEquals(null, project.audioClips.single().detectedBpm)
    }

    @Test
    fun videoClipTransformClampResetAndComputeFillScale() {
        val base = baseProject(listOf(clip("v1", 5_000_000L)))
        assertTrue(base.videoClips.single().transform.isIdentity)

        val clamped = TimelineOperations.updateVideoClipTransform(
            project = base,
            clipId = "v1",
            transform = VideoTransform(
                scale = 99f,
                offsetXNorm = -5f,
                offsetYNorm = 4f,
                rotationDegrees = 195f,
            ),
        )
        val t = clamped.videoClips.single().transform
        assertEquals(TimelineOperations.MAX_VIDEO_SCALE, t.scale)
        assertEquals(TimelineOperations.MIN_VIDEO_OFFSET_NORM, t.offsetXNorm)
        assertEquals(TimelineOperations.MAX_VIDEO_OFFSET_NORM, t.offsetYNorm)
        assertEquals(-165f, t.rotationDegrees, 0.001f)
        assertFalse(t.isIdentity)

        // Reset restores identity; resetting again is a no-op
        val reset = TimelineOperations.resetVideoClipTransform(clamped, "v1")
        assertTrue(reset.videoClips.single().transform.isIdentity)
        assertEquals(reset, TimelineOperations.resetVideoClipTransform(reset, "v1"))

        // computeFillScale exact aspect ratios
        assertEquals(1f, TimelineOperations.computeFillScale(1080, 1920, 720, 1280), 0.01f)
        assertEquals(3.16f, TimelineOperations.computeFillScale(1920, 1080, 720, 1280), 0.02f)
        assertEquals(1.78f, TimelineOperations.computeFillScale(1080, 1080, 720, 1280), 0.02f)
    }

    @Test
    fun trimAndDeleteVideoClipWithRippleLinkedLayers() {
        val base = Project(
            id = "p-ripple",
            name = "Ripple Test",
            createdAtEpochMs = 100L,
            updatedAtEpochMs = 100L,
            videoClips = listOf(
                clip("v1", 5_000_000L), // 0..5s
                clip("v2", 5_000_000L), // 5..10s
            ),
            imageOverlays = listOf(
                ImageOverlay(id = "img-early", sourceUri = "file:///e.png", startUs = 1_000_000L, endUs = 2_000_000L),
                ImageOverlay(id = "img-mid", sourceUri = "file:///m.png", startUs = 3_000_000L, endUs = 4_000_000L),
                ImageOverlay(id = "img-late", sourceUri = "file:///l.png", startUs = 6_000_000L, endUs = 8_000_000L),
            ),
            textOverlays = listOf(
                TextOverlay(id = "txt-late", text = "Downstream", startUs = 5_500_000L, endUs = 7_500_000L),
            ),
            lyricCues = listOf(
                LyricCue(
                    id = "cue-late",
                    text = "Hello world",
                    startUs = 6_000_000L,
                    endUs = 8_000_000L,
                    words = listOf(
                        LyricWord("Hello", 6_000_000L, 6_800_000L),
                        LyricWord("world", 7_000_000L, 7_900_000L),
                    ),
                ),
            ),
            audioClips = listOf(
                AudioClip(
                    id = "aud-late",
                    sourceUri = "file:///bgm.m4a",
                    sourceDurationUs = 20_000_000L,
                    timelineStartUs = 5_000_000L,
                    trimStartUs = 2_000_000L,
                    trimEndUs = 7_000_000L,
                    beatMarkersUs = listOf(2_500_000L, 3_000_000L),
                ),
            ),
        )

        // 1. Trim v1 from 5s -> 3s (delta = -2s) with ripple OFF: secondary layers untouched
        val noRipple = TimelineOperations.trimVideoClip(base, "v1", 0L, 3_000_000L, rippleLinkedLayers = false)
        assertEquals(6_000_000L, noRipple.imageOverlays.first { it.id == "img-late" }.startUs)
        assertEquals(5_000_000L, noRipple.audioClips.single().timelineStartUs)

        // 2. Trim v1 from 5s -> 3s (delta = -2s) with ripple ON: downstream shifts by -2s, upstream stays
        val rippledTrim = TimelineOperations.trimVideoClip(base, "v1", 0L, 3_000_000L, rippleLinkedLayers = true)
        assertEquals(1_000_000L, rippledTrim.imageOverlays.first { it.id == "img-early" }.startUs)
        assertEquals(3_000_000L, rippledTrim.imageOverlays.first { it.id == "img-mid" }.startUs)
        assertEquals(4_000_000L, rippledTrim.imageOverlays.first { it.id == "img-late" }.startUs)
        assertEquals(6_000_000L, rippledTrim.imageOverlays.first { it.id == "img-late" }.endUs)
        assertEquals(3_500_000L, rippledTrim.textOverlays.single().startUs)
        val shiftedCue = rippledTrim.lyricCues.single()
        assertEquals(4_000_000L, shiftedCue.startUs)
        assertEquals(6_000_000L, shiftedCue.endUs)
        assertEquals(4_000_000L, shiftedCue.words[0].startUs)
        assertEquals(4_800_000L, shiftedCue.words[0].endUs)
        assertEquals(5_000_000L, shiftedCue.words[1].startUs)
        assertEquals(5_900_000L, shiftedCue.words[1].endUs)
        val shiftedAudio = rippledTrim.audioClips.single()
        assertEquals(3_000_000L, shiftedAudio.timelineStartUs)
        assertEquals(2_000_000L, shiftedAudio.trimStartUs)
        assertEquals(listOf(2_500_000L, 3_000_000L), shiftedAudio.beatMarkersUs)

        // 3. Delete v1 (0..5s) with ripple ON: downstream shifts by -5s, mid item inside deleted range clamps to 0s
        val rippledDelete = TimelineOperations.deleteVideoClip(base, "v1", rippleLinkedLayers = true)
        assertEquals(listOf("v2"), rippledDelete.videoClips.map { it.id })
        assertEquals(0L, rippledDelete.imageOverlays.first { it.id == "img-early" }.startUs)
        assertEquals(1_000_000L, rippledDelete.imageOverlays.first { it.id == "img-early" }.endUs)
        assertEquals(0L, rippledDelete.imageOverlays.first { it.id == "img-mid" }.startUs)
        assertEquals(1_000_000L, rippledDelete.imageOverlays.first { it.id == "img-mid" }.endUs)
        assertEquals(1_000_000L, rippledDelete.imageOverlays.first { it.id == "img-late" }.startUs)
        assertEquals(0L, rippledDelete.audioClips.single().timelineStartUs)
    }

    @Test
    fun textAndLyricRichStyleFieldsAreClampedSafely() {
        val base = baseProject(listOf(clip("v1", 5_000_000L)))
        val withText = TimelineOperations.addTextOverlay(
            project = base,
            overlay = TextOverlay(
                id = "t1",
                text = "Styled",
                startUs = 0L,
                endUs = 2_000_000L,
                strokeWidthPx = 99f,
                strokeOpacity = -2f,
                shadow = TextShadowConfig(
                    enabled = true,
                    opacity = 3f,
                    blurRadius = 100f,
                    distance = 80f,
                    angleDegrees = 225f,
                ),
                glow = TextGlowConfig(
                    enabled = true,
                    intensity = -1f,
                    radius = 0.5f,
                ),
                background = TextBackgroundConfig(
                    enabled = true,
                    opacity = 5f,
                    cornerRadius = 120f,
                    paddingH = -10f,
                    paddingV = 99f,
                ),
                letterSpacingEm = 1.5f,
                lineSpacingMultiplier = 0.2f,
                curveAmount = -3f,
            ),
        )
        val t = withText.textOverlays.single()
        assertEquals(24f, t.strokeWidthPx)
        assertEquals(0f, t.strokeOpacity)
        assertEquals(1f, t.shadow.opacity)
        assertEquals(40f, t.shadow.blurRadius)
        assertEquals(30f, t.shadow.distance)
        assertEquals(-135f, t.shadow.angleDegrees, 0.001f)
        assertEquals(0f, t.glow.intensity)
        assertEquals(2f, t.glow.radius)
        assertEquals(1f, t.background.opacity)
        assertEquals(48f, t.background.cornerRadius)
        assertEquals(0f, t.background.paddingH)
        assertEquals(40f, t.background.paddingV)
        assertEquals(0.40f, t.letterSpacingEm)
        assertEquals(0.8f, t.lineSpacingMultiplier)
        assertEquals(-1f, t.curveAmount)

        // Verify updateTextOverlay clamps upper/lower bounds on the other side too
        val updatedText = TimelineOperations.updateTextOverlay(
            project = withText,
            overlay = t.copy(
                strokeOpacity = 2.5f,
                shadow = t.shadow.copy(opacity = -1f, blurRadius = -5f, distance = -2f, angleDegrees = -200f),
                glow = t.glow.copy(intensity = 4f, radius = 99f),
                background = t.background.copy(opacity = -0.5f, cornerRadius = -4f, paddingH = 120f, paddingV = -1f),
                letterSpacingEm = -0.5f,
                lineSpacingMultiplier = 9f,
                curveAmount = 4f,
            ),
        ).textOverlays.single()
        assertEquals(1f, updatedText.strokeOpacity)
        assertEquals(0f, updatedText.shadow.opacity)
        assertEquals(0f, updatedText.shadow.blurRadius)
        assertEquals(0f, updatedText.shadow.distance)
        assertEquals(160f, updatedText.shadow.angleDegrees, 0.001f)
        assertEquals(1f, updatedText.glow.intensity)
        assertEquals(50f, updatedText.glow.radius)
        assertEquals(0f, updatedText.background.opacity)
        assertEquals(0f, updatedText.background.cornerRadius)
        assertEquals(60f, updatedText.background.paddingH)
        assertEquals(0f, updatedText.background.paddingV)
        assertEquals(-0.05f, updatedText.letterSpacingEm)
        assertEquals(2.2f, updatedText.lineSpacingMultiplier)
        assertEquals(1f, updatedText.curveAmount)

        // Verify updateLyricStyle clamps shadow, glow, strokeWidthPx, letterSpacingEm
        val updatedLyric = TimelineOperations.updateLyricStyle(
            project = base,
            style = LyricStyleConfig(
                shadow = TextShadowConfig(enabled = true, opacity = 2f, blurRadius = 80f, distance = 50f, angleDegrees = 200f),
                glow = TextGlowConfig(enabled = true, intensity = 5f, radius = 0f),
                strokeWidthPx = 40f,
                letterSpacingEm = 0.9f,
            ),
        ).lyricStyle
        assertEquals(1f, updatedLyric.shadow.opacity)
        assertEquals(40f, updatedLyric.shadow.blurRadius)
        assertEquals(30f, updatedLyric.shadow.distance)
        assertEquals(-160f, updatedLyric.shadow.angleDegrees, 0.001f)
        assertEquals(1f, updatedLyric.glow.intensity)
        assertEquals(2f, updatedLyric.glow.radius)
        assertEquals(24f, updatedLyric.strokeWidthPx)
        assertEquals(0.40f, updatedLyric.letterSpacingEm)
    }

    @Test
    fun lyricTranslationAndDisplayModeOperationsWorkCleanly() {
        val cues = listOf(
            LyricCue(id = "c1", text = "Hola", startUs = 0L, endUs = 1_500_000L),
            LyricCue(id = "c2", text = "Mundo", startUs = 1_500_000L, endUs = 3_000_000L),
        )
        val base = baseProject().copy(lyricCues = cues)

        val single = TimelineOperations.updateLyricCueTranslation(base, "c1", "  Hello  ")
        assertEquals("Hello", single.lyricCues[0].translatedText)
        assertNull(single.lyricCues[1].translatedText)
        assertEquals(single, TimelineOperations.updateLyricCueTranslation(single, "c1", "Hello"))

        val cleared = TimelineOperations.updateLyricCueTranslation(single, "c1", "   ")
        assertNull(cleared.lyricCues[0].translatedText)

        val batch = TimelineOperations.applyLyricTranslations(
            project = base,
            translationsByCueId = mapOf("c1" to "Hello", "c2" to "World"),
            switchToMode = LyricDisplayMode.BILINGUAL_STACKED,
        )
        assertEquals("Hello", batch.lyricCues[0].translatedText)
        assertEquals("World", batch.lyricCues[1].translatedText)
        assertEquals(LyricDisplayMode.BILINGUAL_STACKED, batch.lyricStyle.displayMode)

        val switched = TimelineOperations.setLyricDisplayMode(batch, LyricDisplayMode.TRANSLATED_ONLY)
        assertEquals(LyricDisplayMode.TRANSLATED_ONLY, switched.lyricStyle.displayMode)
        assertEquals(switched, TimelineOperations.setLyricDisplayMode(switched, LyricDisplayMode.TRANSLATED_ONLY))

        val clampedScale = TimelineOperations.updateLyricStyle(
            project = base,
            style = LyricStyleConfig(translationFontScale = 2.5f),
        ).lyricStyle
        assertEquals(1.10f, clampedScale.translationFontScale, 0.001f)
    }
}
