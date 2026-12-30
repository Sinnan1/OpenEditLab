package com.yourorg.appname.core.engine

import com.yourorg.appname.core.model.*
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.overlays.LayerCompositeEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.yourorg.appname.core.model.AdjustmentParams
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.transitionWindows
import com.yourorg.appname.core.shaders.CutEffect
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.VideoClip
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import com.yourorg.appname.core.overlays.TimelineBitmapOverlay
import com.yourorg.appname.core.shaders.BuiltInEffectRegistry
import com.yourorg.appname.core.shaders.ColorAdjustmentEffect
import com.yourorg.appname.core.shaders.EffectRegistry
import com.yourorg.appname.core.shaders.LiveVideoTransformHolder
import com.yourorg.appname.core.shaders.VideoTransformEffect
import kotlin.math.abs

/**
 * Compiles an immutable [Project] into a Media3 [Composition].
 *
 * Supports:
 * - Main video sequence with per-clip color adjustments, GLSL effects, and seek-safe [GainProcessor] volume.
 * - Auxiliary audio-only sequences positioned with [EditedMediaItemSequence.Builder.addGap].
 * - Composition-level [OverlayEffect] backed by [TimelineBitmapOverlay] for image/PNG layers.
 */
@OptIn(UnstableApi::class)
class CompositionCompiler {

    fun compile(
        project: Project,
        targetShortEdgePx: Int = DEFAULT_PREVIEW_SHORT_EDGE_PX,
        liveAdjustmentLookup: ((clipId: String) -> (() -> AdjustmentParams)?)? = null,
        liveEffectLookup: ((clipId: String, effectId: String) -> (() -> Float)?)? = null,
        liveVideoTransformLookup: ((clipId: String) -> LiveVideoTransformHolder?)? = null,
        effectRegistry: EffectRegistry = BuiltInEffectRegistry,
        overlayBitmapCache: OverlayBitmapCache? = null,
        fontRegistry: FontRegistry? = null,
        liveImageOverlaysProvider: (() -> List<ImageOverlay>)? = null,
        onImagesRendered: ((List<ImageOverlay>) -> Unit)? = null,
        liveTextOverlaysProvider: (() -> List<TextOverlay>)? = null,
        liveLyricCuesProvider: (() -> List<LyricCue>)? = null,
        liveLyricStyleProvider: (() -> LyricStyleConfig)? = null,
        perClipVideoEffects: (VideoClip) -> List<Effect> = { emptyList() },
    ): Composition? {
        if (project.videoClips.isEmpty()) return null

        val (width, height) = outputDimensions(project.aspectRatio, targetShortEdgePx)

        var sequenceUs = 0L
        val editedItems = project.videoClips.map { clip ->
            val startUs = sequenceUs
            sequenceUs += clip.trimmedDurationUs
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionUs(clip.trimStartUs.coerceAtLeast(0L))
                .setEndPositionUs(clip.trimEndUs.coerceAtLeast(clip.trimStartUs))
                .build()

            val mediaItem = MediaItem.Builder()
                .setUri(clip.sourceUri)
                .setClippingConfiguration(clipping)
                .build()

            // Attach Presentation per-clip BEFORE VideoTransformEffect so zoomed/rotated clips
            // (e.g. 16:9 inside 9:16) expand to fill the full output canvas with zero letterbox clip.
            val clipPresentation = Presentation.createForWidthAndHeight(
                width,
                height,
                Presentation.LAYOUT_SCALE_TO_FIT,
            )

            val liveTransformHolder = liveVideoTransformLookup?.invoke(clip.id)
            val transformEffect = if (liveTransformHolder != null) {
                VideoTransformEffect(
                    transformProvider = liveTransformHolder.provider(),
                    skipWhenIdentity = false,
                    sampleAt = { liveTransformHolder.atTime(it - startUs) },
                )
            } else {
                VideoTransformEffect(
                    transformProvider = { clip.transform },
                    skipWhenIdentity = clip.keys.isEmpty(),
                    sampleAt = { clip.transformAt(it - startUs) },
                )
            }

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
                add(clipPresentation)
                add(transformEffect)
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

            val isMuted = !clip.hasAudio || clip.volume <= MIN_AUDIBLE_VOLUME
            val audioProcessors = if (!isMuted) buildVolumeProcessors(clip.volume) else emptyList()

            EditedMediaItem.Builder(mediaItem)
                .setDurationUs(clip.sourceDurationUs.coerceAtLeast(1L))
                .setRemoveAudio(isMuted)
                .setEffects(Effects(audioProcessors, clipEffects))
                .build()
        }

        val anyClipHasAudio = project.videoClips.any { it.hasAudio && it.volume > MIN_AUDIBLE_VOLUME }
        val videoSequence = if (anyClipHasAudio) {
            // withAudioAndVideoFrom already sets explicit track types in Media3 1.11.2,
            // so silent/muted clips with setRemoveAudio(true) are handled safely.
            EditedMediaItemSequence.withAudioAndVideoFrom(editedItems)
        } else {
            EditedMediaItemSequence.withVideoFrom(editedItems)
        }

        val totalVideoDurationUs = project.totalDurationUs
        val audioSequences = project.audioClips.mapNotNull { audioClip ->
            buildAudioLayerSequence(audioClip, totalVideoDurationUs)
        }

        val allSequences = buildList {
            add(videoSequence)
            addAll(audioSequences)
        }

        val hasImageOverlays = project.imageOverlays.isNotEmpty()
        val hasTextOverlays = project.textOverlays.isNotEmpty()
        val hasLyrics = project.lyricCues.isNotEmpty()
        val hasLiveOverlayProviders = liveImageOverlaysProvider != null ||
            liveTextOverlaysProvider != null ||
            liveLyricCuesProvider != null ||
            liveLyricStyleProvider != null
        // Always attach OverlayEffect in preview (when live providers + cache are supplied)
        // so adding the first image overlay, text overlay, or auto-lyric never rebuilds the player.
        // Keep conditional attachment on export so empty projects skip the pass during MP4 encode.
        val shouldAttachOverlayEffect = overlayBitmapCache != null &&
            (hasLiveOverlayProviders || hasImageOverlays || hasTextOverlays || hasLyrics)

        val compositionVideoEffects = buildList<Effect> {
            val cuts = project.transitionWindows()
            if (cuts.isNotEmpty()) add(CutEffect(cuts))
            if (shouldAttachOverlayEffect) {
                val imagesProvider = liveImageOverlaysProvider ?: { project.imageOverlays }
                val textsProvider = liveTextOverlaysProvider ?: { project.textOverlays }
                val lyricsProvider = liveLyricCuesProvider ?: { project.lyricCues }
                val styleProvider = liveLyricStyleProvider ?: { project.lyricStyle }
                if (hasLiveOverlayProviders || hasImageOverlays) {
                    add(LayerCompositeEffect(imagesProvider, overlayBitmapCache, onImagesRendered))
                }
                val bitmapOverlay = TimelineBitmapOverlay(
                    imageOverlaysProvider = { emptyList() },
                    bitmapCache = overlayBitmapCache,
                    canvasWidth = width,
                    canvasHeight = height,
                    textOverlaysProvider = textsProvider,
                    lyricCuesProvider = lyricsProvider,
                    lyricStyleProvider = styleProvider,
                    fontRegistry = fontRegistry,
                )
                add(OverlayEffect(listOf(bitmapOverlay)))
            }
        }

        return Composition.Builder(allSequences)
            .setEffects(Effects(emptyList(), compositionVideoEffects))
            .build()
    }

