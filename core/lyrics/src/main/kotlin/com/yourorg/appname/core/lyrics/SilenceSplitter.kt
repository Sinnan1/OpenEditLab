package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.LyricCue
import kotlin.math.log10
import kotlin.math.sqrt

/** Half-open sample range `[startSample, endSample)` inside a 16kHz mono float buffer. */
data class SpeechChunk(
    val startSample: Int,
    val endSample: Int,
) {
    val sampleCount: Int
        get() = (endSample - startSample).coerceAtLeast(0)
}

/**
 * Pure Kotlin RMS energy-based silence splitter and timestamp remapper.
 *
 * Skips long quiet gaps before running Whisper without bundling an extra VAD model,
 * falling back safely to the full audio buffer when clips are short, continuous, or quiet.
 */
object SilenceSplitter {
    private const val MIN_SPLIT_DURATION_SECONDS = 5
    private const val MAX_SPEECH_COVERAGE_RATIO = 0.85

    fun splitSpeechChunks(
        samples: FloatArray,
        sampleRate: Int = AudioResampler.TARGET_SAMPLE_RATE,
        windowMs: Int = 20,
        thresholdDb: Float = -40f,
        minSilenceMs: Int = 600,
        padMs: Int = 250,
    ): List<SpeechChunk> {
        if (samples.isEmpty() || sampleRate <= 0 || windowMs <= 0) {
            return emptyList()
        }

        val fullChunk = listOf(SpeechChunk(0, samples.size))
        val minSplitSamples = sampleRate * MIN_SPLIT_DURATION_SECONDS
        if (samples.size < minSplitSamples) {
            return fullChunk
        }

        val windowSize = ((sampleRate.toLong() * windowMs.toLong()) / 1_000L).toInt().coerceAtLeast(1)
        val minSilenceSamples = ((sampleRate.toLong() * minSilenceMs.toLong()) / 1_000L).toInt().coerceAtLeast(0)
        val padSamples = ((sampleRate.toLong() * padMs.toLong()) / 1_000L).toInt().coerceAtLeast(0)

        // Compute RMS dBFS per window and collect raw active speech spans
        val rawActiveSpans = mutableListOf<SpeechChunk>()
        var inSpeech = false
        var speechStart = 0
        var lastSpeechEnd = 0

        var pos = 0
        while (pos < samples.size) {
            val end = minOf(pos + windowSize, samples.size)
            val count = end - pos
            var sumSq = 0.0
            for (i in pos until end) {
                val s = samples[i].toDouble()
                sumSq += s * s
            }
            val rms = sqrt(sumSq / count.toDouble())
            val db = if (rms <= 1e-9) -180f else (20.0 * log10(rms)).toFloat()
            val isActive = db >= thresholdDb

            if (isActive) {
                if (!inSpeech) {
                    inSpeech = true
                    speechStart = pos
                }
                lastSpeechEnd = end
            } else if (inSpeech) {
                rawActiveSpans += SpeechChunk(speechStart, lastSpeechEnd)
                inSpeech = false
            }
            pos = end
        }
        if (inSpeech) {
            rawActiveSpans += SpeechChunk(speechStart, lastSpeechEnd)
        }

        // Guardrail: very quiet recording with no window above threshold -> full fallback
        if (rawActiveSpans.isEmpty()) {
            return fullChunk
        }

        // Merge spans separated by silence shorter than minSilenceMs
        val gapMerged = mutableListOf<SpeechChunk>()
        var current = rawActiveSpans.first()
        for (i in 1 until rawActiveSpans.size) {
            val next = rawActiveSpans[i]
            val gapSamples = next.startSample - current.endSample
            if (gapSamples < minSilenceSamples) {
                current = SpeechChunk(current.startSample, next.endSample)
            } else {
                gapMerged += current
                current = next
            }
        }
        gapMerged += current

        // Pad each span by padMs and merge any spans that overlap after padding
        val paddedAndMerged = mutableListOf<SpeechChunk>()
        for (span in gapMerged) {
            val paddedStart = (span.startSample - padSamples).coerceAtLeast(0)
            val paddedEnd = (span.endSample + padSamples).coerceAtMost(samples.size)
            if (paddedAndMerged.isEmpty()) {
                paddedAndMerged += SpeechChunk(paddedStart, paddedEnd)
            } else {
                val prev = paddedAndMerged.last()
                if (paddedStart <= prev.endSample) {
                    paddedAndMerged[paddedAndMerged.lastIndex] = SpeechChunk(
                        startSample = prev.startSample,
                        endSample = maxOf(prev.endSample, paddedEnd),
                    )
                } else {
                    paddedAndMerged += SpeechChunk(paddedStart, paddedEnd)
                }
            }
        }

        // Guardrail: continuous speech (>= 85% coverage) -> single full chunk
        val coveredSamples = paddedAndMerged.sumOf { it.sampleCount.toLong() }
        val coverageRatio = coveredSamples.toDouble() / samples.size.toDouble()
        if (coverageRatio >= MAX_SPEECH_COVERAGE_RATIO) {
            return fullChunk
        }

        return paddedAndMerged
    }

    /** Shifts every cue and nested word timestamp by [offsetUs] onto the original timeline. */
    fun shiftCuesByOffset(
        cues: List<LyricCue>,
        offsetUs: Long,
    ): List<LyricCue> {
        if (offsetUs == 0L || cues.isEmpty()) return cues
        return cues.map { cue ->
            cue.copy(
                startUs = (cue.startUs + offsetUs).coerceAtLeast(0L),
                endUs = (cue.endUs + offsetUs).coerceAtLeast(0L),
                words = cue.words.map { word ->
                    word.copy(
                        startUs = (word.startUs + offsetUs).coerceAtLeast(0L),
                        endUs = (word.endUs + offsetUs).coerceAtLeast(0L),
                    )
                },
            )
        }
    }
}
