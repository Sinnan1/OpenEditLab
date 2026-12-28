package com.yourorg.appname.core.lyrics.beats

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/** Controls how frequently beat dots are placed along an audio track. */
enum class BeatDensity(val label: String) {
    BEATS_1_MAJOR("Beats 1"),
    BEATS_2_ALL("Beats 2"),
}

/** Result returned by the pure-Kotlin offline [BeatDetector]. */
data class BeatDetectionResult(
    val beatTimestampsUs: List<Long>,
    val bpm: Float,
)

/**
 * Pure-Kotlin offline beat detector (zero Android/GPL dependencies).
 *
 * Pipeline:
 * 1. Hann-windowed STFT (`windowSize = 1024`, `hopSize = 256` -> `16ms` frames at `16 kHz`).
 * 2. Weighted spectral flux favoring kick/sub-bass (`40..220 Hz`, `2.0x`) and snare (`1.5..5 kHz`, `1.4x`),
 *    normalized with a local moving-average adaptive threshold.
 * 3. Autocorrelation tempo estimation across `70..180 BPM` with octave preference centered near `120 BPM`.
 * 4. Tempo-locked dynamic-programming beat tracking (Dan Ellis method) + `±32ms` local peak snap.
 * 5. Phase-aware density selection (`BEATS_2_ALL` vs every 2nd strongest downbeat for `BEATS_1_MAJOR`).
 */
object BeatDetector {
    const val DEFAULT_SAMPLE_RATE = 16_000
    const val WINDOW_SIZE = 1024
    const val HOP_SIZE = 256
    const val MIN_BPM = 70f
    const val MAX_BPM = 180f

    private const val PREFERRED_BPM = 120f
    private const val TEMPO_PREFERENCE_SIGMA = 0.65f
    private const val MIN_SILENCE_PEAK = 0.002f
    private const val LOCAL_MEAN_RADIUS_FRAMES = 12
    private const val SNAP_RADIUS_FRAMES = 2 // ±32ms at 16ms/frame
    private const val DP_PENALTY_WEIGHT = 6.0f
    private const val MIN_BEAT_DEDUPE_US = 80_000L

    fun detect(
        samples: FloatArray,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        density: BeatDensity = BeatDensity.BEATS_2_ALL,
        offsetUs: Long = 0L,
    ): BeatDetectionResult {
        if (sampleRate <= 0 || samples.size < sampleRate) {
            return BeatDetectionResult(emptyList(), 0f)
        }
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak < MIN_SILENCE_PEAK) {
            return BeatDetectionResult(emptyList(), 0f)
        }

        val onset = computeNormalizedOnsetEnvelope(samples, sampleRate)
        if (onset.size < 8) {
            return BeatDetectionResult(emptyList(), 0f)
        }

        val framesPerSec = sampleRate.toFloat() / HOP_SIZE.toFloat()
        val bpm = estimateTempoBpm(onset, framesPerSec)
        if (bpm <= 0f) {
            return BeatDetectionResult(emptyList(), 0f)
        }

        val periodFrames = (60f * framesPerSec) / bpm
        val trackedFrames = trackBeatsDp(onset, periodFrames)
        if (trackedFrames.isEmpty()) {
            return BeatDetectionResult(emptyList(), bpm)
        }

        val snappedFrames = snapToLocalPeaks(trackedFrames, onset, SNAP_RADIUS_FRAMES)
        val filteredFrames = when (density) {
            BeatDensity.BEATS_2_ALL -> snappedFrames
            BeatDensity.BEATS_1_MAJOR -> selectMajorDownbeats(snappedFrames, onset)
        }

