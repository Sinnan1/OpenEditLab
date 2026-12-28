package com.yourorg.appname.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceTierRecommenderTest {

    private val gb = 1024L * 1024L * 1024L

    @Test
    fun lowRamRecommendsTiny() {
        assertEquals(
            WhisperModelTier.TINY_Q5_1,
            DeviceTierRecommender.recommend(
                totalRamBytes = 3L * gb,
                fastCoreCount = 4,
                supportsV82 = true,
            ),
        )
    }

    @Test
    fun twoOrFewerFastCoresRecommendsTiny() {
        assertEquals(
            WhisperModelTier.TINY_Q5_1,
            DeviceTierRecommender.recommend(
                totalRamBytes = 8L * gb,
                fastCoreCount = 2,
                supportsV82 = true,
            ),
        )
    }

    @Test
    fun fourGbRamMidRangeRecommendsBase() {
        assertEquals(
            WhisperModelTier.BASE_Q5_1,
            DeviceTierRecommender.recommend(
                totalRamBytes = 4L * gb,
                fastCoreCount = 4,
                supportsV82 = true,
            ),
        )
    }

    @Test
    fun highRamWithoutV82RecommendsBase() {
        assertEquals(
            WhisperModelTier.BASE_Q5_1,
            DeviceTierRecommender.recommend(
                totalRamBytes = 8L * gb,
                fastCoreCount = 6,
                supportsV82 = false,
            ),
        )
    }

    @Test
    fun sixPlusGbRamWithV82RecommendsSmall() {
        assertEquals(
            WhisperModelTier.SMALL_Q5_1,
            DeviceTierRecommender.recommend(
                totalRamBytes = 6L * gb,
                fastCoreCount = 4,
                supportsV82 = true,
            ),
        )
        // Connected MT6769 profile: ~7.47 GiB RAM, 6 fast cores, v82 = true
        assertEquals(
            WhisperModelTier.SMALL_Q5_1,
            DeviceTierRecommender.recommend(
                totalRamBytes = 7_833_036L * 1024L,
                fastCoreCount = 6,
                supportsV82 = true,
            ),
        )
    }
}
