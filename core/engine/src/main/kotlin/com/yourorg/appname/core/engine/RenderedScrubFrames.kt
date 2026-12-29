package com.yourorg.appname.core.engine

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.inspector.frame.FrameExtractor
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal data class ScrubTarget(val clip: Int, val sourceUs: Long, val offsetUs: Long)

internal fun Project.scrubTarget(timeUs: Long): ScrubTarget? {
    if (timeUs < 0) return null
    var start = 0L
    for ((index, clip) in videoClips.withIndex()) {
        if (timeUs < start + clip.trimmedDurationUs) {
            val offset = start - clip.trimStartUs
            return ScrubTarget(index, timeUs - offset, offset)
        }
        start += clip.trimmedDurationUs
    }
    return null
}

// FrameExtractor uses source timestamps. Each shader needs the project clock for motion,
// masks and captions. Return the original clock to the extractor after each pass.
@OptIn(UnstableApi::class)
private class ProjectClock(private val effect: GlEffect, private val offsetUs: Long) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        val program = effect.toGlShaderProgram(context, useHdr)
        return object : GlShaderProgram by program {
            override fun queueInputFrame(provider: GlObjectsProvider, texture: GlTextureInfo, timeUs: Long) {
                program.queueInputFrame(provider, texture, timeUs + offsetUs)
            }
            override fun setOutputListener(listener: GlShaderProgram.OutputListener) {
                program.setOutputListener(object : GlShaderProgram.OutputListener by listener {
                    override fun onOutputFrameAvailable(texture: GlTextureInfo, timeUs: Long) {
                        listener.onOutputFrameAvailable(texture, timeUs - offsetUs)
                    }
                })
            }
        }
    }
}

@OptIn(UnstableApi::class)
object RenderedScrubFrames {
    suspend fun fill(
        context: Context, project: Project, cache: OverlayBitmapCache, fonts: FontRegistry?,
        samples: List<Long>, publish: (Long, Bitmap) -> Unit,
    ) {
        val groups = samples.mapNotNull { time ->
            project.scrubTarget(time)?.let { time to it }
        }.groupBy { it.second.clip }
        for ((index, group) in groups) {
            currentCoroutineContext().ensureActive()
            // Extractor owns the shader instances and releases them on close.
            val composition = CompositionCompiler().compile(project, targetShortEdgePx = 144,
                overlayBitmapCache = cache, fontRegistry = fonts) ?: return
            val clipEffects = composition.sequences.first().editedMediaItems[index].effects.videoEffects
            val offset = group.first().second.offsetUs
            val effects = (clipEffects + composition.effects.videoEffects).map { effect ->
                if (offset == 0L || effect is Presentation) effect else ProjectClock(effect as GlEffect, offset)
            }
            val media = MediaItem.fromUri(project.videoClips[index].sourceUri)
            val extractor = FrameExtractor.Builder(context.applicationContext, media)
                .setSeekParameters(SeekParameters.EXACT).setEffects(effects).build()
            try {
                for ((time, target) in group) {
                    currentCoroutineContext().ensureActive()
                    val frame = withTimeoutOrNull(3500L) {
                        extractor.getFrame(target.sourceUs / 1000).awaitResult()
                    } ?: break
                    publish(time, frame.bitmap)
                }
            } finally {
                extractor.close()
            }
        }
    }
}
