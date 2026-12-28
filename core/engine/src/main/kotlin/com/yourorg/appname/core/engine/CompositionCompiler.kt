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
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.VideoClip

/**
 * Compiles an immutable [Project] into a Media3 [Composition].
 *
 * Accepts an optional [perClipVideoEffects] provider so later steps can attach
 * GLSL shader effects per clip without changing this compiler's structure.
 */
@OptIn(UnstableApi::class)
class CompositionCompiler {

    fun compile(
        project: Project,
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

            val clipEffects = perClipVideoEffects(clip)
            val builder = EditedMediaItem.Builder(mediaItem)
                .setDurationUs(clip.sourceDurationUs.coerceAtLeast(1L))
                .setRemoveAudio(!clip.hasAudio)

            if (clipEffects.isNotEmpty()) {
                builder.setEffects(Effects(emptyList(), clipEffects))
            }

            builder.build()
        }

        val anyClipHasAudio = project.videoClips.any { it.hasAudio }
        val sequence = if (anyClipHasAudio) {
            // withAudioAndVideoFrom already sets explicit track types in Media3 1.11.2,
            // so silent clips with setRemoveAudio(true) are handled safely.
            EditedMediaItemSequence.withAudioAndVideoFrom(editedItems)
        } else {
            EditedMediaItemSequence.withVideoFrom(editedItems)
        }

        val (width, height) = previewDimensions(project.aspectRatio)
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
        fun previewDimensions(aspectRatio: AspectRatio): Pair<Int, Int> = when (aspectRatio) {
            AspectRatio.PORTRAIT_9_16 -> 720 to 1280
            AspectRatio.LANDSCAPE_16_9 -> 1280 to 720
            AspectRatio.SQUARE_1_1 -> 1080 to 1080
        }
    }
}
