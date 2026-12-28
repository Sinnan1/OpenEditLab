package com.yourorg.appname.core.lyrics

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.VideoClip
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Decodes edited timeline video clip audio directly into streamed 16kHz mono float
 * chunks (no giant intermediate raw-PCM byte buffer in memory).
 */
class TimelineAudioExtractor(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun extractTimelineAudio(
        project: Project,
        onProgress: (Float) -> Unit = {},
    ): FloatArray = withContext(ioDispatcher) {
        val clips = project.videoClips
        if (clips.isEmpty()) return@withContext FloatArray(0)

        val clipChunks = ArrayList<FloatArray>(clips.size)
        var totalSamples = 0

        clips.forEachIndexed { index, clip ->
            coroutineContext.ensureActive()
            val expectedSamples = AudioResampler.expectedSamplesForDurationUs(clip.trimmedDurationUs)
            val chunk = if (clip.hasAudio && expectedSamples > 0) {
                val decoded = runCatching { decodeClipAudioStreaming(clip, expectedSamples) }.getOrNull()
                fitToLength(decoded ?: FloatArray(0), expectedSamples)
            } else {
                FloatArray(expectedSamples)
            }
            clipChunks += chunk
            totalSamples += chunk.size
            onProgress((index + 1).toFloat() / clips.size.toFloat())
        }

        val merged = FloatArray(totalSamples)
        var offset = 0
        for (chunk in clipChunks) {
            chunk.copyInto(merged, destinationOffset = offset)
            offset += chunk.size
        }
        merged
    }

    private suspend fun decodeClipAudioStreaming(
        clip: VideoClip,
        expectedSamples: Int,
    ): FloatArray {
        val uri = Uri.parse(clip.sourceUri)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        return try {
            extractor.setDataSource(context, uri, null)
            val audioTrackIndex = findAudioTrack(extractor) ?: return FloatArray(0)
            extractor.selectTrack(audioTrackIndex)

            val format = extractor.getTrackFormat(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val trimStartUs = clip.trimStartUs.coerceAtLeast(0L)
            val trimEndUs = clip.trimEndUs.coerceAtLeast(trimStartUs)
            extractor.seekTo(trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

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
                        if (sampleSize < 0 || (sampleTimeUs > trimEndUs && trimEndUs > trimStartUs)) {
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
                    }

                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (
                            outputBuffer != null &&
                            bufferInfo.size > 0 &&
                            bufferInfo.presentationTimeUs >= trimStartUs
                        ) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val shortCount = bufferInfo.size / 2
                            if (shortCount > 0) {
                                if (reusablePcm.size < shortCount) {
                                    reusablePcm = ShortArray(shortCount)
                                }
                                outputBuffer
                                    .slice()
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .asShortBuffer()
                                    .get(reusablePcm, 0, shortCount)

                                val chunkPcm = if (shortCount == reusablePcm.size) {
                                    reusablePcm
                                } else {
                                    reusablePcm.copyOfRange(0, shortCount)
                                }
                                val resampled = AudioResampler.mixToMonoAndResample16k(
                                    pcm16 = chunkPcm,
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
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            outputSamples
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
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

    private fun fitToLength(samples: FloatArray, targetLength: Int): FloatArray {
        if (samples.size == targetLength) return samples
        val fitted = FloatArray(targetLength)
        samples.copyInto(
            destination = fitted,
            destinationOffset = 0,
            startIndex = 0,
            endIndex = minOf(samples.size, targetLength),
        )
        return fitted
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
    }
}
