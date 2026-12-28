package com.yourorg.appname.core.lyrics

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.yourorg.appname.core.model.Project
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Decodes and mixes the edited timeline audio (main video clips + layered [Project.audioClips])
 * into a 16kHz mono buffer bounded to the video, or the audio tracks for audio-only drafts.
 */
open class TimelineAudioExtractor(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun extractTimelineAudio(
        project: Project,
        source: AudioTranscriptionSource = AudioTranscriptionSource.TIMELINE_MIX,
        onProgress: (Float) -> Unit = {},
    ): FloatArray = extractTimelineAudioResult(project, source, onProgress).samples

    open suspend fun extractTimelineAudioResult(
        project: Project,
        source: AudioTranscriptionSource = AudioTranscriptionSource.TIMELINE_MIX,
        onProgress: (Float) -> Unit = {},
    ): ExtractedAudioResult = withContext(ioDispatcher) {
        val startedMs = SystemClock.elapsedRealtime()
        val totalDurationUs = project.transcriptionDurationUs(source)
        if (totalDurationUs <= 0L) {
            return@withContext ExtractedAudioResult(
                samples = FloatArray(0),
                peakAmplitude = 0f,
                videoTrackSamples = 0,
                audioTrackSamples = 0,
                decodeDurationMs = 0L,
            )
        }

        val includeVideo = source == AudioTranscriptionSource.TIMELINE_MIX ||
            source == AudioTranscriptionSource.VIDEO_ONLY
        val includeAudioLayers = source == AudioTranscriptionSource.TIMELINE_MIX ||
            source == AudioTranscriptionSource.MUSIC_TRACKS_ONLY

        val totalWork = (if (includeVideo) project.videoClips.size else 0) +
            (if (includeAudioLayers) project.audioClips.size else 0)
        val safeTotalWork = totalWork.coerceAtLeast(1)
        var completedWork = 0

        val mixBuffer = AudioMixBuffer.fromDurationUs(totalDurationUs)
        var videoNonSilentSamples = 0
        var audioNonSilentSamples = 0

        // 1. Mix video clip audio tracks at their cumulative timeline positions
        if (includeVideo) {
            var timelineCursorUs = 0L
            for (clip in project.videoClips) {
                coroutineContext.ensureActive()
                val clipDurationUs = clip.trimmedDurationUs
                val expectedSamples = AudioResampler.expectedSamplesForDurationUs(clipDurationUs)
                if (clip.hasAudio && clip.volume > AudioMixBuffer.MIN_AUDIBLE_GAIN && expectedSamples > 0) {
                    val decoded = runCatching {
                        decodeAudioRangeStreaming(
                            sourceUri = clip.sourceUri,
                            trimStartUs = clip.trimStartUs,
                            trimEndUs = clip.trimEndUs,
                            expectedSamples = expectedSamples,
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Failed decoding video clip audio (${clip.sourceUri}): ${err.message}")
                    }.getOrNull()

                    if (decoded != null && decoded.isNotEmpty()) {
                        videoNonSilentSamples += AudioMixBuffer.countNonSilentSamples(decoded)
                        val startSample = AudioResampler.expectedSamplesForDurationUs(timelineCursorUs)
                        mixBuffer.mixIn(decoded, startSample = startSample, gain = clip.volume)
                    }
                }
                timelineCursorUs += clipDurationUs
                completedWork++
                onProgress(completedWork.toFloat() / safeTotalWork.toFloat())
            }
        }

        // 2. Mix layered AudioClips (bounded strictly to totalDurationUs, scaled by clip.volume)
        if (includeAudioLayers) {
            var decodedTracks = 0
            var failedTracks = 0
            val musicOnly = source == AudioTranscriptionSource.MUSIC_TRACKS_ONLY
            // Keep relative levels, but don't feed Whisper a nearly silent playback mix.
            val maxGain = if (musicOnly) project.audioClips
                .filter { it.timelineStartUs < totalDurationUs && it.trimmedDurationUs > 0 }
                .maxOf { it.volume } else 1f
            for (audioClip in project.audioClips) {
                val gain = audioClip.volume / maxGain
                coroutineContext.ensureActive()
                if (
                    gain > AudioMixBuffer.MIN_AUDIBLE_GAIN &&
                    audioClip.timelineStartUs < totalDurationUs
                ) {
                    val remainingUs = (totalDurationUs - audioClip.timelineStartUs).coerceAtLeast(0L)
                    val effectiveDurationUs = minOf(audioClip.trimmedDurationUs, remainingUs)
                    val expectedSamples = AudioResampler.expectedSamplesForDurationUs(effectiveDurationUs)
                    if (effectiveDurationUs > 0L && expectedSamples > 0) {
                        val trimStartUs = audioClip.trimStartUs.coerceAtLeast(0L)
                        val effectiveEndUs = trimStartUs + effectiveDurationUs
                        val decoded = runCatching {
                            decodeAudioRangeStreaming(
                                sourceUri = audioClip.sourceUri,
                                trimStartUs = trimStartUs,
                                trimEndUs = effectiveEndUs,
                                expectedSamples = expectedSamples,
                            )
                        }.onFailure { err ->
                            coroutineContext.ensureActive()
                            Log.w(TAG, "Failed decoding audio layer: ${err.message}")
                        }.getOrNull()

                        if (decoded != null && decoded.isNotEmpty()) {
                            decodedTracks++
                            audioNonSilentSamples += AudioMixBuffer.countNonSilentSamples(decoded)
                            val startSample = AudioResampler.expectedSamplesForDurationUs(audioClip.timelineStartUs)
                            mixBuffer.mixIn(decoded, startSample = startSample, gain = gain)
                        } else {
                            failedTracks++
                        }
                    }
                }
                completedWork++
                onProgress(completedWork.toFloat() / safeTotalWork.toFloat())
            }
            if (failedTracks > 0 && decodedTracks == 0 && videoNonSilentSamples == 0) {
                error("Could not read the audio file. Reimport it or try MP3 or M4A.")
            }
        }

        val finalSamples = mixBuffer.buildClamped()
        val peak = AudioMixBuffer.computePeakAmplitude(finalSamples)
        val elapsedMs = SystemClock.elapsedRealtime() - startedMs
        Log.d(
            TAG,
            "Extracted source=$source samples=${finalSamples.size} peak=$peak " +
                "videoNonSilent=$videoNonSilentSamples audioNonSilent=$audioNonSilentSamples " +
                "decodeMs=$elapsedMs",
        )
        ExtractedAudioResult(
            samples = finalSamples,
            peakAmplitude = peak,
            videoTrackSamples = videoNonSilentSamples,
            audioTrackSamples = audioNonSilentSamples,
            decodeDurationMs = elapsedMs,
        )
    }

    /**
     * Decodes a single source audio clip window (`[trimStartUs, trimStartUs + durationUs]`)
     * into 16 kHz mono float samples — shared by Auto-Lyrics and the offline Beat Detector.
     */
    suspend fun extractSingleAudioClipWindow(
        uriString: String,
        trimStartUs: Long,
        durationUs: Long,
    ): ExtractedAudioResult = withContext(ioDispatcher) {
        val startedMs = SystemClock.elapsedRealtime()
        val safeDurationUs = durationUs.coerceAtLeast(0L)
        val expectedSamples = AudioResampler.expectedSamplesForDurationUs(safeDurationUs)
        if (safeDurationUs <= 0L || expectedSamples <= 0) {
            return@withContext ExtractedAudioResult(
                samples = FloatArray(0),
                peakAmplitude = 0f,
                videoTrackSamples = 0,
                audioTrackSamples = 0,
                decodeDurationMs = 0L,
            )
        }
        val safeStartUs = trimStartUs.coerceAtLeast(0L)
        val safeEndUs = safeStartUs + safeDurationUs
        val decoded = runCatching {
            decodeAudioRangeStreaming(
                sourceUri = uriString,
                trimStartUs = safeStartUs,
                trimEndUs = safeEndUs,
                expectedSamples = expectedSamples,
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed decoding single audio window ($uriString): ${err.message}")
        }.getOrNull() ?: FloatArray(0)

        val mix = AudioMixBuffer(expectedSamples)
        mix.mixIn(decoded, startSample = 0, gain = 1f)
        val clamped = mix.buildClamped()
        val peak = AudioMixBuffer.computePeakAmplitude(clamped)
        val nonSilent = AudioMixBuffer.countNonSilentSamples(clamped)
        val elapsedMs = SystemClock.elapsedRealtime() - startedMs
        Log.d(
            TAG,
            "Extracted single window uri=$uriString startUs=$safeStartUs durUs=$safeDurationUs " +
                "samples=${clamped.size} peak=$peak nonSilent=$nonSilent decodeMs=$elapsedMs",
        )
        ExtractedAudioResult(
            samples = clamped,
            peakAmplitude = peak,
            videoTrackSamples = 0,
            audioTrackSamples = nonSilent,
            decodeDurationMs = elapsedMs,
        )
    }

    private suspend fun decodeAudioRangeStreaming(
        sourceUri: String,
        trimStartUs: Long,
        trimEndUs: Long,
        expectedSamples: Int,
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        return try {
            val localFile = when {
                sourceUri.startsWith("file://", ignoreCase = true) ->
                    runCatching { Uri.parse(sourceUri).path }.getOrNull()?.let { File(it) }
                sourceUri.startsWith("/") -> File(sourceUri)
                else -> null
            }
            if (localFile != null && localFile.exists()) {
                extractor.setDataSource(localFile.absolutePath)
            } else {
                extractor.setDataSource(context, Uri.parse(sourceUri), null)
            }

            val audioTrackIndex = findAudioTrack(extractor) ?: return FloatArray(0)
            extractor.selectTrack(audioTrackIndex)

            val format = extractor.getTrackFormat(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            val safeStartUs = trimStartUs.coerceAtLeast(0L)
            val safeEndUs = trimEndUs.coerceAtLeast(safeStartUs)
            extractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val outputSamples = FloatArray(expectedSamples)
            var writeOffset = 0
            var reusablePcm = ShortArray(0)
            var inputDone = false
            var outputDone = false

            while (!outputDone && writeOffset < expectedSamples) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer: ByteBuffer = codec.getInputBuffer(inputIndex) ?: continue
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        val sampleTimeUs = extractor.sampleTime
                        if (sampleSize < 0 || (safeEndUs > safeStartUs && sampleTimeUs >= safeEndUs)) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, sampleTimeUs, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        Log.d(
                            TAG,
                            "Decoder output format changed: rate=$sampleRate ch=$channelCount enc=$pcmEncoding",
                        )
                    }

                    outputIndex >= 0 -> {
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val ptsUs = bufferInfo.presentationTimeUs

                        if (safeEndUs > safeStartUs && ptsUs >= safeEndUs && bufferInfo.size > 0) {
                            codec.releaseOutputBuffer(outputIndex, false)
                            outputDone = true
                            break
                        }

                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0 && ptsUs >= safeStartUs) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val chunkPcm = decodeBufferToPcm16(
                                buffer = outputBuffer,
                                byteCount = bufferInfo.size,
                                pcmEncoding = pcmEncoding,
                                reusablePcm = reusablePcm,
                            )
                            if (chunkPcm != null) {
                                if (chunkPcm.second.size > reusablePcm.size) {
                                    reusablePcm = chunkPcm.second
                                }
                                val resampled = AudioResampler.mixToMonoAndResample16k(
                                    pcm16 = if (chunkPcm.first == chunkPcm.second.size) {
                                        chunkPcm.second
                                    } else {
                                        chunkPcm.second.copyOfRange(0, chunkPcm.first)
                                    },
                                    sampleRate = sampleRate,
                                    channelCount = channelCount,
                                )
                                val copyCount = minOf(resampled.size, expectedSamples - writeOffset)
                                if (copyCount > 0) {
                                    resampled.copyInto(
                                        destination = outputSamples,
                                        destinationOffset = writeOffset,
                                        startIndex = 0,
                                        endIndex = copyCount,
                                    )
                                    writeOffset += copyCount
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (isEos) {
                            outputDone = true
                        }
                    }
                }
            }

            if (writeOffset == 0) FloatArray(0) else outputSamples
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodeBufferToPcm16(
        buffer: ByteBuffer,
        byteCount: Int,
        pcmEncoding: Int,
        reusablePcm: ShortArray,
    ): Pair<Int, ShortArray>? {
        val slice = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val sampleCount = byteCount / 4
                if (sampleCount <= 0) return null
                val out = if (reusablePcm.size >= sampleCount) reusablePcm else ShortArray(sampleCount)
                val fb = slice.asFloatBuffer()
                for (i in 0 until sampleCount) {
                    val v = fb.get(i).coerceIn(-1f, 1f)
                    out[i] = (v * 32767f).toInt().toShort()
                }
                sampleCount to out
            }

            else -> {
                val shortCount = byteCount / 2
                if (shortCount <= 0) return null
                val out = if (reusablePcm.size >= shortCount) reusablePcm else ShortArray(shortCount)
                slice.asShortBuffer().get(out, 0, shortCount)
                shortCount to out
            }
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    companion object {
        private const val TAG = "TimelineAudioExtractor"
        private const val TIMEOUT_US = 10_000L
    }
}
