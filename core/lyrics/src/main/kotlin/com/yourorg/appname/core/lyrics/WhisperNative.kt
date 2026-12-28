package com.yourorg.appname.core.lyrics

/** Callback invoked natively from `whisper.cpp` for progress and live segment streaming. */
interface WhisperCallback {
    fun onProgress(progressPercent: Int)
    fun onSegment(segment: RawWhisperSegment)
}

/**
 * Low-level JNI bridge to statically linked `whisper.cpp` (`v1.9.6`).
 *
 * Loads `libwhisper_jni_v82.so` (`-march=armv8.2-a+dotprod+fp16`) at runtime on
 * capable ARMv8.2+ devices and safely falls back to baseline `libwhisper_jni.so`.
 */
internal object WhisperNative {
    @Volatile
    var loadedVariant: String = "unloaded"
        private set

    init {
        val preferred = CpuTopology.recommendedLibraryName()
        loadedVariant = if (preferred == CpuTopology.V82_LIBRARY_NAME) {
            try {
                System.loadLibrary(CpuTopology.V82_LIBRARY_NAME)
                CpuTopology.V82_LIBRARY_NAME
            } catch (_: UnsatisfiedLinkError) {
                System.loadLibrary(CpuTopology.BASELINE_LIBRARY_NAME)
                CpuTopology.BASELINE_LIBRARY_NAME
            }
        } else {
            System.loadLibrary(CpuTopology.BASELINE_LIBRARY_NAME)
            CpuTopology.BASELINE_LIBRARY_NAME
        }
    }

    external fun initContext(
        modelPath: String,
        useFlashAttn: Boolean,
        dtwPreset: Int,
    ): Long

    external fun isMultilingual(contextPtr: Long): Boolean

    external fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        numThreads: Int,
        musicMode: Boolean,
        translateToEnglish: Boolean,
        callback: WhisperCallback,
    ): Array<RawWhisperSegment>

    external fun cancel()

    external fun resetCancel()

    external fun freeContext(contextPtr: Long)
}
