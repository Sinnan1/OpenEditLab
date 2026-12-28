package com.yourorg.appname.core.lyrics

/** Callback invoked natively from `whisper.cpp` with progress `0..100`. */
fun interface WhisperProgressCallback {
    fun onProgress(progressPercent: Int)
}

/**
 * Low-level JNI bridge to statically linked `libwhisper_jni.so` (`whisper.cpp` v1.9.6).
 */
internal object WhisperNative {
    init {
        System.loadLibrary("whisper_jni")
    }

    external fun initContext(modelPath: String, enableDtwSmall: Boolean): Long

    external fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        numThreads: Int,
        callback: WhisperProgressCallback,
    ): Array<RawWhisperSegment>

    external fun cancel()

    external fun resetCancel()

    external fun freeContext(contextPtr: Long)
}
