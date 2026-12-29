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

/** Display mode for original and translated English lyric lines. */
@Serializable
enum class LyricDisplayMode {
    ORIGINAL_ONLY,
    TRANSLATED_ONLY,
    BILINGUAL_STACKED,
}

/** Horizontal text alignment inside a [TextOverlay]. */
@Serializable
enum class TextAlignment {
    LEFT,
    CENTER,
    RIGHT,
}

/** Case transformation applied at render time without mutating raw text. */
@Serializable
enum class TextCase {
    NORMAL,
    UPPERCASE,
    LOWERCASE,
    TITLE,
}

/** Configurable drop shadow (blur 0f = crisp hard/3D shadow). */
@Serializable
data class TextShadowConfig(
    val enabled: Boolean = false,
    val colorArgb: Long = 0xFF000000,
    val opacity: Float = 0.75f,
    val blurRadius: Float = 8f,
    val distance: Float = 6f,
    val angleDegrees: Float = 45f,
)

/** Dual-pass neon outer/inner glow behind text. */
@Serializable
data class TextGlowConfig(
    val enabled: Boolean = false,
    val colorArgb: Long = 0xFF00D1FF,
    val intensity: Float = 0.7f,
    val radius: Float = 18f,
)

/** Rounded pill/card background behind text with customizable padding and radius. */
@Serializable
data class TextBackgroundConfig(
    val enabled: Boolean = false,
    val colorArgb: Long = 0xCC000000,
    val opacity: Float = 0.75f,
    val cornerRadius: Float = 12f,
    val paddingH: Float = 18f,
    val paddingV: Float = 10f,
)

/** Persisted styling configuration for burned-in lyric cues. */
@Serializable
data class LyricStyleConfig(
    val preset: LyricStylePreset = LyricStylePreset.KARAOKE_HIGHLIGHT,
    val fontId: String = "sans_bold",
    val yNorm: Float = 0.80f,
    val textSizeSp: Float = 26f,
    val textColorArgb: Long = 0xFFFFFFFF,
    val highlightColorArgb: Long = 0xFF00D1FF,
    val shadow: TextShadowConfig = TextShadowConfig(
        enabled = true,
        opacity = 0.65f,
        blurRadius = 6f,
        distance = 3f,
    ),
    val glow: TextGlowConfig = TextGlowConfig(),
    val strokeWidthPx: Float = 4f,
    val strokeColorArgb: Long = 0xFF000000,
    val letterSpacingEm: Float = 0f,
    val displayMode: LyricDisplayMode = LyricDisplayMode.ORIGINAL_ONLY,
    val translationFontScale: Float = 0.78f,
    val translationColorArgb: Long = 0xFFE6E6EC,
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
    val strokeOpacity: Float = 1f,
    val backgroundColorArgb: Long = 0x00000000,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1f,
    val animation: TextAnimation = TextAnimation.NONE,
    val zIndex: Int = 0,
    val shadow: TextShadowConfig = TextShadowConfig(),
    val glow: TextGlowConfig = TextGlowConfig(),
    val background: TextBackgroundConfig = TextBackgroundConfig(),
    val alignment: TextAlignment = TextAlignment.CENTER,
    val letterSpacingEm: Float = 0f,
    val lineSpacingMultiplier: Float = 1.15f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val textCase: TextCase = TextCase.NORMAL,
    val curveAmount: Float = 0f,
    val keys: List<MotionKey> = emptyList(),
) {
    val durationUs: Long
        get() = (endUs - startUs).coerceAtLeast(0L)
}

/** Source dimensions are in displayed orientation, after container rotation. */
@Serializable
data class OverlayVideo(
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val trimStartUs: Long = 0L,
)

@Serializable
enum class MaskShape { NONE, CIRCLE, RECTANGLE, LINEAR, MIRROR, HEART, STAR }

@Serializable
enum class LayerBlend { NORMAL, SCREEN, MULTIPLY, OVERLAY, DIFFERENCE, ADD }

@Serializable
data class OverlayStyle(
    val mask: MaskShape = MaskShape.NONE,
    val cx: Float = .5f,
    val cy: Float = .5f,
    val size: Float = .85f,
    val angle: Float = 0f,
    val feather: Float = 0f,
    val inverted: Boolean = false,
    val blend: LayerBlend = LayerBlend.NORMAL,
    val keyColor: Int? = null,
    val intensity: Float = .25f,
) {
    fun drag(dx: Float, dy: Float, width: Float, height: Float, degrees: Float): OverlayStyle {
        val a = Math.toRadians(degrees.toDouble())
        val c = kotlin.math.cos(a).toFloat()
        val s = kotlin.math.sin(a).toFloat()
        return copy(
            cx = (cx + (dx*c + dy*s) / width.coerceAtLeast(1f)).coerceIn(0f, 1f),
            cy = (cy + (dy*c - dx*s) / height.coerceAtLeast(1f)).coerceIn(0f, 1f),
        )
    }
}

/** Shared visual layer. Older projects omit video and retain still-image semantics. */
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
    val video: OverlayVideo? = null,
    val style: OverlayStyle = OverlayStyle(),
    val keys: List<MotionKey> = emptyList(),
) {
    val durationUs: Long
        get() = (endUs - startUs).coerceAtLeast(0L)

    fun videoTimeUs(timelineUs: Long): Long? {
        val source = video ?: return null
        if (timelineUs !in startUs until endUs) return null
        return (source.trimStartUs + timelineUs - startUs).takeIf { it in 0L until source.durationUs }
    }
}

/** Word-level timing token inside a lyric cue. */
@Serializable
data class LyricWord(
    val text: String,
    val startUs: Long,
    val endUs: Long,
)

/** Timed lyric or caption cue with optional word-level timings and English translation. */
@Serializable
data class LyricCue(
    val id: String,
    val text: String,
    val startUs: Long,
    val endUs: Long,
    val words: List<LyricWord> = emptyList(),
    val translatedText: String? = null,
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
    val keys: List<MotionKey> = emptyList(),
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
    val fadeInUs: Long = 0L,
    val fadeOutUs: Long = 0L,
) {
    val trimmedDurationUs: Long
        get() = (trimEndUs - trimStartUs).coerceAtLeast(0L)
    // Keep the two ramps independently draggable after shortening the visible clip.
    fun fadesFor(durationUs: Long): Pair<Long, Long> {
        val limit = durationUs.coerceAtLeast(0L) / 2
        return fadeInUs.coerceIn(0L, limit) to fadeOutUs.coerceIn(0L, limit)
    }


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
