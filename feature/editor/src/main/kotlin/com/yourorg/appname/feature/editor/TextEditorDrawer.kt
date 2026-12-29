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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.TextAlignment
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextCase
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.overlays.FontCategory
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.FontSpec
import kotlin.math.roundToInt

private val TextDrawerBg = CapCutSheetColors.Background
private val TextDrawerSurface = CapCutSheetColors.Surface
private val TextDrawerBorder = CapCutSheetColors.Border
private val TextDrawerAccent = CapCutSheetColors.Accent
private val TextDrawerTextPrimary = CapCutSheetColors.TextPrimary
private val TextDrawerTextMuted = CapCutSheetColors.TextMuted
private val TextDrawerDanger = CapCutSheetColors.Danger

enum class TextEditorTab(val label: String) {
    TEXT("Text"),
    FONTS("Fonts"),
    STYLE("Style"),
    ANIMATE("Animate"),
}

private enum class StyleSubTab(val label: String) {
    FILL("Fill"),
    STROKE("Stroke"),
    SHADOW("Shadow"),
    GLOW("Glow"),
    BOX("Box"),
    SPACING("Spacing"),
}

private enum class FontFilterChip(val label: String, val match: (FontCategory) -> Boolean) {
    ALL("All", { true }),
    SANS("Sans", { it == FontCategory.SANS }),
    IMPACT("Impact", { it == FontCategory.DISPLAY }),
    SERIF("Serif", { it == FontCategory.SERIF }),
    HAND("Hand", { it == FontCategory.HANDWRITING }),
    MONO("Mono", { it == FontCategory.MONO }),
    SCRIPT("Script", { it == FontCategory.SCRIPT }),
    CUSTOM("Custom", { it == FontCategory.CUSTOM }),
}

private val FillSwatches = listOf(
    0xFFFFFFFFL,
    0xFF000000L,
    0xFF00D1FFL,
    0xFFFFD60AL,
    0xFFFF5C5CL,
    0xFF1FD6A0L,
    0xFFA78BFAL,
    0xFFFF8C42L,
    0xFFFF3366L,
    0xFFF7F2E8L,
)

private val NeonSwatches = listOf(
    0xFF00D1FFL,
    0xFFFF3366L,
    0xFFFFD60AL,
    0xFF1FD6A0L,
    0xFFA78BFAL,
    0xFFFF5E3AL,
    0xFFFFFFFFL,
)

