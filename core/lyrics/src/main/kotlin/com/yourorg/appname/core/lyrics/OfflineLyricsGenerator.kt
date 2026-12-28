package com.yourorg.appname.core.lyrics

import android.content.Context
import android.util.Log
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/** Progress callback emitted during offline auto-lyrics generation. */
sealed interface LyricsGenerationProgress {
    data class ExtractingAudio(val progress: Float) : LyricsGenerationProgress
    data object LoadingModel : LyricsGenerationProgress
    data class Transcribing(val progress: Float) : LyricsGenerationProgress
}

/** Final output of offline Auto-Lyrics generation with non-speech metadata. */
data class LyricsGenerationResult(
    val cues: List<LyricCue>,
    val hadRawNonSpeechOutput: Boolean,
    val peakAmplitude: Float,
    val videoTrackSamples: Int,
    val audioTrackSamples: Int,
)

/** Key identifying a loaded native `whisper_context`. */
data class WhisperContextKey(
    val modelPath: String,
    val useFlashAttn: Boolean,
    val dtwPreset: Int,
)

/** Testable abstraction over the native `whisper.cpp` JNI bridge. */
interface WhisperNativeBridge {
    val loadedVariant: String
    fun initContext(modelPath: String, useFlashAttn: Boolean, dtwPreset: Int): Long
    fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        numThreads: Int,
        musicMode: Boolean,
        callback: WhisperCallback,
    ): Array<RawWhisperSegment>
    fun cancel()
    fun resetCancel()
    fun freeContext(contextPtr: Long)
}

internal object RealWhisperNativeBridge : WhisperNativeBridge {
    override val loadedVariant: String
        get() = WhisperNative.loadedVariant

    override fun initContext(modelPath: String, useFlashAttn: Boolean, dtwPreset: Int): Long =
        WhisperNative.initContext(modelPath, useFlashAttn, dtwPreset)

    override fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        numThreads: Int,
        musicMode: Boolean,
        callback: WhisperCallback,
    ): Array<RawWhisperSegment> = WhisperNative.transcribe(
        contextPtr = contextPtr,
        samples = samples,
        language = language,
        numThreads = numThreads,
        musicMode = musicMode,
        callback = callback,
    )

    override fun cancel() = WhisperNative.cancel()
    override fun resetCancel() = WhisperNative.resetCancel()
    override fun freeContext(contextPtr: Long) = WhisperNative.freeContext(contextPtr)
}

/**
 * Orchestrates offline timeline audio extraction (0..20%), cached native model load (20%),
 * optional RMS silence splitting (disabled in `musicMode`), `whisper.cpp` inference (20..100%),
 * timestamp remapping, and live segment streaming.
 *
 * The native `whisper_context` pointer is cached behind [contextMutex] keyed by
 * [WhisperContextKey] so repeated runs (e.g. tweaking Song Part or language) skip the
 * 60–190 MB disk reload while [releaseCachedModel] frees native RAM safely.
 */
