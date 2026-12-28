package com.yourorg.appname.core.lyrics

import android.content.ContextWrapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineLyricsContextCacheTest {

    private class FakeWhisperNativeBridge : WhisperNativeBridge {
        override val loadedVariant: String = "fake"
        private var nextPtr = 100L
        val initializedKeys = mutableListOf<WhisperContextKey>()
        val freedPtrs = mutableListOf<Long>()

        override fun initContext(modelPath: String, useFlashAttn: Boolean, dtwPreset: Int): Long {
            val ptr = nextPtr++
            initializedKeys += WhisperContextKey(modelPath, useFlashAttn, dtwPreset)
            return ptr
        }

        override fun transcribe(
            contextPtr: Long,
            samples: FloatArray,
            language: String,
            numThreads: Int,
            musicMode: Boolean,
            translateToEnglish: Boolean,
            callback: WhisperCallback,
        ): Array<RawWhisperSegment> = emptyArray()

        override fun cancel() = Unit
        override fun resetCancel() = Unit
        override fun freeContext(contextPtr: Long) {
            freedPtrs += contextPtr
        }
    }

    private class FakePreferences : WhisperPreferences {
        override var activeModelFileName: String? = null
        override var threadMode: TranscriptionThreadMode = TranscriptionThreadMode.AUTO
        override var skipSilenceGaps: Boolean = true
        override var useAccurateDtw: Boolean = false
    }

    @Test
    fun reusesContextOnMatchingKeyFreesOnKeyChangeAndOnRelease() = runTest {
        val bridge = FakeWhisperNativeBridge()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mockContext = ContextWrapper(null)
        val prefs = FakePreferences()
        val generator = OfflineLyricsGenerator(
            context = mockContext,
            preferences = prefs,
            modelManager = WhisperModelManager(mockContext, prefs),
            audioExtractor = TimelineAudioExtractor(mockContext, dispatcher),
            inferenceDispatcher = dispatcher,
            nativeBridge = bridge,
        )

        val keySmall = WhisperContextKey("/models/ggml-small-q5_1.bin", useFlashAttn = true, dtwPreset = 0)
        val keyDtw = WhisperContextKey("/models/ggml-small-q5_1.bin", useFlashAttn = false, dtwPreset = 3)

        // First call loads 100L
        val ptr1 = generator.getOrLoadContextForTest(keySmall)
        assertEquals(100L, ptr1)
        assertEquals(1, bridge.initializedKeys.size)
        assertTrue(bridge.freedPtrs.isEmpty())
        assertTrue(generator.hasCachedContextForTest())

        // Second call with matching key reuses 100L with zero reloads
        val ptr2 = generator.getOrLoadContextForTest(keySmall)
        assertEquals(100L, ptr2)
        assertEquals(1, bridge.initializedKeys.size)
        assertTrue(bridge.freedPtrs.isEmpty())

        // Key change frees old 100L and loads 101L
        val ptr3 = generator.getOrLoadContextForTest(keyDtw)
        assertEquals(101L, ptr3)
        assertEquals(2, bridge.initializedKeys.size)
        assertEquals(listOf(100L), bridge.freedPtrs)

        // Explicit release frees 101L safely
        generator.releaseCachedModel()
        assertEquals(listOf(100L, 101L), bridge.freedPtrs)
        assertFalse(generator.hasCachedContextForTest())
    }
}
