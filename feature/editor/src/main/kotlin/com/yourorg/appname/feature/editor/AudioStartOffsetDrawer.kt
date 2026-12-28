package com.yourorg.appname.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.AudioClip
import java.util.Locale
import kotlin.math.roundToLong

private val OffsetDrawerBg = Color(0xFF101014)
private val OffsetDrawerAccent = Color(0xFF00D1FF)
private val OffsetDrawerTrack = Color(0xFF282832)
private val OffsetDrawerTextPrimary = Color(0xFFF4F4F7)
private val OffsetDrawerTextMuted = Color(0xFF8A8A98)

/**
 * Compact dark studio drawer for slipping which part of a longer audio track
 * plays inside the timeline window (e.g. jump to vocals/chorus at `00:45`).
 */
@Composable
fun AudioStartOffsetDrawer(
    audioClip: AudioClip,
    totalVideoDurationUs: Long,
    onCommit: (newTrimStartUs: Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sourceDurationUs = audioClip.sourceDurationUs.coerceAtLeast(0L)
    val remainingVideoUs = (totalVideoDurationUs - audioClip.timelineStartUs).coerceAtLeast(0L)
    val effectivePlayableUs = if (remainingVideoUs > 0L) {
        minOf(audioClip.trimmedDurationUs, remainingVideoUs)
    } else {
        audioClip.trimmedDurationUs
    }.coerceIn(0L, sourceDurationUs)

    // Use effective playable duration so a freshly added 4-minute song on an 11s video
    // can immediately slip its 11s window anywhere across the full song.
    val maxSlipStartUs = (sourceDurationUs - effectivePlayableUs).coerceAtLeast(0L)

    var draftStartUs by remember(audioClip.id, audioClip.trimStartUs, audioClip.trimEndUs) {
        mutableLongStateOf(audioClip.trimStartUs.coerceIn(0L, maxSlipStartUs))
    }

    val previewEndUs = (draftStartUs + effectivePlayableUs).coerceAtMost(sourceDurationUs)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(OffsetDrawerBg)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = {
                    draftStartUs = 0L
                    onCommit(0L)
                },
                enabled = maxSlipStartUs > 0L && draftStartUs != 0L,
            ) {
                Text(
                    text = "Reset",
                    color = if (maxSlipStartUs > 0L && draftStartUs != 0L) {
                        OffsetDrawerTextPrimary
                    } else {
                        OffsetDrawerTextMuted.copy(alpha = 0.4f)
                    },
                    fontSize = 13.sp,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Song Part",
                    color = OffsetDrawerTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = audioClip.displayName,
                    color = OffsetDrawerTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }

            IconButton(
                onClick = {
                    onCommit(draftStartUs)
                    onDismiss()
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = OffsetDrawerAccent,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Playing ${formatOffsetTime(draftStartUs)} \u2192 ${formatOffsetTime(previewEndUs)} of ${formatOffsetTime(sourceDurationUs)}",
            color = OffsetDrawerAccent,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (maxSlipStartUs > 0L) {
            Slider(
                value = draftStartUs.toFloat(),
                onValueChange = { raw ->
                    draftStartUs = raw.roundToLong().coerceIn(0L, maxSlipStartUs)
                },
                onValueChangeFinished = {
                    onCommit(draftStartUs)
                },
                valueRange = 0f..maxSlipStartUs.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = OffsetDrawerAccent,
                    inactiveTrackColor = OffsetDrawerTrack,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "00:00",
                    color = OffsetDrawerTextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Start from ${formatOffsetTime(draftStartUs)}",
                    color = OffsetDrawerTextMuted,
                    fontSize = 11.sp,
                )
                Text(
                    text = formatOffsetTime(sourceDurationUs),
                    color = OffsetDrawerTextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        } else {
            Text(
                text = "Full audio fits in the timeline (trim the clip edge to slip inside it).",
                color = OffsetDrawerTextMuted,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = 12.dp),
            )
        }
    }
}

private fun formatOffsetTime(timeUs: Long): String {
    val totalSeconds = (timeUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
