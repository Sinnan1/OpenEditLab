package com.yourorg.appname.core.lyrics

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure Kotlin PCM audio downmixing and linear resampling utilities for Whisper (16kHz mono float).
 */
object AudioResampler {
    const val TARGET_SAMPLE_RATE = 16_000

    /**
     * Converts interleaved signed 16-bit PCM into normalized `-1f..1f` mono float samples
     * linearly resampled to [TARGET_SAMPLE_RATE] Hz.
     */
    fun mixToMonoAndResample16k(
        pcm16: ShortArray,
        sampleRate: Int,
        channelCount: Int,
    ): FloatArray {
        if (pcm16.isEmpty() || sampleRate <= 0 || channelCount <= 0) {
            return FloatArray(0)
        }
        val frameCount = pcm16.size / channelCount
        if (frameCount <= 0) return FloatArray(0)

        val mono = FloatArray(frameCount)
        val invScale = 1f / (32768f * channelCount.toFloat())
        for (frame in 0 until frameCount) {
            var sum = 0
            val baseIndex = frame * channelCount
            for (ch in 0 until channelCount) {
                sum += pcm16[baseIndex + ch].toInt()
            }
            mono[frame] = (sum.toFloat() * invScale).coerceIn(-1f, 1f)
        }

        if (sampleRate == TARGET_SAMPLE_RATE) {
            return mono
        }

        val outLength = ((frameCount.toLong() * TARGET_SAMPLE_RATE.toLong()) / sampleRate.toLong())
            .toInt()
            .coerceAtLeast(1)
        val ratio = sampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val output = FloatArray(outLength)

        for (i in 0 until outLength) {
            val srcPos = i * ratio
            val idx0 = floor(srcPos).toInt().coerceIn(0, frameCount - 1)
            val idx1 = (idx0 + 1).coerceIn(0, frameCount - 1)
            val frac = (srcPos - idx0).toFloat()
            output[i] = mono[idx0] + (mono[idx1] - mono[idx0]) * frac
        }
        return output
    }

    fun expectedSamplesForDurationUs(durationUs: Long): Int =
        ((durationUs.coerceAtLeast(0L).toDouble() / 1_000_000.0) * TARGET_SAMPLE_RATE).roundToInt()
}
