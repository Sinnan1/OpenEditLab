package com.yourorg.appname.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuTopologyTest {

    @Test
    fun detectsArmV82DotProdFp16Support() {
        val mt6769Info = """
            processor	: 0
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp
        """.trimIndent()
        assertTrue(CpuTopology.supportsArmV82DotProdFp16(mt6769Info))

        val oldArmV80Info = """
            processor	: 0
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32
        """.trimIndent()
        assertFalse(CpuTopology.supportsArmV82DotProdFp16(oldArmV80Info))

        val dotProdOnly = "Features : fp asimd asimddp"
        assertFalse(CpuTopology.supportsArmV82DotProdFp16(dotProdOnly))
    }

    @Test
    fun countsFastCoresAcrossCommonAndroidTopologies() {
        // Xiaomi MT6769 (6x 1.8 GHz + 2x 2.0 GHz): all 8 >= 80% peak, reserves 2 -> 6 threads
        val mt6769 = listOf(1800000L, 1800000L, 1800000L, 1800000L, 1800000L, 1800000L, 2000000L, 2000000L)
        assertEquals(6, CpuTopology.countFastCoresFromMaxFreqs(mt6769))

        // Snapdragon 8 Gen 2 (3x 2.0 GHz + 4x 2.8 GHz + 1x 3.2 GHz): 5 cores >= 2.56 GHz -> 5 threads
        val sd8g2 = listOf(2000000L, 2000000L, 2000000L, 2800000L, 2800000L, 2800000L, 2800000L, 3200000L)
        assertEquals(5, CpuTopology.countFastCoresFromMaxFreqs(sd8g2))

        // Uniform 8x 2.0 GHz: reserves 2 cores -> 6 threads (capped at MAX_THREADS)
        val uniform = List(8) { 2000000L }
        assertEquals(6, CpuTopology.countFastCoresFromMaxFreqs(uniform))

        // Quad-core with 1x 2.2 GHz + 3x 1.2 GHz: 1 core >= 1.76 GHz, clamped to MIN_THREADS = 2
        val quad = listOf(1200000L, 1200000L, 1200000L, 2200000L)
        assertEquals(2, CpuTopology.countFastCoresFromMaxFreqs(quad))
    }
}
