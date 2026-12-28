package com.yourorg.appname.core.shaders

import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.model.EffectNode

/** Metadata descriptor for a pluggable shader preset (Milestone 2). */
data class ShaderEffectSpec(
    val id: String,
    val displayName: String,
    val category: String,
    val defaultIntensity: Float = 1f,
)

/** Registry contract for resolving [EffectNode] instances to Media3 [Effect]s (Milestone 2). */
@OptIn(UnstableApi::class)
interface EffectRegistry {
    fun listSpecs(): List<ShaderEffectSpec>
    fun createEffect(node: EffectNode): Effect?
}
