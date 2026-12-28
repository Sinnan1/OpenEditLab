package com.yourorg.appname.core.lyrics.beats

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin iterative in-place radix-2 Cooley-Tukey FFT with Hann window helper.
 * Zero external or Android dependencies.
 */
object FftRadix2 {

    /** Builds a symmetric-free periodic Hann window of length [size]. */
    fun hannWindow(size: Int): FloatArray {
        val window = FloatArray(size.coerceAtLeast(0))
        if (size <= 1) {
            if (size == 1) window[0] = 1f
            return window
        }
        val denom = (size - 1).toDouble()
        for (i in 0 until size) {
            window[i] = (0.5 * (1.0 - cos(2.0 * PI * i / denom))).toFloat()
        }
        return window
    }

    /**
     * Computes the in-place complex forward FFT of ([real], [imag]).
     * Both arrays must have identical power-of-two length `>= 2`.
     */
    fun fft(real: FloatArray, imag: FloatArray) {
        val n = real.size
        require(n == imag.size) { "real and imag arrays must have the same length" }
        require(n >= 2 && (n and (n - 1)) == 0) { "FFT length must be a power of two >= 2, got $n" }

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        // Iterative butterfly stages
        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val angleStep = -2.0 * PI / len
            val wStepRe = cos(angleStep).toFloat()
            val wStepIm = sin(angleStep).toFloat()

            var start = 0
            while (start < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until halfLen) {
                    val evenIdx = start + k
                    val oddIdx = evenIdx + halfLen
                    val oddRe = real[oddIdx]
                    val oddIm = imag[oddIdx]

                    val tRe = wRe * oddRe - wIm * oddIm
                    val tIm = wRe * oddIm + wIm * oddRe

                    val eRe = real[evenIdx]
                    val eIm = imag[evenIdx]
                    real[evenIdx] = eRe + tRe
                    imag[evenIdx] = eIm + tIm
                    real[oddIdx] = eRe - tRe
                    imag[oddIdx] = eIm - tIm

                    val nextWRe = wRe * wStepRe - wIm * wStepIm
                    wIm = wRe * wStepIm + wIm * wStepRe
                    wRe = nextWRe
                }
                start += len
            }
            len = len shl 1
        }
    }

    /** Writes magnitudes for bins `0..n/2` into [outMag]. */
    fun magnitudeHalfSpectrum(
        real: FloatArray,
        imag: FloatArray,
        outMag: FloatArray,
    ) {
        val bins = minOf(outMag.size, real.size / 2 + 1)
        for (k in 0 until bins) {
            val re = real[k]
            val im = imag[k]
            outMag[k] = sqrt(re * re + im * im)
        }
    }
}
