package com.yourorg.appname.core.shaders

import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.model.EffectNode

/** Metadata and GLSL fragment shader source for a pluggable video effect. */
data class ShaderEffectSpec(
    val id: String,
    val displayName: String,
    val category: String,
    val defaultIntensity: Float = 1f,
    val fragmentShaderSource: String,
    val isTimeBased: Boolean = false,
)

/** Registry contract for resolving [EffectNode] entries to Media3 [Effect] instances. */
@OptIn(UnstableApi::class)
interface EffectRegistry {
    fun listSpecs(): List<ShaderEffectSpec>

    fun findSpec(effectId: String): ShaderEffectSpec? =
        listSpecs().firstOrNull { it.id == effectId }

    fun createEffect(node: EffectNode): Effect? =
        createEffect(
            effectId = node.effectId,
            intensityProvider = { node.intensity },
            skipWhenZero = true,
        )

    fun createEffect(
        effectId: String,
        intensityProvider: () -> Float,
        skipWhenZero: Boolean = true,
    ): Effect?
}
