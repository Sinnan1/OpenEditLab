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

    @Test
    fun stripsNonSpeechMarkersAndDropsEmptyCues() {
        val segments = listOf(
            // Single token [BLANK_AUDIO]
            RawWhisperSegment(
                startUs = 0L,
                endUs = 2_000_000L,
                text = "[BLANK_AUDIO]",
                tokens = listOf(
                    RawWhisperToken(text = " [BLANK_AUDIO]", t0Us = 0L, t1Us = 1_000_000L, tDtwUs = -1L, isSpecial = false),
                ),
            ),
            // Split BPE tokens forming [BLANK_AUDIO]
            RawWhisperSegment(
                startUs = 2_000_000L,
                endUs = 4_000_000L,
                text = " [BLANK_AUDIO]",
                tokens = listOf(
                    RawWhisperToken(text = " [", t0Us = 2_000_000L, t1Us = 2_100_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = "BL", t0Us = 2_100_000L, t1Us = 2_200_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = "ANK", t0Us = 2_200_000L, t1Us = 2_300_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = "_", t0Us = 2_300_000L, t1Us = 2_400_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = "AUDIO", t0Us = 2_400_000L, t1Us = 2_500_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = "]", t0Us = 2_500_000L, t1Us = 2_600_000L, tDtwUs = -1L, isSpecial = false),
                ),
            ),
            // Parenthesized (silence) and [MUSIC] with no tokens
            RawWhisperSegment(
                startUs = 4_000_000L,
                endUs = 5_000_000L,
                text = "(silence) [MUSIC]",
                tokens = emptyList(),
            ),
            // Mixed marker + real speech must preserve real speech only
            RawWhisperSegment(
                startUs = 5_000_000L,
                endUs = 7_000_000L,
                text = "[MUSIC] Singing out loud (applause)",
                tokens = listOf(
                    RawWhisperToken(text = " [MUSIC]", t0Us = 5_000_000L, t1Us = 5_200_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = " Singing", t0Us = 5_300_000L, t1Us = 5_800_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = " out", t0Us = 5_800_000L, t1Us = 6_100_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = " loud", t0Us = 6_100_000L, t1Us = 6_700_000L, tDtwUs = -1L, isSpecial = false),
                    RawWhisperToken(text = " (applause)", t0Us = 6_700_000L, t1Us = 7_000_000L, tDtwUs = -1L, isSpecial = false),
                ),
            ),
        )

        val cues = WhisperWordGrouper.groupSegments(segments)
        assertEquals(1, cues.size)
        assertEquals("Singing out loud", cues.single().text)
        assertEquals(listOf("Singing", "out", "loud"), cues.single().words.map { it.text })
    }
}
