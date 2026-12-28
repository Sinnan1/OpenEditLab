package com.yourorg.appname.core.lyrics

import android.content.Context
import android.util.Log
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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

/**
 * Orchestrates offline timeline audio extraction (0..20%), model load (20%),
 * optional RMS silence splitting (disabled in `musicMode`), reused-context
 * `whisper.cpp` inference (20..100%), timestamp remapping, live segment streaming,
 * and guaranteed native memory cleanup.
 */
class OfflineLyricsGenerator(
    private val context: Context,
    val preferences: WhisperPreferences = SharedPrefsWhisperPreferences(context),
    val modelManager: WhisperModelManager = WhisperModelManager(context, preferences),
    private val audioExtractor: TimelineAudioExtractor = TimelineAudioExtractor(context),
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val activeNativeVariant: String
        get() = WhisperNative.loadedVariant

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

        val modelFile = modelFileOverride ?: modelManager.getActiveModelFile()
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

        // Stage 3: Load Whisper model once
        onProgress(LyricsGenerationProgress.LoadingModel)
        WhisperNative.resetCancel()
        val contextPtr = WhisperNative.initContext(
            modelPath = modelFile.absolutePath,
            useFlashAttn = useFlashAttn,
            dtwPreset = dtwPreset,
        )
        if (contextPtr == 0L) {
            error("Failed to initialize Whisper model (${modelFile.name})")
        }

        // Stage 4: Transcribe chunks with real progress callbacks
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

                val rawSegments = WhisperNative.transcribe(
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
            WhisperNative.cancel()
            throw ce
        } finally {
            WhisperNative.freeContext(contextPtr)
        }
    }

    fun cancelActiveInference() {
        runCatching { WhisperNative.cancel() }
    }

    private fun reindexCues(cues: List<LyricCue>): List<LyricCue> =
        cues.mapIndexed { index, cue -> cue.copy(id = "whisper-${index + 1}") }

    companion object {
        private const val TAG = "OfflineLyricsGenerator"
    }
}
