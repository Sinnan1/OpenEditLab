package com.yourorg.appname.feature.editor

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.FilterTiltShift
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.AdjustmentParams
import kotlin.math.abs
import kotlin.math.roundToInt

private val AdjustDrawerBg = Color(0xFF101014)
private val AdjustBorder = Color(0xFF282832)
private val AdjustAccent = Color(0xFF00D1FF)
private val AdjustTextPrimary = Color(0xFFF4F4F7)
private val AdjustTextMuted = Color(0xFF8A8A98)

private enum class AdjustmentField(
    val label: String,
    val icon: ImageVector,
    val minValue: Float,
    val maxValue: Float,
) {
    EXPOSURE("Exposure", Icons.Rounded.Brightness6, -1f, 1f),
    CONTRAST("Contrast", Icons.Rounded.Contrast, -1f, 1f),
    SATURATION("Saturation", Icons.Rounded.Palette, -1f, 1f),
    TEMPERATURE("Temp", Icons.Rounded.Thermostat, -1f, 1f),
    VIGNETTE("Vignette", Icons.Rounded.FilterTiltShift, 0f, 1f),
}

@Composable
fun AdjustDrawer(
    currentParams: AdjustmentParams,
    onLiveChange: (AdjustmentParams) -> Unit,
    onCommit: (AdjustmentParams) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeField by remember { mutableStateOf(AdjustmentField.EXPOSURE) }
    var draftParams by remember(currentParams) { mutableStateOf(currentParams) }

    val activeValue = draftParams.valueFor(activeField)
    val displayInt = (activeValue * 100f).roundToInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(244.dp)
            .background(AdjustDrawerBg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header row: Reset | Title + live integer | Done
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = {
                    val neutral = AdjustmentParams()
                    draftParams = neutral
                    onLiveChange(neutral)
                    onCommit(neutral)
                },
                enabled = !draftParams.isNeutral(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset adjustments",
                    tint = if (!draftParams.isNeutral()) AdjustTextPrimary else AdjustTextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Reset",
                    color = if (!draftParams.isNeutral()) AdjustTextPrimary else AdjustTextMuted.copy(alpha = 0.4f),
                    fontSize = 13.sp,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = activeField.label,
                    color = AdjustTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (displayInt > 0 && activeField.minValue < 0f) "+$displayInt" else "$displayInt",
                    color = AdjustAccent,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = AdjustAccent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Slider mapped -100..100 (or 0..100 for Vignette)
        Slider(
            value = activeValue,
            onValueChange = { newValue ->
                val snapped = if (abs(newValue) < 0.015f) 0f else newValue
                val updated = draftParams.withValue(activeField, snapped)
                draftParams = updated
                onLiveChange(updated)
            },
            onValueChangeFinished = {
                onCommit(draftParams)
            },
            valueRange = activeField.minValue..activeField.maxValue,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = AdjustAccent,
                inactiveTrackColor = AdjustBorder,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        )

        // Parameter selector row with non-zero dot indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AdjustmentField.entries.forEach { field ->
                val isSelected = field == activeField
                val isModified = abs(draftParams.valueFor(field)) > 0.001f

                Column(
                    modifier = Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) AdjustAccent.copy(alpha = 0.14f) else Color.Transparent,
                        )
                        .clickable { activeField = field }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = field.icon,
                        contentDescription = field.label,
                        tint = if (isSelected) AdjustAccent else AdjustTextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = field.label,
                        color = if (isSelected) AdjustAccent else AdjustTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .background(
                                if (isModified) AdjustAccent else Color.Transparent,
                                CircleShape,
                            ),
                    )
                }
            }
        }
    }
}

private fun AdjustmentParams.valueFor(field: AdjustmentField): Float = when (field) {
    AdjustmentField.EXPOSURE -> exposure
    AdjustmentField.CONTRAST -> contrast
    AdjustmentField.SATURATION -> saturation
    AdjustmentField.TEMPERATURE -> temperature
    AdjustmentField.VIGNETTE -> vignette
}

private fun AdjustmentParams.withValue(field: AdjustmentField, value: Float): AdjustmentParams =
    when (field) {
        AdjustmentField.EXPOSURE -> copy(exposure = value)
        AdjustmentField.CONTRAST -> copy(contrast = value)
        AdjustmentField.SATURATION -> copy(saturation = value)
        AdjustmentField.TEMPERATURE -> copy(temperature = value)
        AdjustmentField.VIGNETTE -> copy(vignette = value)
    }
