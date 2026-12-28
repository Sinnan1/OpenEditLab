package com.yourorg.appname.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AudioResamplerTest {

    @Test
    fun downmixesAndResamples48kStereoTo16kMono() {
        val sampleRate = 48_000
        val channels = 2
        val frames = sampleRate // 1 full second
        val pcm16 = ShortArray(frames * channels)

        // Left = +16384 (~0.5), Right = +16384 (~0.5) => mono = ~0.5
        for (i in 0 until frames) {
            pcm16[i * 2] = 16_384
            pcm16[i * 2 + 1] = 16_384
        }

        val out = AudioResampler.mixToMonoAndResample16k(pcm16, sampleRate, channels)

        assertEquals(16_000, out.size)
        for (sample in out) {
            assertEquals(0.5f, sample, 0.002f)
        }
    }

    @Test
    fun handlesOppositeChannelsCancellingAndEmptyInput() {
        val pcm16 = shortArrayOf(10_000, -10_000, 20_000, -20_000)
        val mono = AudioResampler.mixToMonoAndResample16k(pcm16, 16_000, 2)
        assertEquals(2, mono.size)
        assertTrue(abs(mono[0]) < 0.001f)
        assertTrue(abs(mono[1]) < 0.001f)

        assertEquals(0, AudioResampler.mixToMonoAndResample16k(ShortArray(0), 16_000, 1).size)
        assertEquals(0, AudioResampler.mixToMonoAndResample16k(shortArrayOf(1), 0, 1).size)
    }
}
