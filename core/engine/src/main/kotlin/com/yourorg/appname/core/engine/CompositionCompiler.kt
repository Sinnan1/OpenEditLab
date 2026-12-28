package com.yourorg.appname.core.engine

import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.yourorg.appname.core.model.AdjustmentParams
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.VideoClip
import com.yourorg.appname.core.shaders.BuiltInEffectRegistry
import com.yourorg.appname.core.shaders.ColorAdjustmentEffect
import com.yourorg.appname.core.shaders.EffectRegistry

/**
 * Compiles an immutable [Project] into a Media3 [Composition].
 *
 * Supports live 60fps shader uniform updates during preview via [liveAdjustmentLookup]
 * (with `skipWhenNeutral = false`) and static no-op-skipping adjustments for export.
 */
@OptIn(UnstableApi::class)
class CompositionCompiler {

    fun compile(
        project: Project,
        targetShortEdgePx: Int = DEFAULT_PREVIEW_SHORT_EDGE_PX,
        liveAdjustmentLookup: ((clipId: String) -> (() -> AdjustmentParams)?)? = null,
        liveEffectLookup: ((clipId: String, effectId: String) -> (() -> Float)?)? = null,
        effectRegistry: EffectRegistry = BuiltInEffectRegistry,
        perClipVideoEffects: (VideoClip) -> List<Effect> = { emptyList() },
    ): Composition? {
        if (project.videoClips.isEmpty()) return null

        val editedItems = project.videoClips.map { clip ->
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionUs(clip.trimStartUs.coerceAtLeast(0L))
                .setEndPositionUs(clip.trimEndUs.coerceAtLeast(clip.trimStartUs))
                .build()

            val mediaItem = MediaItem.Builder()
                .setUri(clip.sourceUri)
                .setClippingConfiguration(clipping)
                .build()

            val liveProvider = liveAdjustmentLookup?.invoke(clip.id)
            val colorEffect = if (liveProvider != null) {
                ColorAdjustmentEffect(
                    paramsProvider = liveProvider,
                    skipWhenNeutral = false,
                )
            } else {
                ColorAdjustmentEffect(
                    paramsProvider = { clip.adjustments },
                    skipWhenNeutral = true,
                )
            }

            val clipEffects = buildList {
                add(colorEffect)
                clip.effects.forEach { effectNode ->
                    val liveIntensityProvider = liveEffectLookup?.invoke(clip.id, effectNode.effectId)
                    val effect = if (liveIntensityProvider != null) {
                        effectRegistry.createEffect(
                            effectId = effectNode.effectId,
                            intensityProvider = liveIntensityProvider,
                            skipWhenZero = false,
                        )
                    } else {
                        effectRegistry.createEffect(
                            effectId = effectNode.effectId,
                            intensityProvider = { effectNode.intensity },
                            skipWhenZero = true,
                        )
                    }
                    if (effect != null) {
                        add(effect)
                    }
                }
                addAll(perClipVideoEffects(clip))
            }

            EditedMediaItem.Builder(mediaItem)
                .setDurationUs(clip.sourceDurationUs.coerceAtLeast(1L))
                .setRemoveAudio(!clip.hasAudio)
                .setEffects(Effects(emptyList(), clipEffects))
                .build()
        }

        val anyClipHasAudio = project.videoClips.any { it.hasAudio }
        val sequence = if (anyClipHasAudio) {
            // withAudioAndVideoFrom already sets explicit track types in Media3 1.11.2,
            // so silent clips with setRemoveAudio(true) are handled safely.
            EditedMediaItemSequence.withAudioAndVideoFrom(editedItems)
        } else {
            EditedMediaItemSequence.withVideoFrom(editedItems)
        }

        val (width, height) = outputDimensions(project.aspectRatio, targetShortEdgePx)
        val presentation = Presentation.createForWidthAndHeight(
            width,
            height,
            Presentation.LAYOUT_SCALE_TO_FIT,
        )

        return Composition.Builder(sequence)
            .setEffects(Effects(emptyList(), listOf(presentation)))
            .build()
    }

    companion object {
        const val DEFAULT_PREVIEW_SHORT_EDGE_PX = 720

        fun outputDimensions(
            aspectRatio: AspectRatio,
            shortEdgePx: Int,
        ): Pair<Int, Int> {
            val safeShort = shortEdgePx.coerceAtLeast(16)
            return when (aspectRatio) {
                AspectRatio.PORTRAIT_9_16 -> safeShort to (safeShort * 16 / 9)
                AspectRatio.LANDSCAPE_16_9 -> (safeShort * 16 / 9) to safeShort
                AspectRatio.SQUARE_1_1 -> safeShort to safeShort
            }
        }
    }
}
