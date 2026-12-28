package com.yourorg.appname.core.lyrics.beats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class BeatDetectorTest {

    /** Synthesizes a 16 kHz mono 10-second click/kick track at 120 BPM (500ms period). */
    private fun synthesizeClickTrack120Bpm(
        durationSec: Int = 10,
        sampleRate: Int = BeatDetector.DEFAULT_SAMPLE_RATE,
    ): FloatArray {
        val totalSamples = durationSec * sampleRate
        val samples = FloatArray(totalSamples)
        val beatIntervalSamples = sampleRate / 2 // 500ms = 120 BPM

        var beatIdx = 0
        var start = 0
        while (start < totalSamples) {
            val isDownbeat = beatIdx % 2 == 0
            val amp = if (isDownbeat) 0.95f else 0.72f
            val clickLen = minOf(sampleRate / 10, totalSamples - start) // 100ms kick+click transient
            for (i in 0 until clickLen) {
                val t = i.toDouble() / sampleRate.toDouble()
                val env = exp(-t * 38.0)
                val kick = sin(2.0 * PI * 90.0 * t)
                val click = 0.45 * sin(2.0 * PI * 2400.0 * t) * exp(-t * 140.0)
                samples[start + i] = ((kick + click) * env * amp).toFloat().coerceIn(-1f, 1f)
            }
            beatIdx++
            start += beatIntervalSamples
        }
        return samples
    }

    @Test
    fun detects120BpmClickTrackWithinToleranceAndHalfDensityForBeats1() {
        val samples = synthesizeClickTrack120Bpm(durationSec = 10)

        val beats2 = BeatDetector.detect(
            samples = samples,
            sampleRate = BeatDetector.DEFAULT_SAMPLE_RATE,
            density = BeatDensity.BEATS_2_ALL,
            offsetUs = 1_000_000L, // verify source-relative offset applied
        )
        assertTrue(
            "Expected BPM in 116..124, got ${beats2.bpm}",
            beats2.bpm in 116f..124f,
        )
        assertTrue(
            "Expected ~18..21 beats in 10s at 120 BPM, got ${beats2.beatTimestampsUs.size}",
            beats2.beatTimestampsUs.size in 17..21,
        )

        // Check alignment error against nearest 500ms grid point (shifted by 1_000_000L offsetUs)
        var maxErrMs = 0.0
        var sumErrMs = 0.0
        for (tsUs in beats2.beatTimestampsUs) {
            val relMs = (tsUs - 1_000_000L) / 1000.0
            val nearestGridMs = Math.round(relMs / 500.0) * 500.0
            val errMs = abs(relMs - nearestGridMs)
            maxErrMs = maxOf(maxErrMs, errMs)
            sumErrMs += errMs
        }
        val meanErrMs = sumErrMs / beats2.beatTimestampsUs.size
        println("BeatDetector 120BPM metric: bpm=${beats2.bpm}, beats2=${beats2.beatTimestampsUs.size}, maxErrMs=$maxErrMs, meanErrMs=$meanErrMs")
        assertTrue(
            "Expected beats aligned within ±35ms of 500ms grid, maxErrMs=$maxErrMs",
            maxErrMs <= 35.0,
        )

        val beats1 = BeatDetector.detect(
            samples = samples,
            sampleRate = BeatDetector.DEFAULT_SAMPLE_RATE,
            density = BeatDensity.BEATS_1_MAJOR,
            offsetUs = 1_000_000L,
        )
        println("BeatDetector 120BPM beats1=${beats1.beatTimestampsUs.size}")
        val ratio = beats1.beatTimestampsUs.size.toFloat() / beats2.beatTimestampsUs.size.toFloat()
        assertTrue(
            "Expected BEATS_1_MAJOR roughly half of BEATS_2_ALL (ratio=$ratio)",
            ratio in 0.40f..0.60f,
        )
    }

    @Test
    fun silentAndTooShortBuffersReturnEmptySafely() {
        val silence = FloatArray(BeatDetector.DEFAULT_SAMPLE_RATE * 4)
        val silentResult = BeatDetector.detect(silence)
        assertTrue(silentResult.beatTimestampsUs.isEmpty())
        assertEquals(0f, silentResult.bpm)

        val shortBuffer = FloatArray(BeatDetector.DEFAULT_SAMPLE_RATE / 2) { 0.5f }
        val shortResult = BeatDetector.detect(shortBuffer)
        assertTrue(shortResult.beatTimestampsUs.isEmpty())
        assertEquals(0f, shortResult.bpm)
    }
}
