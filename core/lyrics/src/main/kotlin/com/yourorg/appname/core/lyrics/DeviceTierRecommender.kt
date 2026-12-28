package com.yourorg.appname.core.lyrics

/**
 * Pure Kotlin device-tier recommender choosing the best default Whisper model
 * based on total RAM, fast CPU core count, and ARMv8.2 DOTPROD+FP16 support.
 */
object DeviceTierRecommender {
    const val FOUR_GB_BYTES: Long = 4L * 1024L * 1024L * 1024L
    const val SIX_GB_BYTES: Long = 6L * 1024L * 1024L * 1024L

    fun recommend(
        totalRamBytes: Long,
        fastCoreCount: Int,
        supportsV82: Boolean,
    ): WhisperModelTier = when {
        totalRamBytes < FOUR_GB_BYTES || fastCoreCount <= 2 -> WhisperModelTier.TINY_Q5_1
        totalRamBytes < SIX_GB_BYTES || !supportsV82 -> WhisperModelTier.BASE_Q5_1
        else -> WhisperModelTier.SMALL_Q5_1
    }
}
