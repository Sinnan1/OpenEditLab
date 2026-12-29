package com.yourorg.appname.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackWaitTest {
    @Test fun onlyPendingPlayIsCancellable() {
        assertEquals(true, awaitingPlayback(true, false, false, false))
        assertEquals(false, awaitingPlayback(false, false, false, false))
        assertEquals(false, awaitingPlayback(true, true, false, false))
        assertEquals(false, awaitingPlayback(true, false, true, false))
        assertEquals(false, awaitingPlayback(true, false, false, true))
    }
}
