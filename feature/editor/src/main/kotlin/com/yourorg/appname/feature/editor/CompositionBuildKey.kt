package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project

/**
 * Pure structural key identifying the subset of [Project] state that requires
 * recompiling and replacing the Media3 [androidx.media3.transformer.Composition].
 *
 * Transient UI state (`isPlaying`, `selection`, drawer open/close, live drag state),
 * color adjustment sliders, effect intensities, text content/font/style, lyric edits,
 * and overlay transforms are intentionally excluded so they update live without
 * triggering a player reset.
 */
data class CompositionBuildKey(
    val aspectRatio: AspectRatio,
    val clipKeys: List<ClipBuildKey>,
    val audioKeys: List<AudioBuildKey>,
    val overlayKeys: List<OverlayBuildKey>,
    val hasTextOrLyrics: Boolean,
) {
    companion object {
        fun fromProject(
            project: Project,
            hasStreamingLyrics: Boolean = false,
        ): CompositionBuildKey = CompositionBuildKey(
            aspectRatio = project.aspectRatio,
            clipKeys = project.videoClips.map { clip ->
                ClipBuildKey(
                    id = clip.id,
                    sourceUri = clip.sourceUri,
                    trimStartUs = clip.trimStartUs,
                    trimEndUs = clip.trimEndUs,
                    hasAudio = clip.hasAudio,
                    volume = clip.volume,
                    effectIds = clip.effects.map { it.effectId },
                )
            },
            audioKeys = project.audioClips.map { audio ->
                AudioBuildKey(
                    id = audio.id,
                    sourceUri = audio.sourceUri,
                    timelineStartUs = audio.timelineStartUs,
                    trimStartUs = audio.trimStartUs,
                    trimEndUs = audio.trimEndUs,
                    volume = audio.volume,
                )
            },
            overlayKeys = project.imageOverlays.map { overlay ->
                OverlayBuildKey(
                    id = overlay.id,
                    sourceUri = overlay.sourceUri,
                    startUs = overlay.startUs,
                    endUs = overlay.endUs,
                    zIndex = overlay.zIndex,
                )
            },
            hasTextOrLyrics = project.textOverlays.isNotEmpty() ||
                project.lyricCues.isNotEmpty() ||
                hasStreamingLyrics,
        )
    }
}

data class ClipBuildKey(
    val id: String,
    val sourceUri: String,
    val trimStartUs: Long,
    val trimEndUs: Long,
    val hasAudio: Boolean,
    val volume: Float,
    val effectIds: List<String>,
)

data class AudioBuildKey(
    val id: String,
    val sourceUri: String,
    val timelineStartUs: Long,
    val trimStartUs: Long,
    val trimEndUs: Long,
    val volume: Float,
)

data class OverlayBuildKey(
    val id: String,
    val sourceUri: String,
    val startUs: Long,
    val endUs: Long,
    val zIndex: Int,
)
