package com.yourorg.appname.core.lyrics

/** Built-in quantized multilingual Whisper model tiers. */
enum class WhisperModelTier(
    val fileName: String,
    val displayName: String,
    val shortLabel: String,
    val approxSizeMb: Int,
    val url: String,
    val dtwPresetCode: Int,
    val qualityRank: Int,
) {
    TINY_Q5_1(
        fileName = "ggml-tiny-q5_1.bin",
        displayName = "Tiny (Fastest)",
        shortLabel = "Tiny",
        approxSizeMb = 32,
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        dtwPresetCode = 1,
        qualityRank = 1,
    ),
    BASE_Q5_1(
        fileName = "ggml-base-q5_1.bin",
        displayName = "Base (Balanced)",
        shortLabel = "Base",
        approxSizeMb = 60,
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        dtwPresetCode = 2,
        qualityRank = 2,
    ),
    SMALL_Q5_1(
        fileName = "ggml-small-q5_1.bin",
        displayName = "Small (Best Multilingual)",
        shortLabel = "Small",
        approxSizeMb = 190,
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin",
        dtwPresetCode = 3,
        qualityRank = 3,
    );

    companion object {
        const val DTW_PRESET_NONE = 0
        const val DTW_PRESET_TINY = 1
        const val DTW_PRESET_BASE = 2
        const val DTW_PRESET_SMALL = 3

        fun fromFileName(fileName: String): WhisperModelTier? {
            val lower = fileName.lowercase()
            return entries.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
                ?: when {
                    "tiny" in lower -> TINY_Q5_1
                    "base" in lower -> BASE_Q5_1
                    "small" in lower -> SMALL_Q5_1
                    else -> null
                }
        }

        fun dtwPresetForFileName(fileName: String): Int =
            fromFileName(fileName)?.dtwPresetCode ?: DTW_PRESET_SMALL
    }
}

/** User-selectable threading preset for on-device Whisper inference. */
enum class TranscriptionThreadMode(val label: String) {
    AUTO("Auto"),
    COOL("Cool (2 threads)"),
    FAST("Fast");

    fun resolveThreads(fastCoreCount: Int): Int = when (this) {
        AUTO -> fastCoreCount.coerceIn(2, 6)
        COOL -> 2
        FAST -> fastCoreCount.coerceIn(2, 6)
    }
}

/** Descriptor for an installed `.bin` model inside `filesDir/models/`. */
data class InstalledWhisperModel(
    val fileName: String,
    val displayName: String,
    val sizeBytes: Long,
    val tier: WhisperModelTier?,
    val isActive: Boolean,
)
