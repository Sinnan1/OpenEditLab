package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricDisplayMode
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.LyricStylePreset
import com.yourorg.appname.core.model.LyricWord
import com.yourorg.appname.core.model.TextAlignment
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextBackgroundConfig
import com.yourorg.appname.core.model.TextCase
import com.yourorg.appname.core.model.TextGlowConfig
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.TextShadowConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextAndLyricResolverTest {

    @Test
    fun filtersTextOverlaysByWindowOpacityAndSortsByZIndexThenId() {
        val overlays = listOf(
            TextOverlay(id = "top", text = "Top", startUs = 1_000_000L, endUs = 3_000_000L, zIndex = 4),
            TextOverlay(id = "b", text = "B", startUs = 1_000_000L, endUs = 3_000_000L, zIndex = 1),
            TextOverlay(id = "a", text = "A", startUs = 1_000_000L, endUs = 3_000_000L, zIndex = 1),
            TextOverlay(id = "hidden", text = "Hidden", startUs = 1_000_000L, endUs = 3_000_000L, opacity = 0f),
            TextOverlay(id = "blank", text = "   ", startUs = 1_000_000L, endUs = 3_000_000L),
            TextOverlay(id = "later", text = "Later", startUs = 3_000_000L, endUs = 5_000_000L),
        )

        assertTrue(TextAndLyricResolver.resolveActiveTextOverlays(overlays, 999_999L).isEmpty())
        assertEquals(
            listOf("a", "b", "top"),
            TextAndLyricResolver.resolveActiveTextOverlays(overlays, 1_000_000L).map { it.overlay.id },
        )
        assertEquals(
            listOf("later"),
            TextAndLyricResolver.resolveActiveTextOverlays(overlays, 3_000_000L).map { it.overlay.id },
        )
    }

    @Test
    fun entranceAnimationProgressQuantizesOver250msAndSettlesToOne() {
        assertEquals(1f, TextAndLyricResolver.computeEntranceProgress(TextAnimation.NONE, 0L))
        assertEquals(0f, TextAndLyricResolver.computeEntranceProgress(TextAnimation.FADE, 0L))
        assertEquals(
            TextAndLyricResolver.computeEntranceProgress(TextAnimation.POP, 30_000L),
            TextAndLyricResolver.computeEntranceProgress(TextAnimation.POP, 45_000L),
        )
        assertTrue(TextAndLyricResolver.computeEntranceProgress(TextAnimation.SLIDE_UP, 120_000L) in 0.4f..0.6f)
        assertEquals(1f, TextAndLyricResolver.computeEntranceProgress(TextAnimation.FADE, 250_000L))
        assertEquals(1f, TextAndLyricResolver.computeEntranceProgress(TextAnimation.POP, 1_000_000L))
    }

    @Test
    fun resolvesActiveLyricAndActiveWordIndex() {
        val cues = listOf(
            LyricCue(
                id = "c1",
                text = "Hello world",
                startUs = 1_000_000L,
                endUs = 2_500_000L,
                words = listOf(
                    LyricWord("Hello", 1_000_000L, 1_600_000L),
                    LyricWord("world", 1_700_000L, 2_400_000L),
                ),
            ),
            LyricCue(
                id = "c2",
                text = "No word timings",
                startUs = 2_500_000L,
                endUs = 4_000_000L,
            ),
        )

        assertNull(TextAndLyricResolver.resolveActiveLyric(cues, 500_000L))

        val firstWord = TextAndLyricResolver.resolveActiveLyric(cues, 1_200_000L)
        assertNotNull(firstWord)
        assertEquals("c1", firstWord!!.cue.id)
        assertEquals(0, firstWord.wordIndex)

        val gapBetweenWords = TextAndLyricResolver.resolveActiveLyric(cues, 1_650_000L)
        assertEquals(-1, gapBetweenWords!!.wordIndex)

        val secondWord = TextAndLyricResolver.resolveActiveLyric(cues, 1_900_000L)
        assertEquals(1, secondWord!!.wordIndex)

        val noWordsCue = TextAndLyricResolver.resolveActiveLyric(cues, 2_500_000L)
        assertEquals("c2", noWordsCue!!.cue.id)
        assertEquals(-1, noWordsCue.wordIndex)
    }

    @Test
    fun signatureIsDeterministicAndSensitiveToTextLyricAndStyleChanges() {
        val text = ActiveTextOverlay(
            overlay = TextOverlay(id = "t1", text = "Yo", startUs = 0L, endUs = 2_000_000L, animation = TextAnimation.FADE),
            animProgress = 0.48f,
        )
        val lyric = ActiveLyric(
            cue = LyricCue(id = "l1", text = "One two", startUs = 0L, endUs = 2_000_000L),
            wordIndex = 0,
        )
        val style = LyricStyleConfig(preset = LyricStylePreset.KARAOKE_HIGHLIGHT)

        assertEquals("", TextAndLyricResolver.computeTextAndLyricSignature(emptyList(), null, style))

        val sig1 = TextAndLyricResolver.computeTextAndLyricSignature(listOf(text), lyric, style)
        val sig2 = TextAndLyricResolver.computeTextAndLyricSignature(listOf(text), lyric, style)
        assertEquals(sig1, sig2)

        assertNotEquals(
            sig1,
            TextAndLyricResolver.computeTextAndLyricSignature(listOf(text.copy(animProgress = 0.6f)), lyric, style),
        )
        assertNotEquals(
            sig1,
            TextAndLyricResolver.computeTextAndLyricSignature(listOf(text), lyric.copy(wordIndex = 1), style),
        )
        assertNotEquals(
            sig1,
            TextAndLyricResolver.computeTextAndLyricSignature(
                listOf(text),
                lyric,
                style.copy(preset = LyricStylePreset.PILL_BOX),
            ),
        )
    }

    @Test
    fun signatureReflectsEveryNewTextAndLyricStudioProperty() {
        val baseOverlay = TextOverlay(id = "t1", text = "Studio", startUs = 0L, endUs = 2_000_000L)
        val baseText = ActiveTextOverlay(overlay = baseOverlay, animProgress = 1f)
        val baseLyric = ActiveLyric(
            cue = LyricCue(id = "l1", text = "Beat", startUs = 0L, endUs = 2_000_000L),
            wordIndex = 0,
        )
        val baseStyle = LyricStyleConfig()
        val baseSig = TextAndLyricResolver.computeTextAndLyricSignature(listOf(baseText), baseLyric, baseStyle)

        val mutatedOverlays = listOf(
            baseOverlay.copy(strokeOpacity = 0.4f),
            baseOverlay.copy(shadow = TextShadowConfig(enabled = true)),
            baseOverlay.copy(glow = TextGlowConfig(enabled = true)),
            baseOverlay.copy(background = TextBackgroundConfig(enabled = true)),
            baseOverlay.copy(alignment = TextAlignment.RIGHT),
            baseOverlay.copy(letterSpacingEm = 0.12f),
            baseOverlay.copy(lineSpacingMultiplier = 1.6f),
            baseOverlay.copy(isBold = true),
            baseOverlay.copy(isItalic = true),
            baseOverlay.copy(isUnderline = true),
            baseOverlay.copy(textCase = TextCase.UPPERCASE),
            baseOverlay.copy(curveAmount = 0.35f),
        )
        for (mutated in mutatedOverlays) {
            assertNotEquals(
                "Expected signature change for $mutated",
                baseSig,
                TextAndLyricResolver.computeTextAndLyricSignature(
                    listOf(baseText.copy(overlay = mutated)),
                    baseLyric,
                    baseStyle,
                ),
            )
        }

        val mutatedStyles = listOf(
            baseStyle.copy(shadow = baseStyle.shadow.copy(enabled = false)),
            baseStyle.copy(glow = TextGlowConfig(enabled = true)),
            baseStyle.copy(strokeWidthPx = 8f),
            baseStyle.copy(strokeColorArgb = 0xFFFF0000L),
            baseStyle.copy(letterSpacingEm = 0.1f),
            baseStyle.copy(displayMode = LyricDisplayMode.TRANSLATED_ONLY),
            baseStyle.copy(displayMode = LyricDisplayMode.BILINGUAL_STACKED),
            baseStyle.copy(translationFontScale = 0.65f),
            baseStyle.copy(translationColorArgb = 0xFF00D1FFL),
        )
        for (mutated in mutatedStyles) {
            assertNotEquals(
                "Expected signature change for lyric style $mutated",
                baseSig,
                TextAndLyricResolver.computeTextAndLyricSignature(listOf(baseText), baseLyric, mutated),
            )
        }

        // Changing translatedText on active lyric cue invalidates signature
        assertNotEquals(
            baseSig,
            TextAndLyricResolver.computeTextAndLyricSignature(
                listOf(baseText),
                baseLyric.copy(cue = baseLyric.cue.copy(translatedText = "Beat EN")),
                baseStyle,
            ),
        )
    }
}
