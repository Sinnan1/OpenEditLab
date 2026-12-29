package com.yourorg.appname.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubFrameTest {
    @Test fun preservesCutsAndAvoidsExclusiveEnd() {
        assertEquals(0L, scrubFrameUs(-42, 0))
        assertEquals(3_000_000L, scrubFrameUs(3_000_000, 6_000_000))
        assertEquals(5999L, scrubFrameUs(6_000_000, 6_000_000) / 1000)
        assertEquals(5999L, scrubFrameUs(7_000_000, 6_000_000) / 1000)
    }
    @Test fun pendingFrameIsNotRestartedButSnappedAndEndedFramesSeek() {
        assertEquals(false, needsSettledSeek(8_274_999, 8274, false))
        assertEquals(true, needsSettledSeek(8_300_000, 8274, false))
        assertEquals(true, needsSettledSeek(8_274_000, 8274, true))
    }
}
