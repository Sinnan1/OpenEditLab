package com.yourorg.appname.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.yourorg.appname.core.lyrics.beats.BeatDensity
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.TimelineOperations
import kotlin.math.abs
import kotlin.math.roundToInt

private val BeatsDrawerBg = Color(0xFF101014)
private val BeatsSurface = Color(0xFF1A1A22)
private val BeatsBorder = Color(0xFF282832)
private val BeatsAccent = Color(0xFFFFD43B) // CapCut beat dot yellow
private val BeatsOnAccent = Color(0xFF1A1400)
private val BeatsTextPrimary = Color(0xFFF4F4F7)
private val BeatsTextMuted = Color(0xFF8A8A98)

/**
 * CapCut-style Beat Detection & Manual Beat Marker drawer for a selected [AudioClip].
 */
@Composable
fun BeatsDrawer(
    audioClip: AudioClip,
    playheadTimelineUs: Long,
    isDetecting: Boolean,
    onAutoGenerate: (BeatDensity) -> Unit,
    onToggleBeatAtPlayhead: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedDensity by remember { mutableStateOf(BeatDensity.BEATS_2_ALL) }

    val sourcePlayheadUs = audioClip.trimStartUs + (playheadTimelineUs - audioClip.timelineStartUs)
    val inClipRange = sourcePlayheadUs in audioClip.trimStartUs..audioClip.trimEndUs
    val hasBeatNearPlayhead = inClipRange && audioClip.beatMarkersUs.any {
        abs(it - sourcePlayheadUs) <= TimelineOperations.DEFAULT_BEAT_REMOVE_TOLERANCE_US
    }
    val visibleBeatCount = audioClip.beatMarkersUs.count {
        it in audioClip.trimStartUs..audioClip.trimEndUs
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(BeatsDrawerBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header: Clear | Beats | Done
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = onClearAll,
                enabled = audioClip.beatMarkersUs.isNotEmpty() && !isDetecting,
            ) {
                Text(
                    text = "Clear",
                    color = if (audioClip.beatMarkersUs.isNotEmpty() && !isDetecting) {
                        BeatsTextPrimary
                    } else {
                        BeatsTextMuted.copy(alpha = 0.4f)
                    },
                    fontSize = 13.sp,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Beats",
                    color = BeatsTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                val bpm = audioClip.detectedBpm
                if (bpm != null && visibleBeatCount > 0) {
                    Text(
                        text = "${bpm.roundToInt()} BPM \u00b7 $visibleBeatCount beats",
                        color = BeatsAccent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                    )
                } else if (visibleBeatCount > 0) {
                    Text(
                        text = "$visibleBeatCount beat marker(s)",
                        color = BeatsAccent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = BeatsAccent,
                )
            }
        }

        // Segmented Beat Density Toggle: Beats 1 (Slow) | Beats 2 (Fast)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(BeatsSurface)
                .border(1.dp, BeatsBorder, RoundedCornerShape(10.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                BeatDensity.BEATS_1_MAJOR to "Beats 1 (Slow)",
                BeatDensity.BEATS_2_ALL to "Beats 2 (Fast)",
            ).forEach { (density, label) ->
                val selected = selectedDensity == density
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) BeatsAccent.copy(alpha = 0.2f) else Color.Transparent)
                        .border(
                            width = if (selected) 1.dp else 0.dp,
                            color = if (selected) BeatsAccent else Color.Transparent,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable(enabled = !isDetecting) { selectedDensity = density }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (selected) BeatsAccent else BeatsTextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }

        // Primary Auto Generate + Manual Add/Remove Beat row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { onAutoGenerate(selectedDensity) },
                enabled = !isDetecting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BeatsAccent,
                    contentColor = BeatsOnAccent,
                    disabledContainerColor = BeatsAccent.copy(alpha = 0.45f),
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp),
            ) {
                if (isDetecting) {
                    CircularProgressIndicator(
                        color = BeatsOnAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Detecting...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Auto Generate", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            OutlinedButton(
                onClick = onToggleBeatAtPlayhead,
                enabled = !isDetecting && inClipRange,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (hasBeatNearPlayhead) BeatsAccent else BeatsBorder,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.height(40.dp),
            ) {
                Icon(
                    imageVector = if (hasBeatNearPlayhead) Icons.Rounded.Remove else Icons.Rounded.Add,
                    contentDescription = null,
                    tint = if (inClipRange) BeatsAccent else BeatsTextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (hasBeatNearPlayhead) "Remove Beat" else "Add Beat",
                    color = if (inClipRange) BeatsTextPrimary else BeatsTextMuted.copy(alpha = 0.4f),
                    fontSize = 12.sp,
                )
            }
        }

        // Subtle helper hint
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = BeatsSurface.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Yellow dots snap trims & splits magnetically within 60ms.",
                color = BeatsTextMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}
