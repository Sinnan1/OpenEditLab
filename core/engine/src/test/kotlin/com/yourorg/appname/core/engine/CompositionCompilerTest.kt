package com.yourorg.appname.core.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.VideoClip
import com.yourorg.appname.core.model.VideoTransform
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import com.yourorg.appname.core.shaders.VideoTransformEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class CompositionCompilerTest {

    private val compiler = CompositionCompiler()

    @Test
    fun transitionPassIsSharedAcrossCutsAndAbsentWithoutTransitions() {
        val clips = listOf(clip("a", false), clip("b", false), clip("c", false))
        val base = project(clips)
        assertTrue(compiler.compile(base)!!.effects.videoEffects.isEmpty())
        val edit = com.yourorg.appname.core.model.TimelineOperations.setTransition(
            base, "a", com.yourorg.appname.core.model.CutStyle.SPIN, 400_000L, true)
        val result = compiler.compile(edit)!!
        assertTrue(result.effects.videoEffects.single() is com.yourorg.appname.core.shaders.CutEffect)
        assertEquals(3, result.sequences.first().editedMediaItems.size)
    }

    @Test
    fun fadesAtUnityVolumeStillInstallAudioProcessor() {
        val sound = AudioClip("fade", "file:///fade.wav", 9_000_000L,
            timelineStartUs = 500_000L, fadeInUs = 500_000L, fadeOutUs = 3_000_000L)
        val composition = compiler.compile(project(
            clips = listOf(clip("video", hasAudio = false)),
            audioClips = listOf(sound),
        ))!!
        val item = composition.sequences.last().editedMediaItems.last()
        assertEquals(1_500_000L, item.mediaItem.clippingConfiguration.endPositionUs)
        assertTrue(item.effects.audioProcessors.single() is GainProcessor)
    }

    private fun project(
        clips: List<VideoClip>,
        aspectRatio: AspectRatio = AspectRatio.PORTRAIT_9_16,
        audioClips: List<AudioClip> = emptyList(),
        imageOverlays: List<ImageOverlay> = emptyList(),
        textOverlays: List<TextOverlay> = emptyList(),
        lyricCues: List<LyricCue> = emptyList(),
    ): Project = Project(
        id = "proj-1",
        name = "Compile Test",
        aspectRatio = aspectRatio,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
        videoClips = clips,
        audioClips = audioClips,
        imageOverlays = imageOverlays,
        textOverlays = textOverlays,
        lyricCues = lyricCues,
    )

    private fun clip(
        id: String,
        hasAudio: Boolean,
        durationUs: Long = 2_000_000L,
        volume: Float = 1f,
    ): VideoClip = VideoClip(
        id = id,
        sourceUri = "file:///$id.mp4",
        sourceDurationUs = durationUs,
        trimStartUs = 0L,
        trimEndUs = durationUs,
        hasAudio = hasAudio,
        volume = volume,
    )

    @Test
    fun emptyProjectReturnsNull() {
        assertNull(compiler.compile(project(emptyList())))
    }

    @Test
    fun singleClipWithAudioBuildsAudioAndVideoSequence() {
        val composition = compiler.compile(project(listOf(clip("c1", hasAudio = true))))
        assertNotNull(composition)

        val sequence = composition!!.sequences.single()
        assertEquals(1, sequence.editedMediaItems.size)
        assertFalse(sequence.editedMediaItems[0].removeAudio)
        assertTrue(sequence.trackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertTrue(sequence.trackTypes.contains(C.TRACK_TYPE_VIDEO))
    }

    @Test
    fun mixedAudioAndSilentClipsDoNotThrowAndSetRemoveAudioPerClip() {
        val composition = compiler.compile(
            project(
                listOf(
                    clip("c1", hasAudio = true),
                    clip("c2", hasAudio = false),
                    clip("c3", hasAudio = true),
                ),
            ),
        )
        assertNotNull(composition)

        val sequence = composition!!.sequences.single()
        assertEquals(3, sequence.editedMediaItems.size)
        assertFalse(sequence.editedMediaItems[0].removeAudio)
        assertTrue(sequence.editedMediaItems[1].removeAudio)
        assertFalse(sequence.editedMediaItems[2].removeAudio)
        assertTrue(sequence.trackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertTrue(sequence.trackTypes.contains(C.TRACK_TYPE_VIDEO))
    }

    @Test
    fun allSilentClipsBuildVideoOnlySequence() {
        val composition = compiler.compile(
            project(
                listOf(
                    clip("c1", hasAudio = false),
                    clip("c2", hasAudio = false),
                ),
                aspectRatio = AspectRatio.LANDSCAPE_16_9,
            ),
        )
        assertNotNull(composition)

        val sequence = composition!!.sequences.single()
        assertEquals(2, sequence.editedMediaItems.size)
        assertTrue(sequence.editedMediaItems.all { it.removeAudio })
        assertFalse(sequence.trackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertTrue(sequence.trackTypes.contains(C.TRACK_TYPE_VIDEO))
    }

    @Test
    fun videoClipMuteAndNonUnityVolumeUseRemoveAudioAndGainProcessor() {
        val composition = compiler.compile(
            project(
                listOf(
                    clip("c1", hasAudio = true, volume = 0f),
                    clip("c2", hasAudio = true, volume = 1.5f),
                    clip("c3", hasAudio = true, volume = 1.0f),
                ),
            ),
        )
        assertNotNull(composition)
        val items = composition!!.sequences.single().editedMediaItems

        assertTrue(items[0].removeAudio)
        assertTrue(items[0].effects.audioProcessors.isEmpty())

        assertFalse(items[1].removeAudio)
        assertEquals(1, items[1].effects.audioProcessors.size)
        assertTrue(items[1].effects.audioProcessors[0] is GainProcessor)

        assertFalse(items[2].removeAudio)
        assertTrue(items[2].effects.audioProcessors.isEmpty())
    }

    @Test
    fun audioLayerSequenceAddsLeadingGapAndClampsPastVideoEnd() {
        val audio1 = AudioClip(
            id = "a1",
            sourceUri = "file:///bgm.m4a",
            sourceDurationUs = 10_000_000L,
            timelineStartUs = 1_500_000L,
            trimStartUs = 500_000L,
            trimEndUs = 8_500_000L,
            volume = 0.6f,
        )
        val audioPastEnd = AudioClip(
            id = "a2",
            sourceUri = "file:///late.m4a",
            sourceDurationUs = 2_000_000L,
            timelineStartUs = 5_000_000L,
            trimStartUs = 0L,
            trimEndUs = 2_000_000L,
        )
        val audioMuted = AudioClip(
            id = "a3",
            sourceUri = "file:///muted.m4a",
            sourceDurationUs = 2_000_000L,
            timelineStartUs = 0L,
            trimStartUs = 0L,
            trimEndUs = 2_000_000L,
            volume = 0f,
        )

        val composition = compiler.compile(
            project(
                clips = listOf(clip("v1", hasAudio = true, durationUs = 4_000_000L)),
                audioClips = listOf(audio1, audioPastEnd, audioMuted),
            ),
        )
        assertNotNull(composition)
        // Video sequence + 1 audible in-range audio sequence
        assertEquals(2, composition!!.sequences.size)

        val audioSeq = composition.sequences[1]
        assertEquals(setOf(C.TRACK_TYPE_AUDIO), audioSeq.trackTypes)
        // Gap item + audio item
        assertEquals(2, audioSeq.editedMediaItems.size)
        assertEquals(1_500_000L, audioSeq.editedMediaItems[0].durationUs)

        val editedAudio = audioSeq.editedMediaItems[1]
        assertTrue(editedAudio.removeVideo)
        assertEquals(1, editedAudio.effects.audioProcessors.size)
        assertTrue(editedAudio.effects.audioProcessors[0] is GainProcessor)
        // Clamped so clip ends at totalVideoDurationUs (4s - 1.5s = 2.5s after 0.5s trimStart -> 3.0s)
        val clipping = editedAudio.mediaItem.clippingConfiguration
        assertEquals(500_000L, clipping.startPositionUs)
        assertEquals(3_000_000L, clipping.endPositionUs)
    }

    @Test
    fun imageOverlaysAttachOverlayEffectOnlyWhenPresentAndCacheProvided() {
        val overlay = ImageOverlay(
            id = "o1",
            sourceUri = "file:///logo.png",
            startUs = 0L,
            endUs = 2_000_000L,
        )
        val cache = OverlayBitmapCache(context = DummyContextHolder.createMockContext())

        val withoutOverlay = compiler.compile(
            project(listOf(clip("v1", hasAudio = true))),
            overlayBitmapCache = cache,
        )
        assertTrue(withoutOverlay!!.effects.videoEffects.none { it is OverlayEffect })

        val withOverlayNoCache = compiler.compile(
            project(listOf(clip("v1", hasAudio = true)), imageOverlays = listOf(overlay)),
            overlayBitmapCache = null,
        )
        assertTrue(withOverlayNoCache!!.effects.videoEffects.none { it is OverlayEffect })

        val withOverlay = compiler.compile(
            project(listOf(clip("v1", hasAudio = true)), imageOverlays = listOf(overlay)),
            overlayBitmapCache = cache,
        )
        assertTrue(withOverlay!!.effects.videoEffects.any { it is OverlayEffect })
        assertTrue(withOverlay.effects.videoEffects.first() is com.yourorg.appname.core.overlays.LayerCompositeEffect)
    }

    @Test
    fun overlayEffectAttachesForTextOverlaysOrLyricsAlone() {
        val cache = OverlayBitmapCache(context = DummyContextHolder.createMockContext())
        val textOverlay = TextOverlay(
            id = "t1",
            text = "Hello",
            startUs = 0L,
            endUs = 2_000_000L,
        )
        val lyricCue = LyricCue(
            id = "l1",
            text = "Singing line",
            startUs = 0L,
            endUs = 2_000_000L,
        )

        val withTextOnly = compiler.compile(
            project(listOf(clip("v1", hasAudio = true)), textOverlays = listOf(textOverlay)),
            overlayBitmapCache = cache,
        )
        assertTrue(withTextOnly!!.effects.videoEffects.any { it is OverlayEffect })

        val withLyricsOnly = compiler.compile(
            project(listOf(clip("v1", hasAudio = true)), lyricCues = listOf(lyricCue)),
            overlayBitmapCache = cache,
        )
        assertTrue(withLyricsOnly!!.effects.videoEffects.any { it is OverlayEffect })

        // Preview mode (live providers supplied) ALWAYS attaches OverlayEffect even when empty
        val previewEmpty = compiler.compile(
            project(listOf(clip("v1", hasAudio = true))),
            overlayBitmapCache = cache,
            liveLyricCuesProvider = { emptyList() },
        )
        assertTrue(previewEmpty!!.effects.videoEffects.any { it is OverlayEffect })
        assertTrue(previewEmpty.effects.videoEffects.first() is com.yourorg.appname.core.overlays.LayerCompositeEffect)

        // Export mode (no live providers) SKIPS OverlayEffect when overlays/text/lyrics are empty
        val exportEmpty = compiler.compile(
            project(listOf(clip("v1", hasAudio = true))),
            overlayBitmapCache = cache,
        )
        assertTrue(exportEmpty!!.effects.videoEffects.none { it is OverlayEffect })
    }

    @Test
    fun presentationPrecedesVideoTransformEffectPerClipAndSkipsIdentityOnExport() {
        val identityClip = clip("v1", hasAudio = true)
        val zoomedClip = clip("v2", hasAudio = true).copy(
            transform = VideoTransform(scale = 2.0f, offsetXNorm = 0.1f),
        )
        val cache = OverlayBitmapCache(context = DummyContextHolder.createMockContext())
        val overlay = ImageOverlay(id = "o1", sourceUri = "file:///logo.png", startUs = 0L, endUs = 2_000_000L)
        val audio = AudioClip(
            id = "a1",
            sourceUri = "file:///bgm.m4a",
            sourceDurationUs = 4_000_000L,
            timelineStartUs = 0L,
            trimStartUs = 0L,
            trimEndUs = 4_000_000L,
        )

        val exportComp = compiler.compile(
            project(
                clips = listOf(identityClip, zoomedClip),
                audioClips = listOf(audio),
                imageOverlays = listOf(overlay),
            ),
            liveVideoTransformLookup = null,
            overlayBitmapCache = cache,
        )
        assertNotNull(exportComp)
        assertEquals(2, exportComp!!.sequences.size)
        assertTrue(exportComp.effects.videoEffects.any { it is OverlayEffect })
        assertTrue(exportComp.effects.videoEffects.none { it is Presentation })

        val items = exportComp.sequences[0].editedMediaItems
        val v1Effects = items[0].effects.videoEffects
        val v2Effects = items[1].effects.videoEffects

        // First effect is Presentation, second is VideoTransformEffect
        assertTrue(v1Effects[0] is Presentation)
        assertTrue(v1Effects[1] is VideoTransformEffect)
        assertTrue((v1Effects[1] as VideoTransformEffect).isNoOp(720, 1280))

        assertTrue(v2Effects[0] is Presentation)
        assertTrue(v2Effects[1] is VideoTransformEffect)
        assertFalse((v2Effects[1] as VideoTransformEffect).isNoOp(720, 1280))
    }

    private object DummyContextHolder {
        fun createMockContext(): android.content.Context = android.content.ContextWrapper(null)
    }
}
