package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricTranslationAlignerTest {

    @Test
    fun alignsByGreatestOverlapPreservingOriginalWordsAndJoinsMultipleSegments() {
        val orig1Words = listOf(
            LyricWord("Dil", 1_000_000L, 1_400_000L),
            LyricWord("khush", 1_500_000L, 2_000_000L),
            LyricWord("hai", 2_100_000L, 2_800_000L),
        )
        val originals = listOf(
            LyricCue(id = "c1", text = "Dil khush hai", startUs = 1_000_000L, endUs = 3_000_000L, words = orig1Words),
            LyricCue(id = "c2", text = "Aaj raat", startUs = 3_200_000L, endUs = 5_000_000L),
        )
        val translations = listOf(
            // Deliberately out of order to verify chronological join inside c1
            LyricCue(id = "t2", text = "so happy", startUs = 2_000_000L, endUs = 2_900_000L),
            LyricCue(id = "t1", text = "The heart is", startUs = 1_000_000L, endUs = 1_900_000L),
            LyricCue(id = "t3", text = "tonight", startUs = 3_300_000L, endUs = 4_900_000L),
        )

        val aligned = LyricTranslationAligner.alignTranslationsToOriginalCues(originals, translations)
        assertEquals(2, aligned.size)
        assertEquals("Dil khush hai", aligned[0].text)
        assertEquals(orig1Words, aligned[0].words)
        assertEquals("The heart is so happy", aligned[0].translatedText)
        assertEquals("Aaj raat", aligned[1].text)
        assertEquals("tonight", aligned[1].translatedText)
    }

    @Test
    fun fallsBackToNearestMidpointWithinOnePointFiveSecondsAndIgnoresFarSegments() {
        val originals = listOf(
            LyricCue(id = "c1", text = "First", startUs = 1_000_000L, endUs = 2_000_000L), // mid 1.5s
            LyricCue(id = "c2", text = "Later", startUs = 10_000_000L, endUs = 11_000_000L), // mid 10.5s
        )
        val translations = listOf(
            // Non-overlapping, drifted 0.9s after c1 midpoint (within 1.5s tolerance)
            LyricCue(id = "t1", text = "First EN", startUs = 2_200_000L, endUs = 2_600_000L),
            // Far away (mid 6.0s -> > 1.5s from both c1 and c2)
            LyricCue(id = "t2", text = "Stray EN", startUs = 5_800_000L, endUs = 6_200_000L),
        )

        val aligned = LyricTranslationAligner.alignTranslationsToOriginalCues(originals, translations)
        assertEquals("First EN", aligned[0].translatedText)
        assertNull(aligned[1].translatedText)
    }
}
