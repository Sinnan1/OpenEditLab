package com.yourorg.appname.feature.editor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared matte-dark CapCut bottom-sheet chrome colors. */
internal object CapCutSheetColors {
    val Background = Color(0xFF101722)
    val Surface = Color(0xFF192230)
    val Border = Color(0xFF283346)
    val Accent = Color(0xFF00D1FF)
    val OnAccent = Color(0xFF061318)
    val TextPrimary = Color(0xFFF4F4F7)
    val TextMuted = Color(0xFFA5B3CA)
    val Danger = Color(0xFFFF5C5C)
}

/** Pinned tool header above a height-constrained, keyboard-aware body. */
@Composable
fun CapCutToolSheet(
    title: String? = null,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    doneTint: Color = CapCutSheetColors.Accent,
    maxBodyHeight: Dp = 280.dp,
    leadingAction: (@Composable () -> Unit)? = null,
    headerContent: (@Composable RowScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val entry = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entry.animateTo(1f, tween(170)) }
    Column(
        modifier = modifier
            .graphicsLayer {
                translationY = (1f - entry.value) * 12.dp.toPx()
                alpha = 0.65f + 0.35f * entry.value
            }
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .fillMaxWidth()
            .background(CapCutSheetColors.Background)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = CapCutSheetColors.Border)

        // Pinned header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(CapCutSheetColors.Surface.copy(alpha = 0.6f))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (headerContent != null) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    content = headerContent,
                )
            } else {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (leadingAction != null) {
                        leadingAction()
                    }
                }
                if (title != null) {
                    Text(
                        text = title,
                        color = CapCutSheetColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    SheetDone(onDone, doneTint)
                }
                return@Row
            }

            SheetDone(onDone, doneTint)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxBodyHeight)
                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            content = body,
        )
    }
}

@Composable
private fun SheetDone(onDone: () -> Unit, tint: Color) {
    IconButton(onClick = onDone) {
        Icon(
            Icons.Rounded.Check,
            contentDescription = "Done",
            tint = tint,
            modifier = Modifier.size(34.dp).background(tint.copy(alpha = 0.14f), CircleShape).padding(6.dp),
        )
    }
}

@Composable
internal fun toolSelectionColor(selected: Boolean, idle: Color, accent: Color): Color =
    animateColorAsState(
        if (selected) accent.copy(alpha = 0.16f) else idle,
        tween(140),
        label = "Tool selection",
    ).value

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    val diameter by animateDpAsState(if (dragging) 20.dp else 16.dp, tween(110), label = "Slider thumb")
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactions,
        thumb = {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(24.dp).background(CapCutSheetColors.Accent.copy(alpha = 0.18f), CircleShape))
                Box(Modifier.size(diameter).background(Color.White, CircleShape))
            }
        },
        track = {
            val span = valueRange.endInclusive - valueRange.start
            val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color(0xFF43536A))) {
                Box(Modifier.fillMaxWidth(fraction).height(5.dp).background(CapCutSheetColors.Accent))
            }
        },
    )
}
