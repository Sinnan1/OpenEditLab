package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.AdjustmentParams
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.EffectNode
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.LyricStylePreset
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.VideoClip
import com.yourorg.appname.core.model.VideoTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CompositionBuildKeyTest {

    private fun sampleProject(): Project = Project(
        id = "proj-1",
        name = "Key Test",
        aspectRatio = AspectRatio.PORTRAIT_9_16,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
        videoClips = listOf(
            VideoClip(
                id = "v1",
                sourceUri = "file:///v1.mp4",
                sourceDurationUs = 5_000_000L,
                trimStartUs = 0L,
                trimEndUs = 5_000_000L,
                volume = 1f,
                hasAudio = true,
                effects = listOf(EffectNode(id = "e1", effectId = "bw_film", intensity = 0.5f)),
            ),
        ),
        audioClips = listOf(
            AudioClip(
                id = "a1",
                sourceUri = "file:///bgm.m4a",
                sourceDurationUs = 10_000_000L,
                timelineStartUs = 0L,
                trimStartUs = 0L,
                trimEndUs = 10_000_000L,
                volume = 0.8f,
            ),
        ),
        imageOverlays = listOf(
            ImageOverlay(
                id = "o1",
                sourceUri = "file:///logo.png",
                startUs = 0L,
                endUs = 3_000_000L,
                xNorm = 0.5f,
                yNorm = 0.5f,
                scale = 0.4f,
            ),
        ),
        textOverlays = listOf(
            TextOverlay(
                id = "t1",
                text = "Tap to edit",
                startUs = 0L,
                endUs = 3_000_000L,
            ),
        ),
    )

    @Test
    fun ignoresTransientAndLiveUniformChanges() {
        val base = sampleProject()
        val baseKey = CompositionBuildKey.fromProject(base)

        val renamedOrSaved = base.copy(name = "New Title", updatedAtEpochMs = 999_999L)
        assertEquals(baseKey, CompositionBuildKey.fromProject(renamedOrSaved))

        val adjusted = base.copy(
            videoClips = listOf(
                base.videoClips.single().copy(
                    adjustments = AdjustmentParams(exposure = 0.4f, contrast = -0.2f),
                    effects = listOf(EffectNode(id = "e1", effectId = "bw_film", intensity = 0.9f)),
                    transform = VideoTransform(
                        scale = 2.4f,
                        offsetXNorm = 0.3f,
                        offsetYNorm = -0.2f,
                        rotationDegrees = 18f,
                    ),
                ),
            ),
        )
        assertEquals(baseKey, CompositionBuildKey.fromProject(adjusted))

        val transformedOverlay = base.copy(
            imageOverlays = listOf(
                base.imageOverlays.single().copy(
                    xNorm = 0.2f,
                    yNorm = 0.8f,
                    scale = 0.9f,
                    rotationDegrees = 45f,
                    opacity = 0.5f,
                ),
            ),
        )
        assertEquals(baseKey, CompositionBuildKey.fromProject(transformedOverlay))

        val editedTextAndStyle = base.copy(
            textOverlays = listOf(
                base.textOverlays.single().copy(
                    text = "Updated text!",
                    fontId = "serif",
                    animation = TextAnimation.POP,
                    xNorm = 0.3f,
                ),
            ),
            lyricStyle = LyricStyleConfig(preset = LyricStylePreset.BOLD_REEL),
        )
        assertEquals(baseKey, CompositionBuildKey.fromProject(editedTextAndStyle))
    }

    @Test
    fun changesOnStructuralEdits() {
        val base = sampleProject()
        val changedCut = base.copy(videoClips = base.videoClips.map {
            it.copy(outTransition = com.yourorg.appname.core.model.TransitionNode("test", "FLASH"))
        })
        assertNotEquals(CompositionBuildKey.fromProject(base), CompositionBuildKey.fromProject(changedCut))
        val baseKey = CompositionBuildKey.fromProject(base)

        assertNotEquals(
            baseKey,
            CompositionBuildKey.fromProject(base.copy(aspectRatio = AspectRatio.LANDSCAPE_16_9)),
        )
        assertNotEquals(
            baseKey,
            CompositionBuildKey.fromProject(
                base.copy(videoClips = listOf(base.videoClips.single().copy(trimEndUs = 4_000_000L))),
            ),
        )
        assertNotEquals(
            baseKey,
            CompositionBuildKey.fromProject(
                base.copy(audioClips = listOf(base.audioClips.single().copy(volume = 0.3f))),
            ),
        )

        // Adding/removing overlays, text, or lyrics must NOT change CompositionBuildKey in preview
        assertEquals(baseKey, CompositionBuildKey.fromProject(base.copy(imageOverlays = emptyList())))
        assertEquals(baseKey, CompositionBuildKey.fromProject(base.copy(textOverlays = emptyList())))
        assertEquals(
            baseKey,
            CompositionBuildKey.fromProject(
                base.copy(
                    lyricCues = listOf(
                        LyricCue(id = "l1", text = "First lyric", startUs = 1_000_000L, endUs = 2_500_000L),
                    ),
                ),
            ),
        )
    }
}
