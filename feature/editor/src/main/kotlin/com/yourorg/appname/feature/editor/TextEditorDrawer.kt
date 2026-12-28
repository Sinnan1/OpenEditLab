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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.overlays.FontSpec
import kotlin.math.roundToInt

private val TextDrawerBg = Color(0xFF101014)
private val TextDrawerSurface = Color(0xFF1A1A20)
private val TextDrawerBorder = Color(0xFF282832)
private val TextDrawerAccent = Color(0xFF00D1FF)
private val TextDrawerTextPrimary = Color(0xFFF4F4F7)
private val TextDrawerTextMuted = Color(0xFF8A8A98)
private val TextDrawerDanger = Color(0xFFFF5C5C)

private enum class TextEditorTab(val label: String) {
    TEXT("Text"),
    FONT("Font"),
    STYLE("Style"),
    ANIMATE("Animate"),
}

private val ColorSwatches = listOf(
    0xFFFFFFFFL,
    0xFF000000L,
    0xFF00D1FFL,
    0xFFFFD60AL,
    0xFFFF5C5CL,
    0xFF1FD6A0L,
    0xFFA78BFAL,
    0xFFFF8C42L,
)

@Composable
fun TextEditorDrawer(
    overlay: TextOverlay,
    availableFonts: List<FontSpec>,
    onLiveChange: (TextOverlay) -> Unit,
    onCommit: (TextOverlay) -> Unit,
    onImportFontClick: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableStateOf(TextEditorTab.TEXT) }
    // Keep text typing smooth without resetting cursor/draft on every keystroke.
    var draft by remember(
        overlay.id,
        overlay.fontId,
        overlay.animation,
        overlay.colorArgb,
        overlay.strokeColorArgb,
        overlay.strokeWidthPx,
        overlay.backgroundColorArgb,
    ) {
        mutableStateOf(overlay)
    }

    fun updateLiveAndDraft(next: TextOverlay) {
        draft = next
        onLiveChange(next)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(274.dp)
            .background(TextDrawerBg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // Header row: tabs + Done checkmark
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextEditorTab.entries.forEach { tab ->
                    val isSelected = tab == activeTab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) TextDrawerAccent.copy(alpha = 0.18f) else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) TextDrawerAccent else Color.Transparent,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable { activeTab = tab }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = tab.label,
                            color = if (isSelected) TextDrawerAccent else TextDrawerTextMuted,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            IconButton(
                onClick = {
                    onCommit(draft)
                    onDismiss()
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = TextDrawerAccent,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when (activeTab) {
                TextEditorTab.TEXT -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = draft.text,
                            onValueChange = { updated ->
                                updateLiveAndDraft(draft.copy(text = updated))
                            },
                            label = { Text("Text content", fontSize = 12.sp) },
                            maxLines = 3,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TextDrawerAccent,
                                unfocusedBorderColor = TextDrawerBorder,
                                focusedTextColor = TextDrawerTextPrimary,
                                unfocusedTextColor = TextDrawerTextPrimary,
                                cursorColor = TextDrawerAccent,
                                focusedLabelColor = TextDrawerAccent,
                                unfocusedLabelColor = TextDrawerTextMuted,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Double-tap text on canvas to edit anytime",
                                color = TextDrawerTextMuted,
                                fontSize = 11.sp,
                            )
                            TextButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete text",
                                    tint = TextDrawerDanger,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", color = TextDrawerDanger, fontSize = 12.sp)
                            }
                        }
                    }
                }

                TextEditorTab.FONT -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Offline Typefaces",
                            color = TextDrawerTextMuted,
                            fontSize = 12.sp,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            availableFonts.forEach { font ->
                                val selected = draft.fontId == font.id ||
                                    (draft.fontId == "default" && font.id == "sans_regular")
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) TextDrawerAccent.copy(alpha = 0.2f) else TextDrawerSurface)
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) TextDrawerAccent else TextDrawerBorder,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable {
                                            val next = draft.copy(fontId = font.id)
                                            updateLiveAndDraft(next)
                                            onCommit(next)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = font.displayName,
                                        color = if (selected) Color.White else TextDrawerTextMuted,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TextDrawerSurface)
                                    .border(1.dp, TextDrawerAccent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .clickable(onClick = onImportFontClick)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = TextDrawerAccent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Import .ttf/.otf",
                                    color = TextDrawerAccent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                TextEditorTab.STYLE -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Color swatches
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Color", color = TextDrawerTextMuted, fontSize = 11.sp)
                            ColorSwatches.forEach { argb ->
                                val selected = draft.colorArgb == argb
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb.toInt()))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) TextDrawerAccent else Color(0xFF4A4A55),
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            val next = draft.copy(colorArgb = argb)
                                            updateLiveAndDraft(next)
                                            onCommit(next)
                                        },
                                )
                            }
                        }

                        // Stroke & background toggles
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val hasStroke = draft.strokeWidthPx > 0.1f
                            StyleToggleChip(
                                label = if (hasStroke) "Outline: ON" else "Outline: OFF",
                                active = hasStroke,
                                onClick = {
                                    val next = draft.copy(
                                        strokeWidthPx = if (hasStroke) 0f else 4f,
                                        strokeColorArgb = if (draft.colorArgb == 0xFF000000L) 0xFFFFFFFFL else 0xFF000000L,
                                    )
                                    updateLiveAndDraft(next)
                                    onCommit(next)
                                },
                            )
                            val hasPill = (draft.backgroundColorArgb ushr 24) > 0L
                            StyleToggleChip(
                                label = if (hasPill) "BG Pill: ON" else "BG Pill: OFF",
                                active = hasPill,
                                onClick = {
                                    val next = draft.copy(
                                        backgroundColorArgb = if (hasPill) 0x00000000L else 0xB80A0A0EL,
                                    )
                                    updateLiveAndDraft(next)
                                    onCommit(next)
                                },
                            )
                        }

                        // Font size slider
                        CompactSliderRow(
                            label = "Size",
                            valueText = "${draft.fontSizeSp.roundToInt()}sp",
                            value = draft.fontSizeSp,
                            range = 12f..96f,
                            onValueChange = { updateLiveAndDraft(draft.copy(fontSizeSp = it)) },
                            onValueChangeFinished = { onCommit(draft) },
                        )

                        // Opacity slider
                        CompactSliderRow(
                            label = "Opacity",
                            valueText = "${(draft.opacity * 100f).roundToInt()}%",
                            value = draft.opacity,
                            range = 0f..1f,
                            onValueChange = { updateLiveAndDraft(draft.copy(opacity = it)) },
                            onValueChangeFinished = { onCommit(draft) },
                        )
                    }
                }

                TextEditorTab.ANIMATE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Entrance Animation (250ms)",
                            color = TextDrawerTextMuted,
                            fontSize = 12.sp,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                TextAnimation.NONE to "None",
                                TextAnimation.FADE to "Fade",
                                TextAnimation.POP to "Pop",
                                TextAnimation.SLIDE_UP to "Slide Up",
                            ).forEach { (anim, label) ->
                                val selected = draft.animation == anim
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) TextDrawerAccent.copy(alpha = 0.2f) else TextDrawerSurface)
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) TextDrawerAccent else TextDrawerBorder,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable {
                                            val next = draft.copy(animation = anim)
                                            updateLiveAndDraft(next)
                                            onCommit(next)
                                        }
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) Color.White else TextDrawerTextMuted,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleToggleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) TextDrawerAccent.copy(alpha = 0.18f) else TextDrawerSurface)
            .border(
                width = 1.dp,
                color = if (active) TextDrawerAccent else TextDrawerBorder,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = if (active) TextDrawerAccent else TextDrawerTextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = TextDrawerTextMuted,
            fontSize = 11.sp,
            modifier = Modifier.width(48.dp),
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = TextDrawerAccent,
                inactiveTrackColor = TextDrawerBorder,
            ),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            color = TextDrawerTextPrimary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(42.dp),
        )
    }
}
