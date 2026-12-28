package com.yourorg.appname.core.lyrics

import java.io.File

/**
 * Detects ARM64 SIMD features and big.LITTLE CPU core topology for safe,
 * optimal `whisper.cpp` library selection and thread count tuning.
 */
object CpuTopology {

    private const val LIB_BASELINE = "whisper_jni"
    private const val LIB_V82 = "whisper_jni_v82"
    private const val MIN_THREADS = 2
    private const val MAX_THREADS = 6

    /**
     * Parses `/proc/cpuinfo` text to check for ARMv8.2 DOTPROD + FP16 support.
     * Both `asimddp` and (`asimdhp` or `fphp`) are required before loading
     * `libwhisper_jni_v82.so` to avoid `SIGILL` on older ARMv8.0 devices.
     */
    fun supportsArmV82DotProdFp16(cpuInfoText: String): Boolean {
        val featuresLine = cpuInfoText
            .lineSequence()
            .firstOrNull { it.startsWith("Features", ignoreCase = true) }
            ?: return false
        val tokens = featuresLine
            .substringAfter(':', missingDelimiterValue = "")
            .trim()
            .split(Regex("\\s+"))
            .toSet()
        return "asimddp" in tokens && ("asimdhp" in tokens || "fphp" in tokens)
    }

    /**
     * Counts cores running at >= 80% of the peak frequency (benchmark-verified on
     * MT6769 where 6×1.8 GHz + 2×2.0 GHz ran 1.88× faster at 6 threads than 2 threads),
     * capped at 6 and leaving headroom for UI/playback threads.
     */
    fun countFastCoresFromMaxFreqs(maxFreqsKHz: List<Long>): Int {
        val valid = maxFreqsKHz.filter { it > 0L }
        if (valid.isEmpty()) return MIN_THREADS
        val maxFreq = valid.maxOrNull() ?: return MIN_THREADS
        val threshold = (maxFreq * 0.80).toLong()
        val fastCount = valid.count { it >= threshold }
        val reserveCores = if (valid.size >= 6) 2 else 1
        val maxAllowed = (valid.size - reserveCores).coerceAtLeast(MIN_THREADS)
        return fastCount.coerceIn(MIN_THREADS, minOf(MAX_THREADS, maxAllowed))
    }

    fun supportsV82OnDevice(): Boolean = runCatching {
        val text = File("/proc/cpuinfo").readText()
        supportsArmV82DotProdFp16(text)
    }.getOrDefault(false)

    fun recommendedLibraryName(): String =
        if (supportsV82OnDevice()) LIB_V82 else LIB_BASELINE

    fun recommendedThreadCount(
        availableProcessors: Int = Runtime.getRuntime().availableProcessors(),
    ): Int = runCatching {
        val cpuDir = File("/sys/devices/system/cpu")
        val freqFiles = cpuDir.listFiles { f ->
            f.isDirectory && f.name.matches(Regex("cpu\\d+"))
        }?.mapNotNull { dir ->
            val maxFreqFile = File(dir, "cpufreq/cpuinfo_max_freq")
            if (maxFreqFile.exists()) {
                runCatching { maxFreqFile.readText().trim().toLong() }.getOrNull()
            } else {
                null
            }
        }.orEmpty()
        if (freqFiles.isNotEmpty()) {
            countFastCoresFromMaxFreqs(freqFiles)
        } else {
            (availableProcessors / 2).coerceIn(MIN_THREADS, 4)
        }
    }.getOrElse {
        (availableProcessors / 2).coerceIn(MIN_THREADS, 4)
    }

    const val BASELINE_LIBRARY_NAME: String = LIB_BASELINE
    const val V82_LIBRARY_NAME: String = LIB_V82
}
