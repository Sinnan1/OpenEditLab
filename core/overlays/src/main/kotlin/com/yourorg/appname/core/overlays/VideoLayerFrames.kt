package com.yourorg.appname.core.overlays

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.yourorg.appname.core.model.ImageOverlay
import java.io.Closeable
import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal object PipPixels {
    init { System.loadLibrary("pipframes") }

    external fun convert(
        target: Bitmap,
        y: ByteBuffer, yr: Int, ys: Int,
        u: ByteBuffer, ur: Int, us: Int,
        v: ByteBuffer, vr: Int, vs: Int,
        left: Int, top: Int, right: Int, bottom: Int,
        rotation: Int, fullRange: Boolean, hd: Boolean,
    ): Boolean
}

/**
 * Owned by a single BitmapOverlay, never shared between preview and export.
 * Read on the GL render thread with composition timestamps, not a wall clock.
 */
internal class VideoLayerFrames(private val cache: OverlayBitmapCache) : Closeable {
    private val readers = mutableMapOf<String, Reader>()

    fun retainActive(layers: List<ImageOverlay>) {
        val iter = readers.iterator()
        while (iter.hasNext()) {
            val (id, reader) = iter.next()
            if (layers.none { it.video != null && it.id == id && it.sourceUri == reader.uri }) {
                reader.close()
                iter.remove()
            }
        }
    }

    fun frame(layer: ImageOverlay, timelineUs: Long, canvasWidth: Int): Bitmap? {
        val timeUs = layer.videoTimeUs(timelineUs) ?: return null
        val video = checkNotNull(layer.video)
        val width = (canvasWidth * layer.scale).roundToInt().coerceIn(1, video.width.coerceAtLeast(1))
        val ratio = video.height.toDouble() / video.width.coerceAtLeast(1)
        val factor = minOf(1.0, 1920.0 / maxOf(width.toDouble(), width * ratio))
        val w = (width * factor).roundToInt().coerceAtLeast(1)
        val h = (width * factor * ratio).roundToInt().coerceAtLeast(1)
        val reader = readers.getOrPut(layer.id) { Reader(cache.appContext, layer.sourceUri) }
        return reader.read(timeUs, w, h)
    }

    override fun close() {
        readers.values.forEach { it.close() }
        readers.clear()
    }

    private class Reader(val context: Context, val uri: String) : Closeable {
        private var decoder: Decoder? = null
        private var retriever: MediaMetadataRetriever? = null
        private var lastTime = -1L
        private var fallbackFrame: Bitmap? = null

        fun read(timeUs: Long, w: Int, h: Int): Bitmap {
            if (retriever == null) {
                try {
                    val stream = decoder ?: Decoder().also {
                        decoder = it
                        it.open(context, Uri.parse(uri))
                    }
                    return stream.read(timeUs, w, h)
                } catch (e: Exception) {
                    decoder?.close()
                    decoder = null
                    Log.w("VideoLayerFrames", "Using frame retriever for this layer", e)
                    retriever = MediaMetadataRetriever()
                    retriever!!.setDataSource(context, Uri.parse(uri))
                }
            }
            // Some hardware decoders expose no readable YUV output.
            if (lastTime == timeUs) fallbackFrame?.let { return it }
            val source = checkNotNull(retriever)
            val next = if (android.os.Build.VERSION.SDK_INT >= 27) {
                source.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
            } else source.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            checkNotNull(next) { "Cannot decode video overlay. Try an H.264 MP4." }
            fallbackFrame?.recycle()
            lastTime = timeUs
            fallbackFrame = next
            return next
        }

        override fun close() {
            decoder?.close()
            runCatching { retriever?.release() }
            fallbackFrame?.recycle()
        }
    }

    private class Decoder : Closeable {
        val extractor = MediaExtractor()
        private lateinit var codec: MediaCodec
        private val info = MediaCodec.BufferInfo()
        private var rotation = 0
        private var firstUs = 0L
        private var inputEnded = false
        private var outputEnded = false
        private var pending = -1
        private var currentUs = Long.MIN_VALUE
        private var pixels: Bitmap? = null
        private var hd = false
        private var full = false

        fun open(context: Context, uri: Uri) {
            extractor.setDataSource(context, uri, null)
            val index = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            extractor.selectTrack(index)
            firstUs = extractor.sampleTime.coerceAtLeast(0)
            val format = extractor.getTrackFormat(index)
            rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            codec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
            codec.configure(format, null, null, 0)
            codec.start()
        }

        // Keep the first later frame queued. Repeated timestamps and slow source rates
        // then reuse the previous pixels without advancing the video on paused redraws.
        fun read(timeUs: Long, width: Int, height: Int): Bitmap {
            val target = firstUs + timeUs
            val last = pixels
            if (target < currentUs || (currentUs != Long.MIN_VALUE && target - currentUs > 750_000L) ||
                (last == null && timeUs > 750_000L)) {
                codec.flush()
                extractor.seekTo(target, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                pending = -1
                inputEnded = false
                outputEnded = false
                currentUs = Long.MIN_VALUE
            }
            val deadline = SystemClock.elapsedRealtime() + 2500L
            while (!outputEnded) {
                check(SystemClock.elapsedRealtime() < deadline) { "Video layer decoder timed out" }
                if (pending < 0) {
                    feed()
                    pending = codec.dequeueOutputBuffer(info, if (inputEnded) 5_000L else 500L)
                    if (pending == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val out = codec.outputFormat
                        hd = out.containsKey(MediaFormat.KEY_COLOR_STANDARD) &&
                            out.getInteger(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT709
                        full = out.containsKey(MediaFormat.KEY_COLOR_RANGE) &&
                            out.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
                    }
                    if (pending < 0) continue
                }
                if (info.size > 0 && info.presentationTimeUs > target && currentUs != Long.MIN_VALUE) break
                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                try {
                    if (info.size > 0) {
                        convert(width, height)
                        currentUs = info.presentationTimeUs
                    }
                } finally {
                    codec.releaseOutputBuffer(pending, false)
                    pending = -1
                }
                if (currentUs >= target) break
            }
            check(currentUs != Long.MIN_VALUE) { "Empty video layer" }
            return checkNotNull(pixels)
        }

        private fun feed() {
            if (inputEnded) return
            val index = codec.dequeueInputBuffer(500L)
            if (index < 0) return
            val input = checkNotNull(codec.getInputBuffer(index))
            val size = extractor.readSampleData(input, 0)
            if (size < 0) {
                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputEnded = true
            } else {
                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                extractor.advance()
            }
        }

        private fun convert(width: Int, height: Int) {
            val old = pixels
            if (old == null || old.width != width || old.height != height) {
                old?.recycle()
                pixels = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            checkNotNull(codec.getOutputImage(pending)).use { image ->
                val (y, u, v) = image.planes
                val crop = image.cropRect
                check(PipPixels.convert(
                    checkNotNull(pixels),
                    y.buffer, y.rowStride, y.pixelStride,
                    u.buffer, u.rowStride, u.pixelStride,
                    v.buffer, v.rowStride, v.pixelStride,
                    crop.left, crop.top, crop.right, crop.bottom,
                    rotation, full, hd,
                )) { "Unsupported YUV layout" }
            }
        }

        override fun close() {
            if (::codec.isInitialized) runCatching { codec.release() }
            extractor.release()
            pixels?.recycle()
        }
    }
}
