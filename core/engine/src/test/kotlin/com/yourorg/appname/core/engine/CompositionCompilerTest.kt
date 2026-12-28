package com.yourorg.appname.core.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class CompositionCompilerTest {

    private val compiler = CompositionCompiler()

    private fun project(
        clips: List<VideoClip>,
        aspectRatio: AspectRatio = AspectRatio.PORTRAIT_9_16,
    ): Project = Project(
        id = "proj-1",
        name = "Compile Test",
        aspectRatio = aspectRatio,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
        videoClips = clips,
    )

    private fun clip(
        id: String,
        hasAudio: Boolean,
        durationUs: Long = 2_000_000L,
    ): VideoClip = VideoClip(
        id = id,
        sourceUri = "file:///$id.mp4",
        sourceDurationUs = durationUs,
        trimStartUs = 0L,
        trimEndUs = durationUs,
        hasAudio = hasAudio,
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
}
