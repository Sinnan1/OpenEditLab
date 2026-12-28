package com.yourorg.appname.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperWordGrouperTest {

    @Test
    fun mergesBpeSubwordsSkipsSpecialTokensAndPrefersDtw() {
        val segments = listOf(
            RawWhisperSegment(
                startUs = 0L,
                endUs = 2_000_000L,
                text = "Hello world",
                tokens = listOf(
                    RawWhisperToken(text = "[_BEG_]", t0Us = 0L, t1Us = 0L, tDtwUs = -1L, isSpecial = true),
                    RawWhisperToken(text = " Hel", t0Us = 100_000L, t1Us = 300_000L, tDtwUs = 150_000L, isSpecial = false),
                    RawWhisperToken(text = "lo", t0Us = 300_000L, t1Us = 600_000L, tDtwUs = 350_000L, isSpecial = false),
                    RawWhisperToken(text = " world", t0Us = 700_000L, t1Us = 1_500_000L, tDtwUs = 800_000L, isSpecial = false),
                    RawWhisperToken(text = "[_EOT_]", t0Us = 1_500_000L, t1Us = 1_500_000L, tDtwUs = -1L, isSpecial = true),
                ),
            ),
        )

        val cues = WhisperWordGrouper.groupSegments(segments)
        assertEquals(1, cues.size)
        val cue = cues.single()
        assertEquals("Hello world", cue.text)
        assertEquals(2, cue.words.size)

        // Prefers DTW timestamp for word start and maintains monotonic bounds
        assertEquals("Hello", cue.words[0].text)
        assertEquals(150_000L, cue.words[0].startUs)
        assertEquals(600_000L, cue.words[0].endUs)

        assertEquals("world", cue.words[1].text)
        assertEquals(800_000L, cue.words[1].startUs)
        assertEquals(1_500_000L, cue.words[1].endUs)
        assertTrue(cue.words[1].startUs >= cue.words[0].endUs)
    }

    @Test
    fun fallsBackToT0WhenDtwUnavailable() {
        val segments = listOf(
            RawWhisperSegment(
                startUs = 500_000L,
                endUs = 2_000_000L,
                text = "Test",
                tokens = listOf(
                    RawWhisperToken(text = " Test", t0Us = 600_000L, t1Us = 1_100_000L, tDtwUs = -1L, isSpecial = false),
                ),
            ),
        )

        val cues = WhisperWordGrouper.groupSegments(segments)
        assertEquals(1, cues.size)
        assertEquals(600_000L, cues.single().words.single().startUs)
        assertEquals(1_100_000L, cues.single().words.single().endUs)
    }
}