    private fun buildAudioLayerSequence(
        clip: AudioClip,
        totalVideoDurationUs: Long,
    ): EditedMediaItemSequence? {
        if (clip.volume <= MIN_AUDIBLE_VOLUME) return null
        if (clip.timelineStartUs >= totalVideoDurationUs) return null

        val remainingVideoUs = totalVideoDurationUs - clip.timelineStartUs
        val effectiveDurationUs = minOf(clip.trimmedDurationUs, remainingVideoUs)
        if (effectiveDurationUs <= 0L) return null

        val effectiveTrimStartUs = clip.trimStartUs.coerceAtLeast(0L)
        val effectiveTrimEndUs = effectiveTrimStartUs + effectiveDurationUs

        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionUs(effectiveTrimStartUs)
            .setEndPositionUs(effectiveTrimEndUs)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(clip.sourceUri)
            .setClippingConfiguration(clipping)
            .build()

        val (fadeIn, fadeOut) = clip.fadesFor(effectiveDurationUs)
        val audioProcessors = if (fadeIn == 0L && fadeOut == 0L) {
            buildVolumeProcessors(clip.volume)
        } else {
            val volume = clip.volume.coerceIn(0f, 2f)
            val gains = DefaultGainProvider.Builder(volume)
            if (fadeIn > 0) gains.addFadeAt(0L, fadeIn) { frame, length ->
                volume * DefaultGainProvider.FADE_IN_LINEAR.getGainFactorAt(frame, length)
            }
            if (fadeOut > 0) gains.addFadeAt(effectiveDurationUs - fadeOut, fadeOut) { frame, length ->
                volume * DefaultGainProvider.FADE_OUT_LINEAR.getGainFactorAt(frame, length)
            }
            listOf(GainProcessor(gains.build()))
        }
        val editedAudioItem = EditedMediaItem.Builder(mediaItem)
            .setDurationUs(clip.sourceDurationUs.coerceAtLeast(1L))
            .setRemoveVideo(true)
            .setEffects(Effects(audioProcessors, emptyList()))
            .build()

        val builder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        if (clip.timelineStartUs > 0L) {
            builder.addGap(clip.timelineStartUs)
        }
        return builder.addItem(editedAudioItem).build()
    }

    private fun buildVolumeProcessors(volume: Float): List<AudioProcessor> {
        val safeVolume = volume.coerceIn(0f, 2f)
        if (abs(safeVolume - 1f) < UNITY_VOLUME_EPSILON) return emptyList()
        val gainProvider = DefaultGainProvider.Builder(safeVolume).build()
        return listOf(GainProcessor(gainProvider))
    }

    companion object {
        const val DEFAULT_PREVIEW_SHORT_EDGE_PX = 720
        const val MIN_AUDIBLE_VOLUME = 0.001f
        private const val UNITY_VOLUME_EPSILON = 0.001f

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
