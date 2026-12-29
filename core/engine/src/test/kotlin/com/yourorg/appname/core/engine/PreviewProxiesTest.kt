package com.yourorg.appname.core.engine

import com.yourorg.appname.core.model.VideoClip
import org.junit.Assert.*
import org.junit.Test

class PreviewProxiesTest {
    @Test fun proportionalEvenDimensions() {
        assertEquals(640 to 360, proxySize(1024, 576))
        assertEquals(540 to 960, proxySize(1080, 1920))
        assertNull(proxySize(320, 240))
        assertNull(proxySize(0, 0))
    }

    @Test fun rejectsDriftLostAudioAndWrongOrientation() {
        val clip = VideoClip("c", "content://test", 30_000_000, width = 1920, height = 1080, rotationDegrees = 90)
        val valid = VideoClipMetadata(30_000_000, 540, 960, 0, true)
        assertTrue(proxyMatches(clip, valid))
        assertFalse(proxyMatches(clip, valid.copy(durationUs = 29_900_000)))
        assertFalse(proxyMatches(clip, valid.copy(hasAudio = false)))
        assertFalse(proxyMatches(clip, valid.copy(rotationDegrees = 90)))
    }
}
