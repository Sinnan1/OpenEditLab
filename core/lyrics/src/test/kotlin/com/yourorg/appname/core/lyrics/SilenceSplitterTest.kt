package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SilenceSplitterTest {

    private val sampleRate = 16_000

    private fun toneSegment(durationSec: Double, amplitude: Float = 0.25f): FloatArray {
        val count = (durationSec * sampleRate).toInt()
        return FloatArray(count) { i ->
            (amplitude * sin(2.0 * PI * 440.0 * i / sampleRate)).toFloat()
        }
    }

    private fun silenceSegment(durationSec: Double): FloatArray =
        FloatArray((durationSec * sampleRate).toInt())

    @Test
    fun shortAudioUnderFiveSecondsReturnsSingleFullChunk() {
        val audio = toneSegment(2.0) + silenceSegment(1.0) + toneSegment(1.0) // 4s total
        val chunks = SilenceSplitter.splitSpeechChunks(audio, sampleRate = sampleRate)
        assertEquals(listOf(SpeechChunk(0, audio.size)), chunks)
    }

    @Test
    fun speechWithTwoSecondSilenceGapProducesTwoPaddedChunks() {
        val leadSilence = silenceSegment(1.0)
        val firstSpeech = toneSegment(1.5)
        val gapSilence = silenceSegment(2.0)
        val secondSpeech = toneSegment(1.5)
        val tailSilence = silenceSegment(1.0)
        val audio = leadSilence + firstSpeech + gapSilence + secondSpeech + tailSilence

        val chunks = SilenceSplitter.splitSpeechChunks(
            samples = audio,
            sampleRate = sampleRate,
            windowMs = 20,
            thresholdDb = -40f,
            minSilenceMs = 600,
            padMs = 250,
        )

        assertEquals(2, chunks.size)

        val padSamples = (sampleRate * 250) / 1_000 // 4000
        val firstSpeechStart = leadSilence.size
        val firstSpeechEnd = firstSpeechStart + firstSpeech.size
        assertEquals(firstSpeechStart - padSamples, chunks[0].startSample)
        assertEquals(firstSpeechEnd + padSamples, chunks[0].endSample)

        val secondSpeechStart = firstSpeechEnd + gapSilence.size
        val secondSpeechEnd = secondSpeechStart + secondSpeech.size
        assertEquals(secondSpeechStart - padSamples, chunks[1].startSample)
        assertEquals(secondSpeechEnd + padSamples, chunks[1].endSample)

        assertTrue(chunks[1].startSample > chunks[0].endSample)
    }

    @Test
    fun continuousSpeechReturnsSingleFullChunk() {
        // 90% speech, 10% silence -> >= 85% coverage guardrail
        val audio = toneSegment(5.4) + silenceSegment(0.6)
        val chunks = SilenceSplitter.splitSpeechChunks(audio, sampleRate = sampleRate)
        assertEquals(listOf(SpeechChunk(0, audio.size)), chunks)
    }

    @Test
    fun completelyQuietAudioFallsBackToSingleFullChunk() {
        val audio = silenceSegment(8.0)
        val chunks = SilenceSplitter.splitSpeechChunks(audio, sampleRate = sampleRate)
        assertEquals(listOf(SpeechChunk(0, audio.size)), chunks)
    }

    @Test
    fun shiftCuesByOffsetShiftsCuesAndNestedWords() {
        val cues = listOf(
            LyricCue(
                id = "c1",
                text = "hello world",
                startUs = 100_000L,
                endUs = 1_200_000L,
                words = listOf(
                    LyricWord(text = "hello", startUs = 100_000L, endUs = 600_000L),
                    LyricWord(text = "world", startUs = 650_000L, endUs = 1_200_000L),
                ),
            ),
        )

        val offsetUs = 3_500_000L
        val shifted = SilenceSplitter.shiftCuesByOffset(cues, offsetUs)
        assertEquals(1, shifted.size)
        val cue = shifted.single()
        assertEquals(3_600_000L, cue.startUs)
        assertEquals(4_700_000L, cue.endUs)
        assertEquals(3_600_000L, cue.words[0].startUs)
        assertEquals(4_100_000L, cue.words[0].endUs)
        assertEquals(4_150_000L, cue.words[1].startUs)
        assertEquals(4_700_000L, cue.words[1].endUs)
    }
}