class OfflineLyricsGenerator(
    private val context: Context,
    val preferences: WhisperPreferences = SharedPrefsWhisperPreferences(context),
    val modelManager: WhisperModelManager = WhisperModelManager(context, preferences),
    private val audioExtractor: TimelineAudioExtractor = TimelineAudioExtractor(context),
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nativeBridge: WhisperNativeBridge = RealWhisperNativeBridge,
    private val activeModelProvider: (suspend () -> File?)? = null,
) {
    private val contextMutex = Mutex()
    private var cachedContextKey: WhisperContextKey? = null
    private var cachedContextPtr: Long = 0L

    val activeNativeVariant: String
        get() = nativeBridge.loadedVariant

    suspend fun generateLyrics(
        project: Project,
        languageCode: String = "auto",
        audioSource: AudioTranscriptionSource = AudioTranscriptionSource.TIMELINE_MIX,
        musicMode: Boolean = false,
        useDtwOverride: Boolean? = null,
        numThreadsOverride: Int? = null,
        modelFileOverride: File? = null,
        onProgress: (LyricsGenerationProgress) -> Unit = {},
        onPartialCues: (List<LyricCue>) -> Unit = {},
    ): List<LyricCue> = generateLyricsWithResult(
        project = project,
        languageCode = languageCode,
        audioSource = audioSource,
        musicMode = musicMode,
        useDtwOverride = useDtwOverride,
        numThreadsOverride = numThreadsOverride,
        modelFileOverride = modelFileOverride,
        onProgress = onProgress,
        onPartialCues = onPartialCues,
    ).cues

    suspend fun generateLyricsWithResult(
        project: Project,
        languageCode: String = "auto",
        audioSource: AudioTranscriptionSource = AudioTranscriptionSource.TIMELINE_MIX,
        musicMode: Boolean = false,
        useDtwOverride: Boolean? = null,
        numThreadsOverride: Int? = null,
        modelFileOverride: File? = null,
        onProgress: (LyricsGenerationProgress) -> Unit = {},
        onPartialCues: (List<LyricCue>) -> Unit = {},
    ): LyricsGenerationResult = withContext(inferenceDispatcher) {
        if (project.videoClips.isEmpty()) {
            error("Add at least one video clip before generating lyrics")
        }

        val modelFile = modelFileOverride ?: activeModelProvider?.invoke() ?: modelManager.getActiveModelFile()
            ?: error("Whisper model is not installed yet")

        // Stage 1: Extract & mix edited timeline audio directly to 16kHz mono float PCM
        onProgress(LyricsGenerationProgress.ExtractingAudio(0f))
        val extracted = audioExtractor.extractTimelineAudioResult(
            project = project,
            source = audioSource,
        ) { audioFraction ->
            onProgress(LyricsGenerationProgress.ExtractingAudio(audioFraction.coerceIn(0f, 1f)))
        }
        val samples = extracted.samples
        if (samples.isEmpty()) {
            error("Timeline audio is silent")
        }
        if (extracted.peakAmplitude < AudioMixBuffer.MIN_AUDIBLE_PEAK_AMPLITUDE) {
            Log.d(TAG, "Failing fast on silent timeline audio (peak=${extracted.peakAmplitude})")
            error("Timeline audio is silent")
        }

        coroutineContext.ensureActive()

        // Stage 2: Split silence gaps unless musicMode is enabled (continuous music energy)
        val chunks = if (preferences.skipSilenceGaps && !musicMode) {
            SilenceSplitter.splitSpeechChunks(samples)
        } else {
            listOf(SpeechChunk(0, samples.size))
        }
        if (chunks.isEmpty()) {
            return@withContext LyricsGenerationResult(
                cues = emptyList(),
                hadRawNonSpeechOutput = false,
                peakAmplitude = extracted.peakAmplitude,
                videoTrackSamples = extracted.videoTrackSamples,
                audioTrackSamples = extracted.audioTrackSamples,
            )
        }

        val useDtw = useDtwOverride ?: preferences.useAccurateDtw
        val dtwPreset = if (useDtw) {
            WhisperModelTier.dtwPresetForFileName(modelFile.name)
        } else {
            WhisperModelTier.DTW_PRESET_NONE
        }
        val useFlashAttn = (dtwPreset == WhisperModelTier.DTW_PRESET_NONE)
        val fastCores = CpuTopology.recommendedThreadCount()
        val numThreads = numThreadsOverride ?: preferences.threadMode.resolveThreads(fastCores)
        val requestedKey = WhisperContextKey(
            modelPath = modelFile.absolutePath,
            useFlashAttn = useFlashAttn,
            dtwPreset = dtwPreset,
        )

        // Stage 3 & 4 under contextMutex so cached native pointer is never freed mid-inference
        contextMutex.withLock {
            coroutineContext.ensureActive()
            onProgress(LyricsGenerationProgress.LoadingModel)
            nativeBridge.resetCancel()
            val contextPtr = getOrLoadContextLocked(requestedKey, modelFile.name)

            onProgress(LyricsGenerationProgress.Transcribing(0f))
            val totalChunkSamples = chunks.sumOf { it.sampleCount.toLong() }.coerceAtLeast(1L)
            var completedSamples = 0L
            val accumulatedCues = mutableListOf<LyricCue>()
            var sawRawSegment = false

            try {
                for (chunk in chunks) {
                    coroutineContext.ensureActive()
                    val chunkSamples = if (chunk.startSample == 0 && chunk.endSample == samples.size) {
                        samples
                    } else {
                        samples.copyOfRange(chunk.startSample, chunk.endSample)
                    }
                    val chunkOffsetUs = (chunk.startSample.toLong() * 1_000_000L) /
                        AudioResampler.TARGET_SAMPLE_RATE.toLong()
                    val chunkWeight = chunk.sampleCount.toLong()
                    val streamedChunkSegments = mutableListOf<RawWhisperSegment>()

                    val rawSegments = nativeBridge.transcribe(
                        contextPtr = contextPtr,
                        samples = chunkSamples,
                        language = languageCode,
                        numThreads = numThreads,
                        musicMode = musicMode,
                        callback = object : WhisperCallback {
                            override fun onProgress(progressPercent: Int) {
                                val chunkFrac = progressPercent.coerceIn(0, 100) / 100.0
                                val overall = ((completedSamples + chunkWeight * chunkFrac) / totalChunkSamples)
                                    .toFloat()
                                    .coerceIn(0f, 1f)
                                onProgress(LyricsGenerationProgress.Transcribing(overall))
                            }

                            override fun onSegment(segment: RawWhisperSegment) {
                                sawRawSegment = true
                                streamedChunkSegments += segment
                                val chunkCues = SilenceSplitter.shiftCuesByOffset(
                                    cues = WhisperWordGrouper.groupSegments(streamedChunkSegments.toList()),
                                    offsetUs = chunkOffsetUs,
                                )
                                val preview = reindexCues(accumulatedCues + chunkCues)
                                onPartialCues(preview)
                            }
                        },
                    )
                    coroutineContext.ensureActive()

                    if (rawSegments.isNotEmpty()) {
                        sawRawSegment = true
                    }
                    val finalizedChunkCues = SilenceSplitter.shiftCuesByOffset(
                        cues = WhisperWordGrouper.groupSegments(rawSegments.toList()),
                        offsetUs = chunkOffsetUs,
                    )
                    accumulatedCues += finalizedChunkCues
                    completedSamples += chunkWeight
                    onProgress(
                        LyricsGenerationProgress.Transcribing(
                            (completedSamples.toFloat() / totalChunkSamples.toFloat()).coerceIn(0f, 1f),
                        ),
                    )
                }
                val finalCues = reindexCues(accumulatedCues)
                LyricsGenerationResult(
                    cues = finalCues,
                    hadRawNonSpeechOutput = sawRawSegment && finalCues.isEmpty(),
                    peakAmplitude = extracted.peakAmplitude,
                    videoTrackSamples = extracted.videoTrackSamples,
                    audioTrackSamples = extracted.audioTrackSamples,
                )
            } catch (ce: CancellationException) {
                nativeBridge.cancel()
                throw ce
            }
        }
    }

    /**
     * Safely frees any cached native `whisper_context` after acquiring [contextMutex]
     * so it can never free memory mid-inference.
     */
    suspend fun releaseCachedModel() = withContext(inferenceDispatcher) {
        contextMutex.withLock {
            freeCachedContextLocked()
        }
    }

    /** Cancels active inference without waiting on [contextMutex]. */
    fun cancelActiveInference() {
        runCatching { nativeBridge.cancel() }
    }

    internal suspend fun getOrLoadContextForTest(key: WhisperContextKey): Long =
        contextMutex.withLock {
            getOrLoadContextLocked(key, File(key.modelPath).name)
        }

    internal fun hasCachedContextForTest(): Boolean = cachedContextPtr != 0L

    private fun getOrLoadContextLocked(key: WhisperContextKey, displayName: String): Long {
        if (cachedContextPtr != 0L && cachedContextKey == key) {
            Log.d(TAG, "Reusing cached whisper_context for $displayName")
            return cachedContextPtr
        }
        freeCachedContextLocked()
        val loaded = nativeBridge.initContext(
            modelPath = key.modelPath,
            useFlashAttn = key.useFlashAttn,
            dtwPreset = key.dtwPreset,
        )
        if (loaded == 0L) {
            error("Failed to initialize Whisper model ($displayName)")
        }
        cachedContextKey = key
        cachedContextPtr = loaded
        return loaded
    }

    private fun freeCachedContextLocked() {
        val ptr = cachedContextPtr
        cachedContextPtr = 0L
        cachedContextKey = null
        if (ptr != 0L) {
            nativeBridge.freeContext(ptr)
        }
    }

    private fun reindexCues(cues: List<LyricCue>): List<LyricCue> =
        cues.mapIndexed { index, cue -> cue.copy(id = "whisper-${index + 1}") }

    companion object {
        private const val TAG = "OfflineLyricsGenerator"
    }
}
