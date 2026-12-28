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
import kotlin.math.min

/** Progress callback emitted during offline auto-lyrics generation. */
sealed interface LyricsGenerationProgress {
    data class ExtractingAudio(val progress: Float) : LyricsGenerationProgress
    data class Transcribing(val progress: Float) : LyricsGenerationProgress
}

/**
 * Orchestrates offline timeline audio extraction (0..20%), `whisper.cpp` inference
 * (20..100%), and word-level lyric grouping with guaranteed native memory cleanup.
 */
class OfflineLyricsGenerator(
    private val context: Context,
    val modelManager: WhisperModelManager = WhisperModelManager(context),
    private val audioExtractor: TimelineAudioExtractor = TimelineAudioExtractor(context),
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun generateLyrics(
        project: Project,
        languageCode: String = "auto",
        modelFileOverride: File? = null,
        onProgress: (LyricsGenerationProgress) -> Unit = {},
    ): List<LyricCue> = withContext(inferenceDispatcher) {
        if (project.videoClips.isEmpty()) {
            error("Add at least one video clip before generating lyrics")
        }

        val modelFile = modelFileOverride ?: modelManager.getReadyModelFile()
            ?: error("Whisper model is not installed yet")

        // Stage 1: Extract edited timeline audio (16kHz mono float PCM)
        onProgress(LyricsGenerationProgress.ExtractingAudio(0f))
        val samples = audioExtractor.extractTimelineAudio(project) { audioFraction ->
            onProgress(LyricsGenerationProgress.ExtractingAudio(audioFraction.coerceIn(0f, 1f)))
        }
        if (samples.isEmpty()) {
            error("No audio found on the timeline")
        }

        coroutineContext.ensureActive()

        // Stage 2: Load Whisper model and transcribe on background thread
        onProgress(LyricsGenerationProgress.Transcribing(0f))
        val isSmallModel = modelFile.name.contains("small", ignoreCase = true)
        val numThreads = min(4, Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(2)

        WhisperNative.resetCancel()
        val contextPtr = WhisperNative.initContext(
            modelPath = modelFile.absolutePath,
            enableDtwSmall = isSmallModel,
        )
        if (contextPtr == 0L) {
            error("Failed to initialize Whisper model (${modelFile.name})")
        }

        try {
            val rawSegments = WhisperNative.transcribe(
                contextPtr = contextPtr,
                samples = samples,
                language = languageCode,
                numThreads = numThreads,
                callback = WhisperProgressCallback { percent ->
                    onProgress(
                        LyricsGenerationProgress.Transcribing(
                            (percent.coerceIn(0, 100) / 100f),
                        ),
                    )
                },
            )
            coroutineContext.ensureActive()
            WhisperWordGrouper.groupSegments(rawSegments.toList())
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
}
