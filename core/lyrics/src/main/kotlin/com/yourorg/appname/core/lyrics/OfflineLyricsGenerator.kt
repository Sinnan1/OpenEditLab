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

/** Generation mode for offline Whisper captioning & 99-language → English translation. */
enum class LyricGenerationMode(val shortLabel: String) {
    TRANSCRIBE_ORIGINAL("Original"),
    TRANSLATE_TO_ENGLISH("To English"),
    BILINGUAL_ORIGINAL_AND_ENGLISH("Bilingual"),
}

/** Progress callback emitted during offline auto-lyrics generation. */
sealed interface LyricsGenerationProgress {
    data class ExtractingAudio(val progress: Float) : LyricsGenerationProgress
    data object LoadingModel : LyricsGenerationProgress
    data class Transcribing(val progress: Float) : LyricsGenerationProgress
    data class Translating(val progress: Float) : LyricsGenerationProgress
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
    fun isMultilingual(contextPtr: Long): Boolean = true
    fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        numThreads: Int,
        musicMode: Boolean,
        translateToEnglish: Boolean = false,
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

    override fun isMultilingual(contextPtr: Long): Boolean =
        WhisperNative.isMultilingual(contextPtr)

    override fun transcribe(
        contextPtr: Long,
        samples: FloatArray,
        language: String,
        numThreads: Int,
        musicMode: Boolean,
        translateToEnglish: Boolean,
        callback: WhisperCallback,
    ): Array<RawWhisperSegment> = WhisperNative.transcribe(
        contextPtr = contextPtr,
        samples = samples,
        language = language,
        numThreads = numThreads,
        musicMode = musicMode,
        translateToEnglish = translateToEnglish,
        callback = callback,
    )

    override fun cancel() = WhisperNative.cancel()
    override fun resetCancel() = WhisperNative.resetCancel()
    override fun freeContext(contextPtr: Long) = WhisperNative.freeContext(contextPtr)
}

