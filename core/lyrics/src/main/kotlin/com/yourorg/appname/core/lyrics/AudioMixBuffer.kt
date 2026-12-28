package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.Project
import kotlin.math.abs

/** Which audio layers feed offline Auto-Lyrics transcription. */
enum class AudioTranscriptionSource(val shortLabel: String) {
    TIMELINE_MIX("Mix"),
    MUSIC_TRACKS_ONLY("Music"),
    VIDEO_ONLY("Video"),
}

/** Use the edited video range when present. Audio-only drafts have no video duration. */
internal fun Project.transcriptionDurationUs(source: AudioTranscriptionSource): Long {
    val videoEnd = totalDurationUs
    if (source == AudioTranscriptionSource.MUSIC_TRACKS_ONLY) {
        check(audioClips.isNotEmpty()) { "Add an audio track or choose Video." }
        val overlapping = audioClips.filter { it.trimmedDurationUs > 0 && (videoEnd == 0L || it.timelineStartUs < videoEnd) }
        check(overlapping.isNotEmpty()) { "Move the audio track left so it starts before the video ends." }
        check(overlapping.any { it.volume > 0f }) { "The music track is muted. Raise its volume first." }
    }
    if (videoEnd > 0L) return videoEnd
    check(source != AudioTranscriptionSource.VIDEO_ONLY) { "No video audio. Choose Music instead." }
    return audioClips.maxOfOrNull { it.timelineEndUs } ?: 0L
}


/** Pre-decoded mono 16kHz float track positioned on the timeline for pure mixing tests. */
data class PreDecodedTrack(
    val samples: FloatArray,
    val startSample: Int = 0,
    val gain: Float = 1f,
)

/** Result of extracting and mixing timeline audio for Whisper inference. */
data class ExtractedAudioResult(
    val samples: FloatArray,
    val peakAmplitude: Float,
    val videoTrackSamples: Int,
    val audioTrackSamples: Int,
    val decodeDurationMs: Long = 0L,
)

/**
 * Pure Kotlin 16 kHz mono float mixing buffer that sums multiple timeline audio tracks
 * (video clip audio + layered [com.yourorg.appname.core.model.AudioClip]s) bounded strictly
 * to the project's timeline length, with hard clamping to `[-1f, 1f]`.
 */
class AudioMixBuffer(val totalSamples: Int) {

    private val buffer = FloatArray(totalSamples.coerceAtLeast(0))

    /**
     * Mixes [samples] into the buffer starting at [startSample] scaled by [gain].
     * Any portion extending past [totalSamples] is clipped cleanly.
     */
    fun mixIn(
        samples: FloatArray,
        startSample: Int = 0,
        gain: Float = 1f,
    ) {
        if (buffer.isEmpty() || samples.isEmpty() || gain <= MIN_AUDIBLE_GAIN) return
        val safeStart = startSample.coerceAtLeast(0)
        if (safeStart >= buffer.size) return

        val copyCount = minOf(samples.size, buffer.size - safeStart)
        for (i in 0 until copyCount) {
            buffer[safeStart + i] += samples[i] * gain
        }
    }

    /** Returns the final mixed mono buffer clamped to `[-1f, 1f]`. */
    fun buildClamped(): FloatArray {
        val out = FloatArray(buffer.size)
        for (i in buffer.indices) {
            out[i] = buffer[i].coerceIn(-1f, 1f)
        }
        return out
    }

    companion object {
        const val MIN_AUDIBLE_GAIN: Float = 0.001f
        const val NON_SILENT_SAMPLE_THRESHOLD: Float = 0.0005f
        const val MIN_AUDIBLE_PEAK_AMPLITUDE: Float = 0.002f

        fun fromDurationUs(totalDurationUs: Long): AudioMixBuffer =
            AudioMixBuffer(AudioResampler.expectedSamplesForDurationUs(totalDurationUs))

        fun computePeakAmplitude(samples: FloatArray): Float {
            var peak = 0f
            for (s in samples) {
                val a = abs(s)
                if (a > peak) peak = a
            }
            return peak
        }

        fun countNonSilentSamples(
            samples: FloatArray,
            threshold: Float = NON_SILENT_SAMPLE_THRESHOLD,
        ): Int {
            var count = 0
            for (s in samples) {
                if (abs(s) > threshold) count++
            }
            return count
        }

        /** Pure JVM helper mixing pre-decoded video and audio tracks respecting [source]. */
        fun mixTracks(
            totalDurationUs: Long,
            videoTracks: List<PreDecodedTrack>,
            audioTracks: List<PreDecodedTrack>,
            source: AudioTranscriptionSource,
            decodeDurationMs: Long = 0L,
        ): ExtractedAudioResult {
            val mix = fromDurationUs(totalDurationUs)
            var videoNonSilent = 0
            var audioNonSilent = 0

            if (source == AudioTranscriptionSource.TIMELINE_MIX || source == AudioTranscriptionSource.VIDEO_ONLY) {
                for (track in videoTracks) {
                    if (track.gain > MIN_AUDIBLE_GAIN) {
                        videoNonSilent += countNonSilentSamples(track.samples)
                        mix.mixIn(track.samples, track.startSample, track.gain)
                    }
                }
            }
            if (source == AudioTranscriptionSource.TIMELINE_MIX || source == AudioTranscriptionSource.MUSIC_TRACKS_ONLY) {
                for (track in audioTracks) {
                    if (track.gain > MIN_AUDIBLE_GAIN) {
                        audioNonSilent += countNonSilentSamples(track.samples)
                        mix.mixIn(track.samples, track.startSample, track.gain)
                    }
                }
            }

            val finalSamples = mix.buildClamped()
            return ExtractedAudioResult(
                samples = finalSamples,
                peakAmplitude = computePeakAmplitude(finalSamples),
                videoTrackSamples = videoNonSilent,
                audioTrackSamples = audioNonSilent,
                decodeDurationMs = decodeDurationMs,
            )
        }
    }
}
