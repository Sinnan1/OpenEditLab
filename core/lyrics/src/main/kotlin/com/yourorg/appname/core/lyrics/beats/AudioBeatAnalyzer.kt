package com.yourorg.appname.core.lyrics.beats

import android.content.Context
import android.util.Log
import com.yourorg.appname.core.lyrics.TimelineAudioExtractor
import com.yourorg.appname.core.model.AudioClip
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android orchestrator that decodes an [AudioClip]'s active playable window
 * (via the shared [TimelineAudioExtractor.extractSingleAudioClipWindow] helper)
 * and runs the pure-Kotlin [BeatDetector] on `Dispatchers.Default`.
 *
 * Returns **source-relative** beat timestamps (`trimStartUs + relativeBeatUs`)
 * so slipping the song shifts the yellow timeline dots automatically.
 */
class AudioBeatAnalyzer(
    context: Context,
    private val audioExtractor: TimelineAudioExtractor = TimelineAudioExtractor(context),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun analyzeAudioClip(
        clip: AudioClip,
        maxTimelineDurationUs: Long,
        density: BeatDensity = BeatDensity.BEATS_2_ALL,
    ): BeatDetectionResult = withContext(computeDispatcher) {
        val remainingUs = if (maxTimelineDurationUs > 0L) {
            (maxTimelineDurationUs - clip.timelineStartUs).coerceAtLeast(0L)
        } else {
            clip.trimmedDurationUs
        }
        val windowDurationUs = minOf(clip.trimmedDurationUs, remainingUs, MAX_ANALYZE_DURATION_US)
        if (windowDurationUs <= 0L) {
            return@withContext BeatDetectionResult(emptyList(), 0f)
        }

        val extracted = audioExtractor.extractSingleAudioClipWindow(
            uriString = clip.sourceUri,
            trimStartUs = clip.trimStartUs,
            durationUs = windowDurationUs,
        )
        if (extracted.samples.isEmpty()) {
            return@withContext BeatDetectionResult(emptyList(), 0f)
        }

        val startNs = System.nanoTime()
        val result = BeatDetector.detect(
            samples = extracted.samples,
            density = density,
            offsetUs = clip.trimStartUs,
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        Log.d(
            TAG,
            "Detected ${result.beatTimestampsUs.size} beats (${result.bpm} BPM, $density) in ${elapsedMs}ms " +
                "for ${clip.displayName} [${clip.trimStartUs}..${clip.trimStartUs + windowDurationUs}]",
        )
        result
    }

    companion object {
        private const val TAG = "AudioBeatAnalyzer"
        const val MAX_ANALYZE_DURATION_US = 120_000_000L // 120s cap for snappy mobile analysis
    }
}
