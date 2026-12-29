package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project

/**
 * Pure structural key identifying the subset of [Project] state that requires
 * recompiling and replacing the Media3 [androidx.media3.transformer.Composition].
 *
 * In preview, `OverlayEffect(TimelineBitmapOverlay)` is always attached and reads
 * `imageOverlays`, `textOverlays`, `lyricCues`, and `lyricStyle` through live providers.
 * Therefore overlays, text, lyrics, streaming cues, color/effect sliders, video transforms,
 * selection, playback state, and timestamps are intentionally excluded so none of them
 * ever trigger a player rebuild.
 */
data class CompositionBuildKey(
    val aspectRatio: AspectRatio,
    val clipKeys: List<ClipBuildKey>,
    val audioKeys: List<AudioBuildKey>,
) {
    companion object {
        fun fromProject(project: Project): CompositionBuildKey = CompositionBuildKey(
            aspectRatio = project.aspectRatio,
            clipKeys = project.videoClips.map { clip ->
                ClipBuildKey(
                    id = clip.id,
                    sourceUri = clip.sourceUri,
                    trimStartUs = clip.trimStartUs,
                    trimEndUs = clip.trimEndUs,
                    hasAudio = clip.hasAudio,
                    volume = clip.volume,
                    transition = clip.outTransition,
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
                    fadeInUs = audio.fadeInUs,
                    fadeOutUs = audio.fadeOutUs,
                )
            },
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
    val transition: com.yourorg.appname.core.model.TransitionNode? = null,
)

data class AudioBuildKey(
    val id: String,
    val sourceUri: String,
    val timelineStartUs: Long,
    val trimStartUs: Long,
    val trimEndUs: Long,
    val volume: Float,
    val fadeInUs: Long,
    val fadeOutUs: Long,
)