        val timestamps = ArrayList<Long>(filteredFrames.size)
        val halfWindowSamples = (WINDOW_SIZE / 2).toLong()
        for (frame in filteredFrames) {
            // Align timestamp to the center of the Hann window rather than its left edge
            // (eliminates the systematic 32ms early shift at 16 kHz / 1024-sample window).
            val centerSample = frame.toLong() * HOP_SIZE.toLong() + halfWindowSamples
            val relUs = (centerSample * 1_000_000L) / sampleRate.toLong()
            val absUs = offsetUs + relUs
            if (timestamps.isEmpty() || absUs - timestamps.last() >= MIN_BEAT_DEDUPE_US) {
                timestamps.add(absUs)
            }
        }
        return BeatDetectionResult(beatTimestampsUs = timestamps, bpm = bpm)
    }

    internal fun computeNormalizedOnsetEnvelope(
        samples: FloatArray,
        sampleRate: Int,
    ): FloatArray {
        val frameCount = if (samples.size >= WINDOW_SIZE) {
            ((samples.size - WINDOW_SIZE) / HOP_SIZE) + 1
        } else {
            return FloatArray(0)
        }
        val window = FftRadix2.hannWindow(WINDOW_SIZE)
        val numBins = WINDOW_SIZE / 2 + 1
        val weights = buildFrequencyWeights(numBins, sampleRate)

        val real = FloatArray(WINDOW_SIZE)
        val imag = FloatArray(WINDOW_SIZE)
        val mag = FloatArray(numBins)
        val prevMag = FloatArray(numBins)
        val flux = FloatArray(frameCount)

        for (frame in 0 until frameCount) {
            val start = frame * HOP_SIZE
            for (i in 0 until WINDOW_SIZE) {
                real[i] = samples[start + i] * window[i]
                imag[i] = 0f
            }
            FftRadix2.fft(real, imag)
            FftRadix2.magnitudeHalfSpectrum(real, imag, mag)

            var frameFlux = 0f
            for (k in 1 until numBins) {
                val diff = mag[k] - prevMag[k]
                if (diff > 0f) {
                    frameFlux += diff * weights[k]
                }
                prevMag[k] = mag[k]
            }
            flux[frame] = frameFlux
        }

        // Subtract local moving-average adaptive threshold (handles quiet intros & loud choruses)
        val adapted = FloatArray(frameCount)
        var maxAdapted = 0f
        for (i in 0 until frameCount) {
            val lo = (i - LOCAL_MEAN_RADIUS_FRAMES).coerceAtLeast(0)
            val hi = (i + LOCAL_MEAN_RADIUS_FRAMES).coerceAtMost(frameCount - 1)
            var sum = 0f
            for (j in lo..hi) {
                sum += flux[j]
            }
            val mean = sum / (hi - lo + 1).toFloat()
            val value = max(0f, flux[i] - mean * 0.85f)
            adapted[i] = value
            if (value > maxAdapted) maxAdapted = value
        }

        if (maxAdapted <= 1e-6f) return FloatArray(frameCount)
        val invMax = 1f / maxAdapted
        for (i in 0 until frameCount) {
            adapted[i] *= invMax
        }
        return adapted
    }

    private fun buildFrequencyWeights(numBins: Int, sampleRate: Int): FloatArray {
        val weights = FloatArray(numBins)
        val binHz = sampleRate.toFloat() / WINDOW_SIZE.toFloat()
        for (k in 0 until numBins) {
            val hz = k * binHz
            weights[k] = when {
                hz in 40f..220f -> 2.0f     // Kick / sub-bass
                hz in 1500f..5000f -> 1.4f  // Snare / percussion crack
                else -> 0.6f
            }
        }
        return weights
    }

    internal fun estimateTempoBpm(
        onset: FloatArray,
        framesPerSec: Float,
    ): Float {
        val minLag = floor(60f * framesPerSec / MAX_BPM).toInt().coerceAtLeast(1)
        val maxLag = ceil(60f * framesPerSec / MIN_BPM).toInt()
            .coerceAtMost(onset.size / 2)
        if (minLag >= maxLag) return PREFERRED_BPM

        val scores = FloatArray(maxLag - minLag + 1)
        var bestIdx = 0
        var bestScore = Float.NEGATIVE_INFINITY

        for (lag in minLag..maxLag) {
            var ac = 0f
            val count = onset.size - lag
            for (i in 0 until count) {
                ac += onset[i] * onset[i + lag]
            }
            val avgAc = ac / count.toFloat()
            val bpm = (60f * framesPerSec) / lag.toFloat()
            val octaveDelta = ln(bpm / PREFERRED_BPM) / ln(2f)
            val weight = exp(-0.5 * (octaveDelta / TEMPO_PREFERENCE_SIGMA) * (octaveDelta / TEMPO_PREFERENCE_SIGMA)).toFloat()
            val score = avgAc * weight
            val idx = lag - minLag
            scores[idx] = score
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }

        if (bestScore <= 1e-6f) return 0f

        // Parabolic interpolation around peak lag for sub-frame BPM precision
        var refinedLag = (minLag + bestIdx).toFloat()
        if (bestIdx in 1 until (scores.size - 1)) {
            val y0 = scores[bestIdx - 1]
            val y1 = scores[bestIdx]
            val y2 = scores[bestIdx + 1]
            val denom = (y0 - 2f * y1 + y2)
            if (abs(denom) > 1e-7f) {
                val shift = (0.5f * (y0 - y2) / denom).coerceIn(-0.5f, 0.5f)
                refinedLag += shift
            }
        }

        return ((60f * framesPerSec) / refinedLag).coerceIn(MIN_BPM, MAX_BPM)
    }

    private fun trackBeatsDp(
        onset: FloatArray,
        periodFrames: Float,
    ): List<Int> {
        val n = onset.size
        val dp = FloatArray(n)
        val backPtr = IntArray(n) { -1 }

        val minStep = max(1, floor(periodFrames * 0.5f).toInt())
        val maxStep = max(minStep + 1, ceil(periodFrames * 2.0f).toInt())

        for (t in 0 until n) {
            var bestPrevScore = 0f
            var bestPrevIdx = -1

            val lo = (t - maxStep).coerceAtLeast(0)
            val hi = (t - minStep).coerceAtMost(t - 1)
            for (prev in lo..hi) {
                val dt = (t - prev).toFloat()
                val logErr = ln(dt / periodFrames)
                val penalty = DP_PENALTY_WEIGHT * logErr * logErr
                val candidate = dp[prev] - penalty
                if (bestPrevIdx == -1 || candidate > bestPrevScore) {
                    bestPrevScore = candidate
                    bestPrevIdx = prev
                }
            }

            dp[t] = onset[t] + if (bestPrevIdx >= 0 && bestPrevScore > 0f) bestPrevScore else 0f
            backPtr[t] = if (bestPrevIdx >= 0 && bestPrevScore > 0f) bestPrevIdx else -1
        }

        // Start backtrack at highest-scoring frame within the final 1.5 beat periods
        val tailStart = (n - ceil(periodFrames * 1.5f).toInt()).coerceAtLeast(0)
        var bestEnd = tailStart
        var bestEndScore = dp[tailStart]
        for (t in (tailStart + 1) until n) {
            if (dp[t] > bestEndScore) {
                bestEndScore = dp[t]
                bestEnd = t
            }
        }

        val reversed = ArrayList<Int>()
        var cursor = bestEnd
        while (cursor >= 0) {
            reversed.add(cursor)
            cursor = backPtr[cursor]
        }
        reversed.reverse()
        return reversed
    }

    private fun snapToLocalPeaks(
        frames: List<Int>,
        onset: FloatArray,
        radius: Int,
    ): List<Int> {
        val result = ArrayList<Int>(frames.size)
        for (frame in frames) {
            val lo = (frame - radius).coerceAtLeast(0)
            val hi = (frame + radius).coerceAtMost(onset.size - 1)
            var bestFrame = frame
            var bestVal = onset[frame]
            for (candidate in lo..hi) {
                if (onset[candidate] > bestVal) {
                    bestVal = onset[candidate]
                    bestFrame = candidate
                }
            }
            if (result.isEmpty() || bestFrame > result.last()) {
                result.add(bestFrame)
            }
        }
        return result
    }

    private fun selectMajorDownbeats(
        beats: List<Int>,
        onset: FloatArray,
    ): List<Int> {
        if (beats.size <= 2) return beats
        var evenEnergy = 0f
        var oddEnergy = 0f
        for (i in beats.indices) {
            val energy = onset.getOrElse(beats[i]) { 0f }
            if (i % 2 == 0) evenEnergy += energy else oddEnergy += energy
        }
        val phase = if (evenEnergy >= oddEnergy) 0 else 1
        return beats.filterIndexed { index, _ -> index % 2 == phase }
    }
}
