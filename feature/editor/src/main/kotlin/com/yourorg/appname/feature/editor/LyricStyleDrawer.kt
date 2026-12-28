package com.yourorg.appname.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.LyricDisplayMode
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.LyricStylePreset
import com.yourorg.appname.core.overlays.FontCategory
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.FontSpec
import kotlin.math.roundToInt

private val LyricStyleBg = Color(0xFF101014)
private val LyricStyleSurface = Color(0xFF1A1A20)
private val LyricStyleBorder = Color(0xFF282832)
private val LyricStyleAccent = Color(0xFF00D1FF)
private val LyricStyleTextPrimary = Color(0xFFF4F4F7)
private val LyricStyleTextMuted = Color(0xFF8A8A98)

@Composable
private fun LyricEffectChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) LyricStyleAccent.copy(alpha = 0.18f) else LyricStyleSurface)
            .border(
                width = 1.dp,
                color = if (active) LyricStyleAccent else LyricStyleBorder,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = if (active) "$label: ON" else "$label: OFF",
            color = if (active) LyricStyleAccent else LyricStyleTextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private val LyricHighlightSwatches = listOf(
    0xFF00D1FFL,
    0xFFFFD60AL,
    0xFF1FD6A0L,
    0xFFFF5C5CL,
    0xFFA78BFAL,
    0xFFFFFFFFL,
)

@Composable
fun LyricStyleDrawer(
    currentStyle: LyricStyleConfig,
    availableFonts: List<FontSpec>,
    hasTranslatedCues: Boolean = false,
    fontRegistry: FontRegistry? = null,
    onLiveChange: (LyricStyleConfig) -> Unit,
    onCommit: (LyricStyleConfig) -> Unit,
    onImportFontClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resolvedRegistry = fontRegistry ?: remember(context) { FontRegistry(context) }
    var draft by remember(currentStyle) { mutableStateOf(currentStyle) }

    fun updateStyle(next: LyricStyleConfig, commitNow: Boolean = false) {
        draft = next
        onLiveChange(next)
        if (commitNow) onCommit(next)
    }

    CapCutToolSheet(
        title = "Lyric Style",
        onDone = {
            onCommit(draft)
            onDismiss()
        },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasTranslatedCues) {
                // Display mode segmented control: Original | English | Bilingual
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LyricStyleSurface)
                        .border(1.dp, LyricStyleBorder, RoundedCornerShape(10.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        LyricDisplayMode.ORIGINAL_ONLY to "Original",
                        LyricDisplayMode.TRANSLATED_ONLY to "English",
                        LyricDisplayMode.BILINGUAL_STACKED to "Bilingual",
                    ).forEach { (mode, label) ->
                        val selected = draft.displayMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) LyricStyleAccent.copy(alpha = 0.2f) else Color.Transparent)
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) LyricStyleAccent else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable { updateStyle(draft.copy(displayMode = mode), commitNow = true) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = if (selected) LyricStyleAccent else LyricStyleTextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            // Preset cards
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    LyricStylePreset.KARAOKE_HIGHLIGHT to "Karaoke",
                    LyricStylePreset.MINIMAL_CENTER to "Minimal",
                    LyricStylePreset.BOLD_REEL to "Bold Reel",
                    LyricStylePreset.PILL_BOX to "Pill Box",
                ).forEach { (preset, label) ->
                    val selected = draft.preset == preset
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) LyricStyleAccent.copy(alpha = 0.2f) else LyricStyleSurface)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) LyricStyleAccent else LyricStyleBorder,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable {
                                updateStyle(draft.copy(preset = preset), commitNow = true)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else LyricStyleTextMuted,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            // Font selector chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                availableFonts.forEach { font ->
                    val selected = draft.fontId == font.id
                    val composeFamily = remember(font.id) {
                        FontFamily(resolvedRegistry.loadTypeface(font.id))
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) LyricStyleAccent.copy(alpha = 0.18f) else LyricStyleSurface)
                            .border(
                                width = 1.dp,
                                color = if (selected) LyricStyleAccent else LyricStyleBorder,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable {
                                updateStyle(draft.copy(fontId = font.id), commitNow = true)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (font.category == FontCategory.SCRIPT) "${font.displayName} ابجد" else font.displayName,
                            color = if (selected) LyricStyleAccent else LyricStyleTextMuted,
                            fontSize = 12.sp,
                            fontFamily = composeFamily,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(LyricStyleSurface)
                        .border(1.dp, LyricStyleAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onImportFontClick)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = LyricStyleAccent,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = ".ttf/.otf",
                        color = LyricStyleAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // Quick Shadow / Glow / Stroke toggles for burned-in Whisper captions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hasStroke = draft.strokeWidthPx > 0.1f
                LyricEffectChip("Shadow", draft.shadow.enabled) {
                    updateStyle(draft.copy(shadow = draft.shadow.copy(enabled = !draft.shadow.enabled)), commitNow = true)
                }
                LyricEffectChip("Glow", draft.glow.enabled) {
                    updateStyle(
                        draft.copy(
                            glow = draft.glow.copy(
                                enabled = !draft.glow.enabled,
                                colorArgb = draft.highlightColorArgb,
                            ),
                        ),
                        commitNow = true,
                    )
                }
                LyricEffectChip("Stroke", hasStroke) {
                    updateStyle(draft.copy(strokeWidthPx = if (hasStroke) 0f else 4f), commitNow = true)
                }
            }

            // Highlight & Text color swatches
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Highlight", color = LyricStyleTextMuted, fontSize = 11.sp)
                LyricHighlightSwatches.forEach { argb ->
                    val selected = draft.highlightColorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(argb.toInt()))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) Color.White else Color(0xFF4A4A55),
                                shape = CircleShape,
                            )
                            .clickable {
                                updateStyle(draft.copy(highlightColorArgb = argb), commitNow = true)
                            },
                    )
                }
            }

            // Size slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Size",
                    color = LyricStyleTextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.width(56.dp),
                )
                Slider(
                    value = draft.textSizeSp.coerceIn(14f, 56f),
                    onValueChange = { updateStyle(draft.copy(textSizeSp = it)) },
                    onValueChangeFinished = { onCommit(draft) },
                    valueRange = 14f..56f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = LyricStyleAccent,
                        inactiveTrackColor = LyricStyleBorder,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${draft.textSizeSp.roundToInt()}sp",
                    color = LyricStyleTextPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(42.dp),
                )
            }

            if (hasTranslatedCues && draft.displayMode == LyricDisplayMode.BILINGUAL_STACKED) {
                // Translation font size scale slider (55%..110%)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Trans Sz",
                        color = LyricStyleTextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.width(56.dp),
                    )
                    Slider(
                        value = draft.translationFontScale.coerceIn(0.55f, 1.10f),
                        onValueChange = { updateStyle(draft.copy(translationFontScale = it)) },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = 0.55f..1.10f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = LyricStyleAccent,
                            inactiveTrackColor = LyricStyleBorder,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(draft.translationFontScale * 100f).roundToInt()}%",
                        color = LyricStyleTextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(42.dp),
                    )
                }
            }

            // Vertical position slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Position",
                    color = LyricStyleTextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.width(56.dp),
                )
                Slider(
                    value = draft.yNorm.coerceIn(0.10f, 0.92f),
                    onValueChange = { updateStyle(draft.copy(yNorm = it)) },
                    onValueChangeFinished = { onCommit(draft) },
                    valueRange = 0.10f..0.92f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = LyricStyleAccent,
                        inactiveTrackColor = LyricStyleBorder,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(draft.yNorm * 100f).roundToInt()}%",
                    color = LyricStyleTextPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(42.dp),
                )
            }
        }
    }
}
