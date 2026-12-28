package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMixBufferTest {

    @Test
    fun transcriptionUsesAudioEndOnlyWhenThereIsNoVideo() {
        val song = AudioClip("s", "song", 20_000_000, timelineStartUs = 2_000_000, trimStartUs = 5_000_000)
        val draft = Project(id = "p", name = "test", aspectRatio = AspectRatio.SQUARE_1_1,
            createdAtEpochMs = 0, updatedAtEpochMs = 0, audioClips = listOf(song))
        val music = AudioTranscriptionSource.MUSIC_TRACKS_ONLY
        assertEquals(17_000_000L, draft.transcriptionDurationUs(music))
        val project = draft.copy(videoClips = listOf(VideoClip("v", "video", 10_000_000)))
        assertEquals(10_000_000L, project.transcriptionDurationUs(music))
        val outside = project.copy(audioClips = listOf(song.copy(timelineStartUs = 10_000_000)))
        val muted = project.copy(audioClips = listOf(song.copy(volume = 0f)))
        assertTrue(runCatching { outside.transcriptionDurationUs(music) }.exceptionOrNull()?.message.orEmpty().contains("Move"))
        assertTrue(runCatching { muted.transcriptionDurationUs(music) }.exceptionOrNull()?.message.orEmpty().contains("muted"))
        assertEquals(10_000_000L, muted.transcriptionDurationUs(AudioTranscriptionSource.TIMELINE_MIX))
    }

    @Test
    fun mixesOffsetScaledAudioAndClipsToVideoDurationWithHardClamp() {
        // 2 seconds at 16kHz = 32,000 samples (e.g. silent video track)
        val mix = AudioMixBuffer.fromDurationUs(2_000_000L)
        assertEquals(32_000, mix.totalSamples)

        // Add a 3-second audio clip starting at 1.0s (sample 16,000) with gain 0.5
        val bgm = FloatArray(48_000) { 0.8f }
        mix.mixIn(bgm, startSample = 16_000, gain = 0.5f)

        // Add an overlapping loud voice track starting at 1.5s (sample 24,000) with gain 1.0
        val voice = FloatArray(16_000) { 0.9f }
        mix.mixIn(voice, startSample = 24_000, gain = 1.0f)

        // Muted track should contribute nothing
        val muted = FloatArray(16_000) { -1f }
        mix.mixIn(muted, startSample = 0, gain = 0f)

        val result = mix.buildClamped()
        // Length remains strictly bounded to 2.0s video duration
        assertEquals(32_000, result.size)
        // First second stays silent (muted clip skipped)
        assertEquals(0f, result[0], 0.0001f)
        assertEquals(0f, result[15_999], 0.0001f)
        // 1.0s..1.5s has bgm * 0.5 = 0.4
        assertEquals(0.4f, result[16_000], 0.0001f)
        assertEquals(0.4f, result[23_999], 0.0001f)
        // 1.5s..2.0s sums 0.4 + 0.9 = 1.3, clamped to 1.0
        assertEquals(1.0f, result[24_000], 0.0001f)
        assertEquals(1.0f, result[31_999], 0.0001f)
        assertTrue(result.all { it in -1f..1f })
    }

    @Test
    fun negativeValuesClampAndPastEndStartIsIgnored() {
        val mix = AudioMixBuffer(10)
        mix.mixIn(FloatArray(5) { -0.9f }, startSample = 0, gain = 2f)
        mix.mixIn(FloatArray(5) { 0.5f }, startSample = 10, gain = 1f)

        val result = mix.buildClamped()
        assertEquals(-1f, result[0], 0.0001f)
        assertEquals(-1f, result[4], 0.0001f)
        assertEquals(0f, result[5], 0.0001f)
        assertEquals(0f, result[9], 0.0001f)
    }

    @Test
    fun mixTracksRespectsAudioTranscriptionSourceSelection() {
        val videoTrack = PreDecodedTrack(samples = FloatArray(16_000) { 0.25f }, startSample = 0, gain = 1f)
        val audioTrack = PreDecodedTrack(samples = FloatArray(16_000) { 0.4f }, startSample = 0, gain = 1f)

        val mixResult = AudioMixBuffer.mixTracks(
            totalDurationUs = 1_000_000L,
            videoTracks = listOf(videoTrack),
            audioTracks = listOf(audioTrack),
            source = AudioTranscriptionSource.TIMELINE_MIX,
        )
        assertEquals(16_000, mixResult.samples.size)
        assertEquals(0.65f, mixResult.samples[0], 0.0001f)
        assertEquals(16_000, mixResult.videoTrackSamples)
        assertEquals(16_000, mixResult.audioTrackSamples)

        val musicOnlyResult = AudioMixBuffer.mixTracks(
            totalDurationUs = 1_000_000L,
            videoTracks = listOf(videoTrack),
            audioTracks = listOf(audioTrack),
            source = AudioTranscriptionSource.MUSIC_TRACKS_ONLY,
        )
        assertEquals(0.4f, musicOnlyResult.samples[0], 0.0001f)
        assertEquals(0, musicOnlyResult.videoTrackSamples)
        assertEquals(16_000, musicOnlyResult.audioTrackSamples)

        val videoOnlyResult = AudioMixBuffer.mixTracks(
            totalDurationUs = 1_000_000L,
            videoTracks = listOf(videoTrack),
            audioTracks = listOf(audioTrack),
            source = AudioTranscriptionSource.VIDEO_ONLY,
        )
        assertEquals(0.25f, videoOnlyResult.samples[0], 0.0001f)
        assertEquals(16_000, videoOnlyResult.videoTrackSamples)
        assertEquals(0, videoOnlyResult.audioTrackSamples)
    }
}