@Composable
fun TextEditorDrawer(
    overlay: TextOverlay,
    initialTab: TextEditorTab = TextEditorTab.TEXT,
    availableFonts: List<FontSpec>,
    fontRegistry: FontRegistry? = null,
    onLiveChange: (TextOverlay) -> Unit,
    onCommit: (TextOverlay) -> Unit,
    onImportFontClick: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resolvedRegistry = fontRegistry ?: remember(context) { FontRegistry(context) }

    var activeTab by remember(overlay.id, initialTab) { mutableStateOf(initialTab) }
    val keyboard = LocalSoftwareKeyboardController.current
    var activeStyleSub by remember { mutableStateOf(StyleSubTab.FILL) }
    var activeFontFilter by remember { mutableStateOf(FontFilterChip.ALL) }

    // Keep text typing smooth without resetting cursor/draft on every keystroke.
    var draft by remember(overlay) { mutableStateOf(overlay) }

    fun updateLive(next: TextOverlay) {
        draft = next
        onLiveChange(next)
    }

    fun updateAndCommit(next: TextOverlay) {
        draft = next
        onLiveChange(next)
        onCommit(next)
    }

    CapCutToolSheet(
        onDone = {
            onCommit(draft)
            onDismiss()
        },
        modifier = modifier,
        headerContent = {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextEditorTab.entries.forEach { tab ->
                    val isSelected = tab == activeTab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(toolSelectionColor(isSelected, Color.Transparent, TextDrawerAccent))
                            .border(
                                width = 1.dp,
                                color = if (isSelected) TextDrawerAccent else Color.Transparent,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable {
                                if (tab != TextEditorTab.TEXT) keyboard?.hide()
                                activeTab = tab
                            }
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
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false).padding(top = 6.dp),
        ) {
            when (activeTab) {
                TextEditorTab.TEXT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val focus = remember { FocusRequester() }
                        var field by remember(overlay.id) {
                            mutableStateOf(TextFieldValue(draft.text, TextRange(0, draft.text.length)))
                        }
                        LaunchedEffect(overlay.id) {
                            focus.requestFocus()
                            keyboard?.show()
                        }
                        OutlinedTextField(
                            value = field,
                            onValueChange = { updated ->
                                field = updated
                                if (updated.text != draft.text) updateLive(draft.copy(text = updated.text))
                            },
                            placeholder = { Text("Type your text", color = TextDrawerTextMuted) },
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    onCommit(draft)
                                    onDismiss()
                                },
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TextDrawerAccent,
                                unfocusedBorderColor = TextDrawerBorder,
                                focusedTextColor = TextDrawerTextPrimary,
                                unfocusedTextColor = TextDrawerTextPrimary,
                                cursorColor = TextDrawerAccent,
                                focusedLabelColor = TextDrawerAccent,
                                unfocusedLabelColor = TextDrawerTextMuted,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Case", color = TextDrawerTextMuted, fontSize = 11.sp)
                            listOf(
                                TextCase.NORMAL to "Aa",
                                TextCase.UPPERCASE to "AA",
                                TextCase.LOWERCASE to "aa",
                                TextCase.TITLE to "Ab",
                            ).forEach { (tc, label) ->
                                StyleToggleChip(
                                    label = label,
                                    active = draft.textCase == tc,
                                    onClick = { updateAndCommit(draft.copy(textCase = tc)) },
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete text",
                                    tint = TextDrawerDanger,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Delete", color = TextDrawerDanger, fontSize = 12.sp)
                            }
                        }
                    }
                }

                TextEditorTab.FONTS -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Category filter chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FontFilterChip.entries.forEach { chip ->
                                val selected = activeFontFilter == chip
                                StyleToggleChip(
                                    label = chip.label,
                                    active = selected,
                                    onClick = { activeFontFilter = chip },
                                )
                            }
                        }

                        // Pinned + Import chip + horizontally scrollable font cards rendered in actual Typeface
                        val filteredFonts = remember(availableFonts, activeFontFilter) {
                            availableFonts.filter { activeFontFilter.match(it.category) }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TextDrawerSurface)
                                    .border(1.dp, TextDrawerAccent.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                    .clickable(onClick = onImportFontClick)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Import font",
                                    tint = TextDrawerAccent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Import",
                                    color = TextDrawerAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                            filteredFonts.forEach { font ->
                                val selected = draft.fontId == font.id ||
                                    (draft.fontId == "default" && font.id == FontRegistry.FONT_ID_SANS_REGULAR)
                                val composeFamily = remember(font.id) {
                                    FontFamily(resolvedRegistry.loadTypeface(font.id))
                                }
                                Column(
                                    modifier = Modifier
                                        .height(54.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(toolSelectionColor(selected, TextDrawerSurface, TextDrawerAccent))
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) TextDrawerAccent else TextDrawerBorder,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable { updateAndCommit(draft.copy(fontId = font.id)) }
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = if (font.category == FontCategory.SCRIPT) "ابجد" else "Aa",
                                        color = Color.White,
                                        fontSize = 17.sp,
                                        fontFamily = composeFamily,
                                    )
                                    Text(
                                        text = font.displayName,
                                        color = if (selected) TextDrawerAccent else TextDrawerTextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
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
                        // One-tap cohesive Presets strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TextStylePresets.ALL.forEach { preset ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(TextDrawerSurface)
                                        .border(1.dp, Color(preset.previewAccentArgb.toInt()).copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                        .clickable { updateAndCommit(preset.apply(draft)) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = preset.label,
                                        color = Color(preset.previewColorArgb.toInt()),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        // Sub-pills: Fill / Stroke / Shadow / Glow / Box / Spacing
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StyleSubTab.entries.forEach { sub ->
                                StyleToggleChip(
                                    label = sub.label,
                                    active = activeStyleSub == sub,
                                    onClick = { activeStyleSub = sub },
                                )
                            }
                        }

                        when (activeStyleSub) {
                            StyleSubTab.FILL -> {
                                ColorSwatchRow("Color", FillSwatches, draft.colorArgb) {
                                    updateAndCommit(draft.copy(colorArgb = it))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FormatIconToggle(Icons.Rounded.FormatBold, "Bold", draft.isBold) {
                                        updateAndCommit(draft.copy(isBold = !draft.isBold))
                                    }
                                    FormatIconToggle(Icons.Rounded.FormatItalic, "Italic", draft.isItalic) {
                                        updateAndCommit(draft.copy(isItalic = !draft.isItalic))
                                    }
                                    FormatIconToggle(Icons.Rounded.FormatUnderlined, "Underline", draft.isUnderline) {
                                        updateAndCommit(draft.copy(isUnderline = !draft.isUnderline))
                                    }
                                }
                                CompactSliderRow("Size", "${draft.fontSizeSp.roundToInt()}sp", draft.fontSizeSp, 12f..96f,
                                    onValueChange = { updateLive(draft.copy(fontSizeSp = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Opacity", "${(draft.opacity * 100f).roundToInt()}%", draft.opacity, 0f..1f,
                                    onValueChange = { updateLive(draft.copy(opacity = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                            }

                            StyleSubTab.STROKE -> {
                                val enabled = draft.strokeWidthPx > 0.1f
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StyleToggleChip(if (enabled) "Stroke: ON" else "Stroke: OFF", enabled) {
                                        updateAndCommit(draft.copy(strokeWidthPx = if (enabled) 0f else 4f))
                                    }
                                }
                                ColorSwatchRow("Color", FillSwatches, draft.strokeColorArgb) {
                                    updateAndCommit(draft.copy(strokeColorArgb = it, strokeWidthPx = if (draft.strokeWidthPx <= 0.1f) 4f else draft.strokeWidthPx))
                                }
                                CompactSliderRow("Width", "${draft.strokeWidthPx.roundToInt()}", draft.strokeWidthPx, 0f..24f,
                                    onValueChange = { updateLive(draft.copy(strokeWidthPx = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Opacity", "${(draft.strokeOpacity * 100f).roundToInt()}%", draft.strokeOpacity, 0f..1f,
                                    onValueChange = { updateLive(draft.copy(strokeOpacity = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                            }

                            StyleSubTab.SHADOW -> {
                                val sh = draft.shadow
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StyleToggleChip(if (sh.enabled) "Shadow: ON" else "Shadow: OFF", sh.enabled) {
                                        updateAndCommit(draft.copy(shadow = sh.copy(enabled = !sh.enabled)))
                                    }
                                }
                                ColorSwatchRow("Color", FillSwatches, sh.colorArgb) {
                                    updateAndCommit(draft.copy(shadow = sh.copy(enabled = true, colorArgb = it)))
                                }
                                CompactSliderRow("Opacity", "${(sh.opacity * 100f).roundToInt()}%", sh.opacity, 0f..1f,
                                    onValueChange = { updateLive(draft.copy(shadow = sh.copy(enabled = true, opacity = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Blur", "${sh.blurRadius.roundToInt()}", sh.blurRadius, 0f..40f,
                                    onValueChange = { updateLive(draft.copy(shadow = sh.copy(enabled = true, blurRadius = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Dist", "${sh.distance.roundToInt()}", sh.distance, 0f..30f,
                                    onValueChange = { updateLive(draft.copy(shadow = sh.copy(enabled = true, distance = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Angle", "${sh.angleDegrees.roundToInt()}\u00b0", sh.angleDegrees, -180f..180f,
                                    onValueChange = { updateLive(draft.copy(shadow = sh.copy(enabled = true, angleDegrees = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                            }

                            StyleSubTab.GLOW -> {
                                val gl = draft.glow
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StyleToggleChip(if (gl.enabled) "Glow: ON" else "Glow: OFF", gl.enabled) {
                                        updateAndCommit(draft.copy(glow = gl.copy(enabled = !gl.enabled)))
                                    }
                                }
                                ColorSwatchRow("Neon", NeonSwatches, gl.colorArgb) {
                                    updateAndCommit(draft.copy(glow = gl.copy(enabled = true, colorArgb = it)))
                                }
                                CompactSliderRow("Power", "${(gl.intensity * 100f).roundToInt()}%", gl.intensity, 0f..1f,
                                    onValueChange = { updateLive(draft.copy(glow = gl.copy(enabled = true, intensity = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Range", "${gl.radius.roundToInt()}", gl.radius, 2f..50f,
                                    onValueChange = { updateLive(draft.copy(glow = gl.copy(enabled = true, radius = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                            }

                            StyleSubTab.BOX -> {
                                val bg = draft.background
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StyleToggleChip(if (bg.enabled) "Box: ON" else "Box: OFF", bg.enabled) {
                                        updateAndCommit(
                                            draft.copy(
                                                backgroundColorArgb = 0x00000000L,
                                                background = bg.copy(enabled = !bg.enabled),
                                            ),
                                        )
                                    }
                                }
                                ColorSwatchRow("Color", FillSwatches, bg.colorArgb) {
                                    updateAndCommit(
                                        draft.copy(
                                            backgroundColorArgb = 0x00000000L,
                                            background = bg.copy(enabled = true, colorArgb = it),
                                        ),
                                    )
                                }
                                CompactSliderRow("Opacity", "${(bg.opacity * 100f).roundToInt()}%", bg.opacity, 0f..1f,
                                    onValueChange = { updateLive(draft.copy(backgroundColorArgb = 0x00000000L, background = bg.copy(enabled = true, opacity = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Radius", "${bg.cornerRadius.roundToInt()}", bg.cornerRadius, 0f..48f,
                                    onValueChange = { updateLive(draft.copy(backgroundColorArgb = 0x00000000L, background = bg.copy(enabled = true, cornerRadius = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Pad X", "${bg.paddingH.roundToInt()}", bg.paddingH, 0f..60f,
                                    onValueChange = { updateLive(draft.copy(backgroundColorArgb = 0x00000000L, background = bg.copy(enabled = true, paddingH = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Pad Y", "${bg.paddingV.roundToInt()}", bg.paddingV, 0f..40f,
                                    onValueChange = { updateLive(draft.copy(backgroundColorArgb = 0x00000000L, background = bg.copy(enabled = true, paddingV = it))) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                            }

                            StyleSubTab.SPACING -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Align", color = TextDrawerTextMuted, fontSize = 11.sp)
                                    FormatIconToggle(Icons.AutoMirrored.Rounded.FormatAlignLeft, "Left", draft.alignment == TextAlignment.LEFT) {
                                        updateAndCommit(draft.copy(alignment = TextAlignment.LEFT))
                                    }
                                    FormatIconToggle(Icons.Rounded.FormatAlignCenter, "Center", draft.alignment == TextAlignment.CENTER) {
                                        updateAndCommit(draft.copy(alignment = TextAlignment.CENTER))
                                    }
                                    FormatIconToggle(Icons.AutoMirrored.Rounded.FormatAlignRight, "Right", draft.alignment == TextAlignment.RIGHT) {
                                        updateAndCommit(draft.copy(alignment = TextAlignment.RIGHT))
                                    }
                                }
                                CompactSliderRow("Char", "${(draft.letterSpacingEm * 100f).roundToInt()}", draft.letterSpacingEm, -0.05f..0.40f,
                                    onValueChange = { updateLive(draft.copy(letterSpacingEm = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Line", String.format("%.2f", draft.lineSpacingMultiplier), draft.lineSpacingMultiplier, 0.8f..2.2f,
                                    onValueChange = { updateLive(draft.copy(lineSpacingMultiplier = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                                CompactSliderRow("Curve", "${(draft.curveAmount * 100f).roundToInt()}%", draft.curveAmount, -1f..1f,
                                    onValueChange = { updateLive(draft.copy(curveAmount = it)) },
                                    onValueChangeFinished = { onCommit(draft) },
                                )
                            }
                        }
                    }
                }

                TextEditorTab.ANIMATE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Entrance Animation (250ms)", color = TextDrawerTextMuted, fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        .background(toolSelectionColor(selected, TextDrawerSurface, TextDrawerAccent))
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) TextDrawerAccent else TextDrawerBorder,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable { updateAndCommit(draft.copy(animation = anim)) }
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
private fun ColorSwatchRow(
    label: String,
    swatches: List<Long>,
    selectedArgb: Long,
    onSelect: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextDrawerTextMuted, fontSize = 11.sp)
        swatches.forEach { argb ->
            val selected = selectedArgb == argb
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(argb.toInt()))
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) TextDrawerAccent else Color(0xFF4A4A55),
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) },
            )
        }
    }
}

@Composable
private fun FormatIconToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(toolSelectionColor(active, TextDrawerSurface, TextDrawerAccent))
            .border(
                width = 1.dp,
                color = if (active) TextDrawerAccent else TextDrawerBorder,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (active) TextDrawerAccent else TextDrawerTextMuted,
            modifier = Modifier.size(18.dp),
        )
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
            .background(toolSelectionColor(active, TextDrawerSurface, TextDrawerAccent))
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
            modifier = Modifier.width(50.dp),
        )
        ToolSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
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
