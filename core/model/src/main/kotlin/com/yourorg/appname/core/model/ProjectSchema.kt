package com.yourorg.appname.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

/** Supported project output aspect ratios. */
@Serializable
enum class AspectRatio(
    val widthRatio: Int,
    val heightRatio: Int,
) {
    PORTRAIT_9_16(9, 16),
    LANDSCAPE_16_9(16, 9),
    SQUARE_1_1(1, 1),
}

/** Per-clip color and tone adjustment parameters. */
@Serializable
data class AdjustmentParams(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val temperature: Float = 0f,
    val vignette: Float = 0f,
) {
    fun isNeutral(): Boolean =
        exposure == 0f &&
            contrast == 0f &&
            saturation == 0f &&
            temperature == 0f &&
            vignette == 0f
}

/** Visual effect node attached to a video clip. */
@Serializable
data class EffectNode(
    val id: String,
    val effectId: String,
    val intensity: Float = 1f,
    val params: Map<String, Float> = emptyMap(),
)

/** Transition node applied at the outgoing boundary of a video clip. */
@Serializable
data class TransitionNode(
    val id: String,
    val transitionId: String,
    val durationUs: Long = 300_000L,
)

/** Entrance animation applied to a [TextOverlay]. */
@Serializable
enum class TextAnimation {
    NONE,
    FADE,
    POP,
    SLIDE_UP,
}

/** Visual style presets for burned-in kinetic lyrics. */
@Serializable
enum class LyricStylePreset {
    KARAOKE_HIGHLIGHT,
    MINIMAL_CENTER,
    BOLD_REEL,
    PILL_BOX,
}

/** Persisted styling configuration for burned-in lyric cues. */
@Serializable
data class LyricStyleConfig(
    val preset: LyricStylePreset = LyricStylePreset.KARAOKE_HIGHLIGHT,
    val fontId: String = "sans_bold",
    val yNorm: Float = 0.80f,
    val textSizeSp: Float = 26f,
    val textColorArgb: Long = 0xFFFFFFFF,
    val highlightColorArgb: Long = 0xFF00D1FF,
)

/** Text overlay positioned on the normalized canvas coordinate system. */
@Serializable
data class TextOverlay(
    val id: String,
    val text: String,
    val startUs: Long,
    val endUs: Long,
    val fontId: String = "default",
    val xNorm: Float = 0.5f,
    val yNorm: Float = 0.5f,
    val scale: Float = 1f,
    val colorArgb: Long = 0xFFFFFFFF,
    val fontSizeSp: Float = 32f,
    val strokeColorArgb: Long = 0xFF000000,
    val strokeWidthPx: Float = 4f,
    val backgroundColorArgb: Long = 0x00000000,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1f,
    val animation: TextAnimation = TextAnimation.NONE,
    val zIndex: Int = 0,
) {
    val durationUs: Long
        get() = (endUs - startUs).coerceAtLeast(0L)
}

/** Image or PNG overlay placed on the normalized canvas coordinate system. */
@Serializable
data class ImageOverlay(
    val id: String,
    val sourceUri: String,
    val displayName: String = "Overlay",
    val startUs: Long,
    val endUs: Long,
    val xNorm: Float = 0.5f,
    val yNorm: Float = 0.5f,
    val scale: Float = 0.4f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1f,
    val zIndex: Int = 0,
) {
    val durationUs: Long
        get() = (endUs - startUs).coerceAtLeast(0L)
}

/** Word-level timing token inside a lyric cue. */
@Serializable
data class LyricWord(
    val text: String,
    val startUs: Long,
    val endUs: Long,
)

/** Timed lyric or caption cue with optional word-level timings. */
@Serializable
data class LyricCue(
    val id: String,
    val text: String,
    val startUs: Long,
    val endUs: Long,
    val words: List<LyricWord> = emptyList(),
)

/** Per-clip canvas transform (pinch-to-zoom, pan, rotate) rendered on GPU via GLSL. */
@Serializable
data class VideoTransform(
    val scale: Float = 1f,
    val offsetXNorm: Float = 0f,
    val offsetYNorm: Float = 0f,
    val rotationDegrees: Float = 0f,
) {
    val isIdentity: Boolean
        get() = abs(scale - 1f) < 0.001f &&
            abs(offsetXNorm) < 0.001f &&
            abs(offsetYNorm) < 0.001f &&
            abs(rotationDegrees) < 0.05f
}

/** Single video clip on the main timeline track. */
@Serializable
data class VideoClip(
    val id: String,
    val sourceUri: String,
    val sourceDurationUs: Long,
    val trimStartUs: Long = 0L,
    val trimEndUs: Long = sourceDurationUs,
    val width: Int = 0,
    val height: Int = 0,
    val rotationDegrees: Int = 0,
    val volume: Float = 1f,
    val hasAudio: Boolean = true,
    val adjustments: AdjustmentParams = AdjustmentParams(),
    val effects: List<EffectNode> = emptyList(),
    val outTransition: TransitionNode? = null,
    val transform: VideoTransform = VideoTransform(),
) {
    val trimmedDurationUs: Long
        get() = (trimEndUs - trimStartUs).coerceAtLeast(0L)
}

/** Audio clip placed on an auxiliary audio track. */
@Serializable
data class AudioClip(
    val id: String,
    val sourceUri: String,
    val sourceDurationUs: Long,
    val timelineStartUs: Long = 0L,
    val trimStartUs: Long = 0L,
    val trimEndUs: Long = sourceDurationUs,
    val volume: Float = 1f,
    val displayName: String = "Audio",
    val laneIndex: Int = 0,
    val beatMarkersUs: List<Long> = emptyList(),
    val detectedBpm: Float? = null,
) {
    val trimmedDurationUs: Long
        get() = (trimEndUs - trimStartUs).coerceAtLeast(0L)

    val timelineEndUs: Long
        get() = timelineStartUs + trimmedDurationUs
}

/** Root immutable project document persisted as JSON. */
@Serializable
data class Project(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val aspectRatio: AspectRatio = AspectRatio.PORTRAIT_9_16,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val videoClips: List<VideoClip> = emptyList(),
    val audioClips: List<AudioClip> = emptyList(),
    val imageOverlays: List<ImageOverlay> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val lyricCues: List<LyricCue> = emptyList(),
    val lyricStyle: LyricStyleConfig = LyricStyleConfig(),
) {
    val totalDurationUs: Long
        get() = videoClips.sumOf { it.trimmedDurationUs }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

/** Shared forward-compatible JSON serializer configuration for project files. */
val ProjectJson: Json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}
