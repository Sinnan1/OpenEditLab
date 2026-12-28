package com.yourorg.appname.feature.editor

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.EffectNode
import com.yourorg.appname.core.shaders.BuiltInEffectRegistry
import com.yourorg.appname.core.shaders.ShaderEffectSpec
import kotlin.math.roundToInt

private val EffectsDrawerBg = Color(0xFF101014)
private val EffectsSurface = Color(0xFF1A1A22)
private val EffectsBorder = Color(0xFF282832)
private val EffectsAccent = Color(0xFF00D1FF)
private val EffectsTextPrimary = Color(0xFFF4F4F7)
private val EffectsTextMuted = Color(0xFF8A8A98)
private val EffectsDanger = Color(0xFFFF5C5C)

@Composable
fun EffectsDrawer(
    appliedEffects: List<EffectNode>,
    onApplyEffect: (effectId: String, defaultIntensity: Float) -> Unit,
    onLiveIntensityChange: (effectId: String, intensity: Float) -> Unit,
    onCommitIntensity: (effectId: String, intensity: Float) -> Unit,
    onRemoveEffect: (effectId: String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val specs = remember { BuiltInEffectRegistry.listSpecs() }
    val appliedById = remember(appliedEffects) { appliedEffects.associateBy { it.effectId } }

    var activeEffectId by remember { mutableStateOf(appliedEffects.lastOrNull()?.effectId) }

    // Keep focused effect valid if effects list changes (undo / redo / remove / clear)
    LaunchedEffect(appliedEffects) {
        if (activeEffectId != null && appliedEffects.none { it.effectId == activeEffectId }) {
            activeEffectId = appliedEffects.lastOrNull()?.effectId
        } else if (activeEffectId == null && appliedEffects.isNotEmpty()) {
            activeEffectId = appliedEffects.last().effectId
        }
    }

    val activeNode = activeEffectId?.let { appliedById[it] }
    val activeSpec = activeEffectId?.let { id -> specs.firstOrNull { it.id == id } }
    var draftIntensity by remember(activeNode?.effectId, activeNode?.intensity) {
        mutableFloatStateOf(activeNode?.intensity ?: 0f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(244.dp)
            .background(EffectsDrawerBg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header row: Clear All | Title + count badge | Done
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = {
                    activeEffectId = null
                    onClearAll()
                },
                enabled = appliedEffects.isNotEmpty(),
            ) {
                Text(
                    text = "Clear All",
                    color = if (appliedEffects.isNotEmpty()) EffectsTextPrimary else EffectsTextMuted.copy(alpha = 0.4f),
                    fontSize = 13.sp,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = activeSpec?.displayName ?: "Effects",
                    color = EffectsTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (appliedEffects.size > 1) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = EffectsAccent.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = "${appliedEffects.size}",
                            color = EffectsAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = EffectsAccent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Intensity slider (shown when an applied effect is focused)
        if (activeNode != null && activeSpec != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${(draftIntensity * 100f).roundToInt()}%",
                    color = EffectsAccent,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(38.dp),
                )
                Slider(
                    value = draftIntensity,
                    onValueChange = { value ->
                        draftIntensity = value
                        onLiveIntensityChange(activeNode.effectId, value)
                    },
                    onValueChangeFinished = {
                        onCommitIntensity(activeNode.effectId, draftIntensity)
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = EffectsAccent,
                        inactiveTrackColor = EffectsBorder,
                    ),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        val removingId = activeNode.effectId
                        activeEffectId = null
                        onRemoveEffect(removingId)
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove effect",
                        tint = EffectsDanger,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Tap an effect to apply and tune intensity",
                    color = EffectsTextMuted,
                    fontSize = 12.sp,
                )
            }
        }

        // Horizontal scrollable effect tiles: None + 10 built-in effects
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EffectTile(
                icon = Icons.Rounded.Block,
                label = "None",
                isApplied = appliedEffects.isEmpty(),
                isFocused = appliedEffects.isEmpty(),
                onClick = {
                    activeEffectId = null
                    onClearAll()
                },
            )

            specs.forEach { spec ->
                val isApplied = appliedById.containsKey(spec.id)
                val isFocused = activeEffectId == spec.id
                EffectTile(
                    icon = iconForEffect(spec.id),
                    label = spec.displayName,
                    isApplied = isApplied,
                    isFocused = isFocused,
                    onClick = {
                        if (!isApplied) {
                            onApplyEffect(spec.id, spec.defaultIntensity)
                        }
                        activeEffectId = spec.id
                    },
                )
            }
        }
    }
}

@Composable
private fun EffectTile(
    icon: ImageVector,
    label: String,
    isApplied: Boolean,
    isFocused: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = when {
        isFocused -> EffectsAccent
        isApplied -> EffectsAccent.copy(alpha = 0.55f)
        else -> EffectsBorder
    }

    Column(
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(48.dp),
            shape = RoundedCornerShape(10.dp),
            color = if (isFocused) EffectsAccent.copy(alpha = 0.16f) else EffectsSurface,
            border = BorderStroke(if (isFocused || isApplied) 1.5.dp else 1.dp, borderColor),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (isApplied || isFocused) EffectsAccent else EffectsTextPrimary,
                    modifier = Modifier.size(22.dp),
                )
                if (isApplied && !isFocused) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(5.dp)
                            .background(EffectsAccent, CircleShape),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            color = if (isFocused || isApplied) EffectsAccent else EffectsTextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun iconForEffect(effectId: String): ImageVector = when (effectId) {
    "bw_film" -> Icons.Rounded.FilterBAndW
    "vintage_vhs" -> Icons.Rounded.Tv
    "chromatic_aberration" -> Icons.Rounded.MovieFilter
    "glitch" -> Icons.Rounded.AutoAwesome
    "gaussian_blur" -> Icons.Rounded.BlurOn
    "camera_shake" -> Icons.Rounded.Vibration
    "film_grain" -> Icons.Rounded.Grain
    "halation_glow" -> Icons.Rounded.Flare
    "zoom_pulse" -> Icons.Rounded.ZoomIn
    "vignette_noir" -> Icons.Rounded.MovieFilter
    else -> Icons.Rounded.AutoAwesome
}
