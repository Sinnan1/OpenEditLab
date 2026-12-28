package com.yourorg.appname.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private val DrawerBg = Color(0xFF101014)
private val DrawerAccent = Color(0xFF00D1FF)
private val DrawerTextPrimary = Color(0xFFF4F4F7)
private val DrawerTextMuted = Color(0xFF8A8A98)

/**
 * Compact dark slider drawer shared by Volume (0..200% with Mute toggle) and
 * Image Overlay Opacity (0..100%).
 */
@Composable
fun LayerValueDrawer(
    title: String,
    initialValue: Float,
    minValue: Float,
    maxValue: Float,
    defaultValue: Float,
    showMuteToggle: Boolean = false,
    onLiveChange: ((Float) -> Unit)? = null,
    onCommit: (Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draftValue by remember(title, initialValue) {
        mutableFloatStateOf(initialValue.coerceIn(minValue, maxValue))
    }
    var preMuteValue by remember(title) {
        mutableFloatStateOf(if (initialValue > 0.01f) initialValue else defaultValue)
    }

    val isDefault = abs(draftValue - defaultValue) < 0.005f
    val displayPercent = (draftValue * 100f).roundToInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .background(DrawerBg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header row: Reset | Title + % | Done
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = {
                    draftValue = defaultValue
                    onLiveChange?.invoke(defaultValue)
                    onCommit(defaultValue)
                },
                enabled = !isDefault,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset $title",
                    tint = if (!isDefault) DrawerTextPrimary else DrawerTextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Reset",
                    color = if (!isDefault) DrawerTextPrimary else DrawerTextMuted.copy(alpha = 0.4f),
                    fontSize = 13.sp,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = DrawerTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$displayPercent%",
                    color = DrawerAccent,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                )
            }

            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = DrawerAccent,
                )
            }
        }

        // Slider row with optional Mute toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showMuteToggle) {
                val isMuted = draftValue <= 0.001f
                IconButton(
                    onClick = {
                        val next = if (isMuted) {
                            preMuteValue.coerceIn(0.1f, maxValue)
                        } else {
                            preMuteValue = draftValue
                            0f
                        }
                        draftValue = next
                        onLiveChange?.invoke(next)
                        onCommit(next)
                    },
                ) {
                    Icon(
                        imageVector = if (isMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = if (isMuted) Color(0xFFFF5C5C) else DrawerTextPrimary,
                    )
                }
            }

            Slider(
                value = draftValue,
                onValueChange = { updated ->
                    val clamped = updated.coerceIn(minValue, maxValue)
                    draftValue = clamped
                    onLiveChange?.invoke(clamped)
                },
                onValueChangeFinished = {
                    if (draftValue > 0.01f) {
                        preMuteValue = draftValue
                    }
                    onCommit(draftValue)
                },
                valueRange = minValue..maxValue,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = DrawerAccent,
                    inactiveTrackColor = Color(0xFF282832),
                ),
                modifier = Modifier.weight(1f),
            )
        }

        // Min / Default / Max captions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${(minValue * 100f).roundToInt()}%",
                color = DrawerTextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = "${(maxValue * 100f).roundToInt()}%",
                color = DrawerTextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}
