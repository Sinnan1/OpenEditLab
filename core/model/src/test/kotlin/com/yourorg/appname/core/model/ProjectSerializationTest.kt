package com.yourorg.appname.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectSerializationTest {

    @Test
    fun roundTripPopulatedProject() {
        val original = Project(
            schemaVersion = 1,
            id = "proj-123",
            name = "Summer Reel",
            aspectRatio = AspectRatio.LANDSCAPE_16_9,
            createdAtEpochMs = 1_700_000_000_000L,
            updatedAtEpochMs = 1_700_000_050_000L,
            videoClips = listOf(
                VideoClip(
                    id = "clip-1",
                    sourceUri = "content://media/external/video/1",
                    sourceDurationUs = 5_000_000L,
                    trimStartUs = 500_000L,
                    trimEndUs = 3_500_000L,
                    width = 1920,
                    height = 1080,
                    rotationDegrees = 90,
                    volume = 0.8f,
                    hasAudio = true,
                    adjustments = AdjustmentParams(
                        exposure = 0.25f,
                        contrast = 0.1f,
                        saturation = -0.2f,
                        temperature = 0.15f,
                        vignette = 0.4f,
                    ),
                    effects = listOf(
                        EffectNode(
                            id = "fx-1",
                            effectId = "film_grain",
                            intensity = 0.6f,
                            params = mapOf("size" to 1.2f, "strength" to 0.5f),
                        ),
                    ),
                    outTransition = TransitionNode(
                        id = "tr-1",
                        transitionId = "cross_fade",
                        durationUs = 400_000L,
                    ),
                    transform = VideoTransform(
                        scale = 1.75f,
                        offsetXNorm = -0.25f,
                        offsetYNorm = 0.15f,
                        rotationDegrees = -12.5f,
                    ),
                ),
            ),
            audioClips = listOf(
                AudioClip(
                    id = "aud-1",
                    sourceUri = "content://media/external/audio/1",
                    sourceDurationUs = 10_000_000L,
                    timelineStartUs = 250_000L,
                    trimStartUs = 1_000_000L,
                    trimEndUs = 4_000_000L,
                    volume = 0.7f,
                    displayName = "Beat.m4a",
                    laneIndex = 1,
                    beatMarkersUs = listOf(1_000_000L, 1_500_000L, 2_000_000L),
                    detectedBpm = 120.0f,
                ),
            ),
            imageOverlays = listOf(
                ImageOverlay(
                    id = "img-1",
                    sourceUri = "content://media/external/images/1",
                    displayName = "Logo.png",
                    startUs = 500_000L,
                    endUs = 3_500_000L,
                    xNorm = 0.75f,
                    yNorm = 0.2f,
                    scale = 0.35f,
                    rotationDegrees = -12.5f,
                    opacity = 0.85f,
                    zIndex = 2,
                ),
            ),
            textOverlays = listOf(
                TextOverlay(
                    id = "txt-1",
                    text = "Hello World",
                    startUs = 0L,
                    endUs = 2_000_000L,
                    fontId = "montserrat_extrabold",
                    xNorm = 0.3f,
                    yNorm = 0.8f,
                    scale = 1.5f,
                    colorArgb = 0xFFFFAA00L,
                    fontSizeSp = 38f,
                    strokeColorArgb = 0xFF112233L,
                    strokeWidthPx = 6f,
                    strokeOpacity = 0.85f,
                    backgroundColorArgb = 0xAA000000L,
                    shadow = TextShadowConfig(
                        enabled = true,
                        colorArgb = 0xFF111122L,
                        opacity = 0.9f,
                        blurRadius = 12f,
                        distance = 7f,
                        angleDegrees = 135f,
                    ),
                    glow = TextGlowConfig(
                        enabled = true,
                        colorArgb = 0xFF00D1FFL,
                        intensity = 0.8f,
                        radius = 22f,
                    ),
                    background = TextBackgroundConfig(
                        enabled = true,
                        colorArgb = 0xFF101018L,
                        opacity = 0.78f,
                        cornerRadius = 16f,
                        paddingH = 24f,
                        paddingV = 12f,
                    ),
                    alignment = TextAlignment.LEFT,
                    letterSpacingEm = 0.08f,
                    lineSpacingMultiplier = 1.4f,
                    isBold = true,
                    isItalic = true,
                    isUnderline = true,
                    textCase = TextCase.UPPERCASE,
                    curveAmount = -0.45f,
                    rotationDegrees = -8.5f,
                    opacity = 0.9f,
                    animation = TextAnimation.POP,
                    zIndex = 3,
                ),
            ),
            lyricCues = listOf(
                LyricCue(
                    id = "lyr-1",
                    text = "One two",
                    startUs = 100_000L,
                    endUs = 1_500_000L,
                    words = listOf(
                        LyricWord(text = "One", startUs = 100_000L, endUs = 700_000L),
                        LyricWord(text = "two", startUs = 700_000L, endUs = 1_500_000L),
                    ),
                    translatedText = "One two in English",
                ),
            ),
            lyricStyle = LyricStyleConfig(
                preset = LyricStylePreset.BOLD_REEL,
                fontId = "condensed",
                yNorm = 0.72f,
                textSizeSp = 30f,
                textColorArgb = 0xFFFFFFFF,
                highlightColorArgb = 0xFFFFD60A,
                shadow = TextShadowConfig(
                    enabled = true,
                    colorArgb = 0xFF000000L,
                    opacity = 0.8f,
                    blurRadius = 10f,
                    distance = 4f,
                    angleDegrees = 60f,
                ),
                glow = TextGlowConfig(
                    enabled = true,
                    colorArgb = 0xFFFF5E3AL,
                    intensity = 0.65f,
                    radius = 18f,
                ),
                strokeWidthPx = 6f,
                strokeColorArgb = 0xFF220011L,
                letterSpacingEm = 0.05f,
                displayMode = LyricDisplayMode.BILINGUAL_STACKED,
                translationFontScale = 0.72f,
                translationColorArgb = 0xFFAADDEE,
            ),
        )

        val encoded = ProjectJson.encodeToString(Project.serializer(), original)
        val decoded = ProjectJson.decodeFromString(Project.serializer(), encoded)

        assertEquals(original, decoded)
        assertEquals(3_000_000L, decoded.totalDurationUs)
        assertFalse(decoded.videoClips.single().adjustments.isNeutral())
        assertTrue(AdjustmentParams().isNeutral())
    }

    @Test
    fun ignoresUnknownKeysForForwardCompatibility() {
        val futureJson = """
            {
              "schemaVersion": 2,
              "id": "proj-future",
              "name": "Future Project",
              "aspectRatio": "SQUARE_1_1",
              "createdAtEpochMs": 1000,
              "updatedAtEpochMs": 2000,
              "futureTopLevelFlag": true,
              "videoClips": [
                {
                  "id": "c1",
                  "sourceUri": "file:///clip.mp4",
                  "sourceDurationUs": 2000000,
                  "unknownClipMeta": { "nested": 42 }
                }
              ]
            }
        """.trimIndent()

        val decoded = ProjectJson.decodeFromString(Project.serializer(), futureJson)

        assertEquals(2, decoded.schemaVersion)
        assertEquals("proj-future", decoded.id)
        assertEquals(AspectRatio.SQUARE_1_1, decoded.aspectRatio)
        assertEquals(1, decoded.videoClips.size)
        assertEquals(2_000_000L, decoded.videoClips.single().trimEndUs)
        assertEquals(2_000_000L, decoded.totalDurationUs)
        assertTrue(decoded.imageOverlays.isEmpty())
    }

    @Test
    fun backwardCompatibilityForLegacyAudioClipWithoutNewFields() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "id": "legacy-proj",
              "name": "Legacy",
              "createdAtEpochMs": 1000,
              "updatedAtEpochMs": 2000,
              "audioClips": [
                {
                  "id": "a1",
                  "sourceUri": "file:///music.mp3",
                  "sourceDurationUs": 5000000,
                  "timelineStartUs": 1000000,
                  "trimStartUs": 500000,
                  "trimEndUs": 3500000,
                  "volume": 0.9
                }
              ]
            }
        """.trimIndent()

        val decoded = ProjectJson.decodeFromString(Project.serializer(), legacyJson)
        val audio = decoded.audioClips.single()
        assertEquals("Audio", audio.displayName)
        assertEquals(0, audio.laneIndex)
        assertEquals(3_000_000L, audio.trimmedDurationUs)
        assertEquals(4_000_000L, audio.timelineEndUs)
        assertTrue(audio.beatMarkersUs.isEmpty())
        assertEquals(null, audio.detectedBpm)
        assertTrue(decoded.imageOverlays.isEmpty())
    }

    @Test
    fun backwardCompatibilityForLegacyTextOverlayAndMissingLyricStyle() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "id": "legacy-text",
              "name": "Legacy Text",
              "createdAtEpochMs": 1000,
              "updatedAtEpochMs": 2000,
              "textOverlays": [
                {
                  "id": "t1",
                  "text": "Old Title",
                  "startUs": 0,
                  "endUs": 2500000,
                  "fontId": "default",
                  "xNorm": 0.5,
                  "yNorm": 0.5,
                  "scale": 1.0,
                  "colorArgb": 4294967295
                }
              ]
            }
        """.trimIndent()

        val decoded = ProjectJson.decodeFromString(Project.serializer(), legacyJson)
        val t = decoded.textOverlays.single()
        assertEquals(32f, t.fontSizeSp)
        assertEquals(0xFF000000L, t.strokeColorArgb)
        assertEquals(4f, t.strokeWidthPx)
        assertEquals(0x00000000L, t.backgroundColorArgb)
        assertEquals(0f, t.rotationDegrees)
        assertEquals(1f, t.opacity)
        assertEquals(TextAnimation.NONE, t.animation)
        assertEquals(0, t.zIndex)
        assertEquals(2_500_000L, t.durationUs)
        assertEquals(1f, t.strokeOpacity)
        assertEquals(TextShadowConfig(), t.shadow)
        assertEquals(TextGlowConfig(), t.glow)
        assertEquals(TextBackgroundConfig(), t.background)
        assertEquals(TextAlignment.CENTER, t.alignment)
        assertEquals(0f, t.letterSpacingEm)
        assertEquals(1.15f, t.lineSpacingMultiplier)
        assertFalse(t.isBold)
        assertFalse(t.isItalic)
        assertFalse(t.isUnderline)
        assertEquals(TextCase.NORMAL, t.textCase)
        assertEquals(0f, t.curveAmount)
        assertEquals(LyricStyleConfig(), decoded.lyricStyle)
        assertTrue(decoded.lyricStyle.shadow.enabled)
        assertFalse(decoded.lyricStyle.glow.enabled)
        assertEquals(4f, decoded.lyricStyle.strokeWidthPx)
        assertEquals(0xFF000000L, decoded.lyricStyle.strokeColorArgb)
        assertEquals(0f, decoded.lyricStyle.letterSpacingEm)
        assertEquals(LyricDisplayMode.ORIGINAL_ONLY, decoded.lyricStyle.displayMode)
        assertEquals(0.78f, decoded.lyricStyle.translationFontScale, 0.001f)
        assertEquals(0xFFE6E6ECL, decoded.lyricStyle.translationColorArgb)
    }

    @Test
    fun backwardCompatibilityForLegacyLyricCueMissingTranslatedText() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "id": "legacy-cue",
              "name": "Legacy Cue",
              "createdAtEpochMs": 1000,
              "updatedAtEpochMs": 2000,
              "lyricCues": [
                {
                  "id": "c1",
                  "text": "Hola",
                  "startUs": 0,
                  "endUs": 1500000
                }
              ]
            }
        """.trimIndent()

        val decoded = ProjectJson.decodeFromString(Project.serializer(), legacyJson)
        assertEquals(null, decoded.lyricCues.single().translatedText)
        assertEquals(LyricDisplayMode.ORIGINAL_ONLY, decoded.lyricStyle.displayMode)
    }

    @Test
    fun backwardCompatibilityForLegacyVideoClipMissingTransform() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "id": "legacy-transform",
              "name": "Legacy Transform",
              "createdAtEpochMs": 1000,
              "updatedAtEpochMs": 2000,
              "videoClips": [
                {
                  "id": "v1",
                  "sourceUri": "file:///v1.mp4",
                  "sourceDurationUs": 3000000,
                  "trimStartUs": 0,
                  "trimEndUs": 3000000
                }
              ]
            }
        """.trimIndent()

        val decoded = ProjectJson.decodeFromString(Project.serializer(), legacyJson)
        val transform = decoded.videoClips.single().transform
        assertEquals(VideoTransform(), transform)
        assertTrue(transform.isIdentity)
    }
}