/**
 * Orchestrates offline timeline audio extraction (0..20%), cached native model load (20%),
 * optional RMS silence splitting (disabled in `musicMode`), single- or dual-pass `whisper.cpp`
 * transcription/translation (20..100%), timestamp alignment, and live segment streaming.
 *
 * The native `whisper_context` pointer is cached behind [contextMutex] keyed by
 * [WhisperContextKey] so repeated runs (and dual-pass bilingual runs) skip reloading
 * the 60–190 MB model from disk while [releaseCachedModel] frees native RAM safely.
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
        mode: LyricGenerationMode = LyricGenerationMode.TRANSCRIBE_ORIGINAL,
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
        mode = mode,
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
        mode: LyricGenerationMode = LyricGenerationMode.TRANSCRIBE_ORIGINAL,
        useDtwOverride: Boolean? = null,
        numThreadsOverride: Int? = null,
        modelFileOverride: File? = null,
        onProgress: (LyricsGenerationProgress) -> Unit = {},
        onPartialCues: (List<LyricCue>) -> Unit = {},
    ): LyricsGenerationResult = withContext(inferenceDispatcher) {
        val (modelFile, extracted, chunks) = prepareAudioAndChunks(
            project = project,
            audioSource = audioSource,
            musicMode = musicMode,
            modelFileOverride = modelFileOverride,
            onProgress = onProgress,
        )
        if (chunks.isEmpty()) {
            return@withContext LyricsGenerationResult(
                cues = emptyList(),
                hadRawNonSpeechOutput = false,
                peakAmplitude = extracted.peakAmplitude,
                videoTrackSamples = extracted.videoTrackSamples,
                audioTrackSamples = extracted.audioTrackSamples,
            )
        }

        val (requestedKey, numThreads) = buildContextKeyAndThreads(modelFile, useDtwOverride, numThreadsOverride)

        contextMutex.withLock {
            coroutineContext.ensureActive()
            onProgress(LyricsGenerationProgress.LoadingModel)
            nativeBridge.resetCancel()
            val contextPtr = getOrLoadContextLocked(requestedKey, modelFile.name)

            if (mode != LyricGenerationMode.TRANSCRIBE_ORIGINAL && !nativeBridge.isMultilingual(contextPtr)) {
                error(ENGLISH_ONLY_MODEL_ERROR)
            }

            try {
                when (mode) {
                    LyricGenerationMode.TRANSCRIBE_ORIGINAL -> {
                        onProgress(LyricsGenerationProgress.Transcribing(0f))
                        val pass = runPassLocked(
                            contextPtr = contextPtr,
                            samples = extracted.samples,
                            chunks = chunks,
                            languageCode = languageCode,
                            numThreads = numThreads,
                            musicMode = musicMode,
                            translateToEnglish = false,
                            onPassProgress = { p -> onProgress(LyricsGenerationProgress.Transcribing(p)) },
                            onPartialCues = onPartialCues,
                        )
                        LyricsGenerationResult(
                            cues = pass.cues,
                            hadRawNonSpeechOutput = pass.sawRawSegment && pass.cues.isEmpty(),
                            peakAmplitude = extracted.peakAmplitude,
                            videoTrackSamples = extracted.videoTrackSamples,
                            audioTrackSamples = extracted.audioTrackSamples,
                        )
                    }

                    LyricGenerationMode.TRANSLATE_TO_ENGLISH -> {
                        onProgress(LyricsGenerationProgress.Translating(0f))
                        val pass = runPassLocked(
                            contextPtr = contextPtr,
                            samples = extracted.samples,
                            chunks = chunks,
                            languageCode = languageCode,
                            numThreads = numThreads,
                            musicMode = musicMode,
                            translateToEnglish = true,
                            onPassProgress = { p -> onProgress(LyricsGenerationProgress.Translating(p)) },
                            onPartialCues = onPartialCues,
                        )
                        val englishCues = pass.cues.map { it.copy(translatedText = it.text) }
                        LyricsGenerationResult(
                            cues = englishCues,
                            hadRawNonSpeechOutput = pass.sawRawSegment && englishCues.isEmpty(),
                            peakAmplitude = extracted.peakAmplitude,
                            videoTrackSamples = extracted.videoTrackSamples,
                            audioTrackSamples = extracted.audioTrackSamples,
                        )
                    }

                    LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH -> {
                        // Pass 1: Original language transcription (0..50% of inference progress)
                        onProgress(LyricsGenerationProgress.Transcribing(0f))
                        val origPass = runPassLocked(
                            contextPtr = contextPtr,
                            samples = extracted.samples,
                            chunks = chunks,
                            languageCode = languageCode,
                            numThreads = numThreads,
                            musicMode = musicMode,
                            translateToEnglish = false,
                            onPassProgress = { p ->
                                onProgress(LyricsGenerationProgress.Transcribing((p * 0.48f).coerceIn(0f, 1f)))
                            },
                            onPartialCues = onPartialCues,
                        )
                        coroutineContext.ensureActive()

                        if (origPass.cues.isEmpty()) {
                            return@withLock LyricsGenerationResult(
                                cues = emptyList(),
                                hadRawNonSpeechOutput = origPass.sawRawSegment,
                                peakAmplitude = extracted.peakAmplitude,
                                videoTrackSamples = extracted.videoTrackSamples,
                                audioTrackSamples = extracted.audioTrackSamples,
                            )
                        }

                        // Pass 2: English translation on the exact same PCM & cached context (50..100%)
                        onProgress(LyricsGenerationProgress.Translating(0.48f))
                        val transPass = runPassLocked(
                            contextPtr = contextPtr,
                            samples = extracted.samples,
                            chunks = chunks,
                            languageCode = languageCode,
                            numThreads = numThreads,
                            musicMode = musicMode,
                            translateToEnglish = true,
                            onPassProgress = { p ->
                                onProgress(LyricsGenerationProgress.Translating((0.48f + p * 0.52f).coerceIn(0f, 1f)))
                            },
                            onPartialCues = { partialEnglish ->
                                val liveMerged = LyricTranslationAligner.alignGeneratedCues(
                                    originalCues = origPass.cues,
                                    translatedCues = partialEnglish,
                                )
                                onPartialCues(liveMerged)
                            },
                        )
                        val merged = LyricTranslationAligner.alignGeneratedCues(
                            originalCues = origPass.cues,
                            translatedCues = transPass.cues,
                        )
                        LyricsGenerationResult(
                            cues = merged,
                            hadRawNonSpeechOutput = false,
                            peakAmplitude = extracted.peakAmplitude,
                            videoTrackSamples = extracted.videoTrackSamples,
                            audioTrackSamples = extracted.audioTrackSamples,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                nativeBridge.cancel()
                throw ce
            }
        }
    }

    /**
     * Runs only the `translate = true` English pass on the timeline audio and aligns the resulting
     * English lines onto [existingCues], preserving the user's edited original text and word timings.
     */
    suspend fun translateExistingCues(
        project: Project,
        existingCues: List<LyricCue>,
        languageCode: String = "auto",
        audioSource: AudioTranscriptionSource = AudioTranscriptionSource.TIMELINE_MIX,
        musicMode: Boolean = false,
        useDtwOverride: Boolean? = null,
        numThreadsOverride: Int? = null,
        modelFileOverride: File? = null,
        onProgress: (LyricsGenerationProgress) -> Unit = {},
        onPartialCues: (List<LyricCue>) -> Unit = {},
    ): LyricsGenerationResult = withContext(inferenceDispatcher) {
        if (existingCues.isEmpty()) {
            error("Generate or add lyrics first before translating")
        }
        val (modelFile, extracted, chunks) = prepareAudioAndChunks(
            project = project,
            audioSource = audioSource,
            musicMode = musicMode,
            modelFileOverride = modelFileOverride,
            onProgress = onProgress,
        )
        if (chunks.isEmpty()) {
            return@withContext LyricsGenerationResult(
                cues = existingCues,
                hadRawNonSpeechOutput = false,
                peakAmplitude = extracted.peakAmplitude,
                videoTrackSamples = extracted.videoTrackSamples,
                audioTrackSamples = extracted.audioTrackSamples,
            )
        }

        val (requestedKey, numThreads) = buildContextKeyAndThreads(modelFile, useDtwOverride, numThreadsOverride)

        contextMutex.withLock {
            coroutineContext.ensureActive()
            onProgress(LyricsGenerationProgress.LoadingModel)
            nativeBridge.resetCancel()
            val contextPtr = getOrLoadContextLocked(requestedKey, modelFile.name)

            if (!nativeBridge.isMultilingual(contextPtr)) {
                error(ENGLISH_ONLY_MODEL_ERROR)
            }

            try {
                onProgress(LyricsGenerationProgress.Translating(0f))
                val pass = runPassLocked(
                    contextPtr = contextPtr,
                    samples = extracted.samples,
                    chunks = chunks,
                    languageCode = languageCode,
                    numThreads = numThreads,
                    musicMode = musicMode,
                    translateToEnglish = true,
                    onPassProgress = { p -> onProgress(LyricsGenerationProgress.Translating(p)) },
                    onPartialCues = { partialEnglish ->
                        val previewMerged = LyricTranslationAligner.alignTranslationsToOriginalCues(
                            originalCues = existingCues,
                            translatedCues = partialEnglish,
                        )
                        onPartialCues(previewMerged)
                    },
                )
                val merged = LyricTranslationAligner.alignTranslationsToOriginalCues(
                    originalCues = existingCues,
                    translatedCues = pass.cues,
                )
                LyricsGenerationResult(
                    cues = merged,
                    hadRawNonSpeechOutput = pass.sawRawSegment && pass.cues.isEmpty(),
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

    private data class PreparedAudio(
        val modelFile: File,
        val extracted: ExtractedAudioResult,
        val chunks: List<SpeechChunk>,
    )

    private data class PassOutput(
        val cues: List<LyricCue>,
        val sawRawSegment: Boolean,
    )

    private suspend fun prepareAudioAndChunks(
        project: Project,
        audioSource: AudioTranscriptionSource,
        musicMode: Boolean,
        modelFileOverride: File?,
        onProgress: (LyricsGenerationProgress) -> Unit,
    ): PreparedAudio {
        if (project.videoClips.isEmpty() && project.audioClips.isEmpty()) {
            error("Add a video or audio track before generating lyrics")
        }
        val modelFile = modelFileOverride ?: activeModelProvider?.invoke() ?: modelManager.getActiveModelFile()
            ?: error("Whisper model is not installed yet")

        onProgress(LyricsGenerationProgress.ExtractingAudio(0f))
        val extracted = audioExtractor.extractTimelineAudioResult(
            project = project,
            source = audioSource,
        ) { audioFraction ->
            onProgress(LyricsGenerationProgress.ExtractingAudio(audioFraction.coerceIn(0f, 1f)))
        }
        val samples = extracted.samples
        if (samples.isEmpty() || extracted.peakAmplitude < AudioMixBuffer.MIN_AUDIBLE_PEAK_AMPLITUDE) {
            Log.d(TAG, "Failing fast on silent timeline audio (peak=${extracted.peakAmplitude})")
            error(when (audioSource) {
                AudioTranscriptionSource.MUSIC_TRACKS_ONLY -> "No sound in this song section. Use Song Part to choose another."
                AudioTranscriptionSource.VIDEO_ONLY -> "Video audio is silent. Choose Music for the imported track."
                AudioTranscriptionSource.TIMELINE_MIX -> "Timeline audio is silent. Check track volumes."
            })
        }
        coroutineContext.ensureActive()

        val chunks = if (preferences.skipSilenceGaps && !musicMode) {
            SilenceSplitter.splitSpeechChunks(samples)
        } else {
            listOf(SpeechChunk(0, samples.size))
        }
        return PreparedAudio(modelFile = modelFile, extracted = extracted, chunks = chunks)
    }

    private fun buildContextKeyAndThreads(
        modelFile: File,
        useDtwOverride: Boolean?,
        numThreadsOverride: Int?,
    ): Pair<WhisperContextKey, Int> {
        val useDtw = useDtwOverride ?: preferences.useAccurateDtw
        val dtwPreset = if (useDtw) {
            WhisperModelTier.dtwPresetForFileName(modelFile.name)
        } else {
            WhisperModelTier.DTW_PRESET_NONE
        }
        val useFlashAttn = (dtwPreset == WhisperModelTier.DTW_PRESET_NONE)
        val fastCores = CpuTopology.recommendedThreadCount()
        val numThreads = numThreadsOverride ?: preferences.threadMode.resolveThreads(fastCores)
        return WhisperContextKey(
            modelPath = modelFile.absolutePath,
            useFlashAttn = useFlashAttn,
            dtwPreset = dtwPreset,
        ) to numThreads
    }

    private suspend fun runPassLocked(
        contextPtr: Long,
        samples: FloatArray,
        chunks: List<SpeechChunk>,
        languageCode: String,
        numThreads: Int,
        musicMode: Boolean,
        translateToEnglish: Boolean,
        onPassProgress: (Float) -> Unit,
        onPartialCues: (List<LyricCue>) -> Unit,
    ): PassOutput {
        val totalChunkSamples = chunks.sumOf { it.sampleCount.toLong() }.coerceAtLeast(1L)
        var completedSamples = 0L
        val accumulatedCues = mutableListOf<LyricCue>()
        var sawRawSegment = false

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
                translateToEnglish = translateToEnglish,
                callback = object : WhisperCallback {
                    override fun onProgress(progressPercent: Int) {
                        val chunkFrac = progressPercent.coerceIn(0, 100) / 100.0
                        val overall = ((completedSamples + chunkWeight * chunkFrac) / totalChunkSamples)
                            .toFloat()
                            .coerceIn(0f, 1f)
                        onPassProgress(overall)
                    }

                    override fun onSegment(segment: RawWhisperSegment) {
                        sawRawSegment = true
                        streamedChunkSegments += segment
                        val chunkCues = SilenceSplitter.shiftCuesByOffset(
                            cues = WhisperWordGrouper.groupSegments(streamedChunkSegments.toList()),
                            offsetUs = chunkOffsetUs,
                        )
                        onPartialCues(reindexCues(accumulatedCues + chunkCues))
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
            onPassProgress((completedSamples.toFloat() / totalChunkSamples.toFloat()).coerceIn(0f, 1f))
        }
        return PassOutput(cues = reindexCues(accumulatedCues), sawRawSegment = sawRawSegment)
    }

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
        const val ENGLISH_ONLY_MODEL_ERROR =
            "Selected Whisper model is English-only. Switch to a multilingual Tiny, Base, or Small model in Settings to translate."
    }
}
