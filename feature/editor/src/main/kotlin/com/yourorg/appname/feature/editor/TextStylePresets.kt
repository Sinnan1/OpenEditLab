package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.TextBackgroundConfig
import com.yourorg.appname.core.model.TextCase
import com.yourorg.appname.core.model.TextGlowConfig
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.TextShadowConfig
import com.yourorg.appname.core.overlays.FontRegistry

/** One-tap cohesive typography style preset applied on top of an existing [TextOverlay]. */
data class TextStylePreset(
    val id: String,
    val label: String,
    val previewColorArgb: Long,
    val previewAccentArgb: Long,
    val apply: (TextOverlay) -> TextOverlay,
)

/** 8 curated offline CapCut-style text presets; every slider remains editable after applying. */
object TextStylePresets {
    val ALL: List<TextStylePreset> = listOf(
        TextStylePreset(
            id = "clean",
            label = "Clean",
            previewColorArgb = 0xFFFFFFFFL,
            previewAccentArgb = 0xFF8A8A98L,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_POPPINS,
                    colorArgb = 0xFFFFFFFFL,
                    strokeWidthPx = 0f,
                    strokeOpacity = 1f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(enabled = false),
                    shadow = TextShadowConfig(enabled = true, colorArgb = 0xFF000000L, opacity = 0.55f, blurRadius = 8f, distance = 3f, angleDegrees = 90f),
                    glow = TextGlowConfig(enabled = false),
                    letterSpacingEm = 0f,
                    textCase = TextCase.NORMAL,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "creator_punch",
            label = "Creator Punch",
            previewColorArgb = 0xFFFFD60AL,
            previewAccentArgb = 0xFF000000L,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_ANTON,
                    colorArgb = 0xFFFFD60AL,
                    strokeColorArgb = 0xFF000000L,
                    strokeWidthPx = 7f,
                    strokeOpacity = 1f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(enabled = false),
                    shadow = TextShadowConfig(enabled = true, colorArgb = 0xFF000000L, opacity = 0.9f, blurRadius = 0f, distance = 5f, angleDegrees = 45f),
                    glow = TextGlowConfig(enabled = false),
                    letterSpacingEm = 0.02f,
                    textCase = TextCase.UPPERCASE,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "neon_cyan",
            label = "Neon Cyan",
            previewColorArgb = 0xFFE6FCFFL,
            previewAccentArgb = 0xFF00D1FFL,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_MONTSERRAT,
                    colorArgb = 0xFFE6FCFFL,
                    strokeColorArgb = 0xFF00D1FFL,
                    strokeWidthPx = 2f,
                    strokeOpacity = 0.85f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(enabled = false),
                    shadow = TextShadowConfig(enabled = false),
                    glow = TextGlowConfig(enabled = true, colorArgb = 0xFF00D1FFL, intensity = 0.95f, radius = 24f),
                    letterSpacingEm = 0.06f,
                    textCase = TextCase.UPPERCASE,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "sunset_glow",
            label = "Sunset Glow",
            previewColorArgb = 0xFFFFF0D4L,
            previewAccentArgb = 0xFFFF5E3AL,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_BEBAS,
                    colorArgb = 0xFFFFF0D4L,
                    strokeColorArgb = 0xFF4A0E0EL,
                    strokeWidthPx = 3f,
                    strokeOpacity = 0.9f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(enabled = false),
                    shadow = TextShadowConfig(enabled = false),
                    glow = TextGlowConfig(enabled = true, colorArgb = 0xFFFF5E3AL, intensity = 0.85f, radius = 22f),
                    letterSpacingEm = 0.08f,
                    textCase = TextCase.UPPERCASE,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "hard_3d",
            label = "Hard 3D",
            previewColorArgb = 0xFFFFFFFFL,
            previewAccentArgb = 0xFFFF3366L,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_RUSSO,
                    colorArgb = 0xFFFFFFFFL,
                    strokeColorArgb = 0xFF0A0A0EL,
                    strokeWidthPx = 5f,
                    strokeOpacity = 1f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(enabled = false),
                    shadow = TextShadowConfig(enabled = true, colorArgb = 0xFFFF3366L, opacity = 1f, blurRadius = 0f, distance = 8f, angleDegrees = 45f),
                    glow = TextGlowConfig(enabled = false),
                    letterSpacingEm = 0.03f,
                    textCase = TextCase.UPPERCASE,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "editorial",
            label = "Editorial",
            previewColorArgb = 0xFFF7F2E8L,
            previewAccentArgb = 0xFFC5B396L,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_PLAYFAIR,
                    colorArgb = 0xFFF7F2E8L,
                    strokeWidthPx = 0f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(enabled = false),
                    shadow = TextShadowConfig(enabled = true, colorArgb = 0xFF000000L, opacity = 0.6f, blurRadius = 12f, distance = 4f, angleDegrees = 90f),
                    glow = TextGlowConfig(enabled = false),
                    isItalic = true,
                    letterSpacingEm = 0.04f,
                    textCase = TextCase.TITLE,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "dark_pill",
            label = "Dark Pill",
            previewColorArgb = 0xFFFFFFFFL,
            previewAccentArgb = 0xFF23232EL,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_OSWALD,
                    colorArgb = 0xFFFFFFFFL,
                    strokeWidthPx = 0f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(
                        enabled = true,
                        colorArgb = 0xFF0D0D12L,
                        opacity = 0.82f,
                        cornerRadius = 18f,
                        paddingH = 26f,
                        paddingV = 12f,
                    ),
                    shadow = TextShadowConfig(enabled = false),
                    glow = TextGlowConfig(enabled = false),
                    letterSpacingEm = 0.05f,
                    textCase = TextCase.UPPERCASE,
                    curveAmount = 0f,
                )
            },
        ),
        TextStylePreset(
            id = "marker_pop",
            label = "Marker Pop",
            previewColorArgb = 0xFF141418L,
            previewAccentArgb = 0xFF1FD6A0L,
            apply = { o ->
                o.copy(
                    fontId = FontRegistry.FONT_ID_MARKER,
                    colorArgb = 0xFF141418L,
                    strokeColorArgb = 0xFFFFFFFFL,
                    strokeWidthPx = 4f,
                    strokeOpacity = 1f,
                    backgroundColorArgb = 0x00000000L,
                    background = TextBackgroundConfig(
                        enabled = true,
                        colorArgb = 0xFF1FD6A0L,
                        opacity = 0.92f,
                        cornerRadius = 14f,
                        paddingH = 22f,
                        paddingV = 10f,
                    ),
                    shadow = TextShadowConfig(enabled = true, colorArgb = 0xFF000000L, opacity = 0.45f, blurRadius = 0f, distance = 5f, angleDegrees = 45f),
                    glow = TextGlowConfig(enabled = false),
                    letterSpacingEm = 0.01f,
                    textCase = TextCase.NORMAL,
                    curveAmount = 0f,
                )
            },
        ),
    )
}
