package com.yourorg.appname.core.lyrics

import android.content.Context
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
    data class Transcribing(val progress: Float) : LyricsGenerationProgress
}

/**
 * Orchestrates offline timeline audio extraction (0..20%), optional RMS silence
 * splitting, reused-context `whisper.cpp` inference (20..100%), timestamp remapping,
 * live segment streaming, and guaranteed native memory cleanup.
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
        useDtwOverride: Boolean? = null,
        numThreadsOverride: Int? = null,
        modelFileOverride: File? = null,
        onProgress: (LyricsGenerationProgress) -> Unit = {},
        onPartialCues: (List<LyricCue>) -> Unit = {},
    ): List<LyricCue> = withContext(inferenceDispatcher) {
        if (project.videoClips.isEmpty()) {
            error("Add at least one video clip before generating lyrics")
        }

        val modelFile = modelFileOverride ?: modelManager.getActiveModelFile()
            ?: error("Whisper model is not installed yet")

        // Stage 1: Stream edited timeline audio directly to 16kHz mono float PCM
        onProgress(LyricsGenerationProgress.ExtractingAudio(0f))
        val samples = audioExtractor.extractTimelineAudio(project) { audioFraction ->
            onProgress(LyricsGenerationProgress.ExtractingAudio(audioFraction.coerceIn(0f, 1f)))
        }
        if (samples.isEmpty()) {
            error("No audio found on the timeline")
        }

        coroutineContext.ensureActive()

        // Stage 2: Split silence gaps (if enabled) while reusing one native Whisper context
        val chunks = if (preferences.skipSilenceGaps) {
            SilenceSplitter.splitSpeechChunks(samples)
        } else {
            listOf(SpeechChunk(0, samples.size))
        }
        if (chunks.isEmpty()) {
            return@withContext emptyList()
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

        onProgress(LyricsGenerationProgress.Transcribing(0f))
        WhisperNative.resetCancel()
        val contextPtr = WhisperNative.initContext(
            modelPath = modelFile.absolutePath,
            useFlashAttn = useFlashAttn,
            dtwPreset = dtwPreset,
        )
        if (contextPtr == 0L) {
            error("Failed to initialize Whisper model (${modelFile.name})")
        }

        val totalChunkSamples = chunks.sumOf { it.sampleCount.toLong() }.coerceAtLeast(1L)
        var completedSamples = 0L
        val accumulatedCues = mutableListOf<LyricCue>()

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
                    callback = object : WhisperCallback {
                        override fun onProgress(progressPercent: Int) {
                            val chunkFrac = progressPercent.coerceIn(0, 100) / 100.0
                            val overall = ((completedSamples + chunkWeight * chunkFrac) / totalChunkSamples)
                                .toFloat()
                                .coerceIn(0f, 1f)
                            onProgress(LyricsGenerationProgress.Transcribing(overall))
                        }

                        override fun onSegment(segment: RawWhisperSegment) {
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
            reindexCues(accumulatedCues)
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
}
