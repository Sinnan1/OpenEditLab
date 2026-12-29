package com.yourorg.appname.core.engine

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import com.yourorg.appname.core.model.VideoClip
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

private const val MIB = 1024L * 1024
private const val BUDGET = 384 * MIB
private val encoderLock = Mutex()

internal fun proxySize(width: Int, height: Int): Pair<Int, Int>? {
    val short = minOf(width, height)
    if (short < 480 || maxOf(width, height) > 4L * short) return null
    val edge = if (short >= 1080) 540 else 360
    fun scaled(n: Int) = (n.toLong() * edge / short / 2 * 2).toInt()
    return scaled(width) to scaled(height)
}

internal fun proxyMatches(clip: VideoClip, meta: VideoClipMetadata): Boolean {
    val size = proxySize(clip.width, clip.height) ?: return false
    val rotated = (meta.rotationDegrees - clip.rotationDegrees) % 180 != 0
    val w = if (rotated) meta.height else meta.width
    val h = if (rotated) meta.width else meta.height
    return abs(meta.durationUs - clip.sourceDurationUs) <= 50_000L &&
        (!clip.hasAudio || meta.hasAudio) && abs(w - size.first) <= 2 && abs(h - size.second) <= 2
}

/** Source-time files only. Edits, clip trims and audio mixing stay in the preview composition. */
@OptIn(UnstableApi::class)
class PreviewProxies(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "preview-proxies-v1")
    private val reader = AndroidMediaMetadataReader(app)

    suspend fun cacheBytes(): Long = withContext(Dispatchers.IO) {
        dir.listFiles().orEmpty().filter { it.extension == "mp4" }.sumOf { it.length() }
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        encoderLock.withLock {
            dir.listFiles().orEmpty().filter { it.isFile && it.extension in setOf("mp4", "part") }
                .forEach { it.delete() }
            cacheBytes()
        }
    }

    suspend fun prepare(clip: VideoClip, protectedUris: Collection<String>): String? =
        withContext(Dispatchers.IO) {
            try {
                encoderLock.withLock { prepareLocked(clip, protectedUris) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PreviewProxies", "Using original video: " + e.javaClass.simpleName)
                null
            }
        }

    private suspend fun prepareLocked(clip: VideoClip, protectedUris: Collection<String>): String? {
        val (w, h) = proxySize(clip.width, clip.height) ?: return null
        val source = Uri.parse(clip.sourceUri)
        val stamp = when (source.scheme) {
            "file" -> File(source.path ?: return null).let {
                if (!it.isFile) return null
                "${it.length()}:${it.lastModified()}"
            }
            "content" -> app.contentResolver.openFileDescriptor(source, "r")?.use {
                val stat = android.system.Os.fstat(it.fileDescriptor)
                if (stat.st_size <= 0) return null
                "${stat.st_size}:${stat.st_mtime}:${stat.st_ino}"
            } ?: return null
            else -> return null
        }
        val id = "${clip.sourceUri}|${clip.sourceDurationUs}|$stamp|$w|$h"
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        dir.mkdirs()
        val output = File(dir, "$hash.mp4")
        val uri = Uri.fromFile(output).toString()
        if (output.isFile && reader.readVideoMetadata(uri)?.let { proxyMatches(clip, it) } == true) {
            output.setLastModified(System.currentTimeMillis())
            return uri
        }
        output.delete()
        val bitrate = if (minOf(w, h) == 360) 1_500_000 else 2_800_000
        val reserve = (clip.sourceDurationUs / 1_000_000L + 1) * (bitrate + 512_000L) / 8 + MIB
        if (reserve > BUDGET || dir.usableSpace < reserve + 256 * MIB) return null
        val files = dir.listFiles().orEmpty()
        files.filter { it.name.endsWith(".part") }.forEach { it.delete() }
        val cached = files.filter { it.extension == "mp4" }
        var used = cached.sumOf { it.length() }
        for (file in cached.sortedBy { it.lastModified() }) {
            if (used + reserve <= BUDGET) break
            if (Uri.fromFile(file).toString() in protectedUris) continue
            val bytes = file.length()
            if (file.delete()) used -= bytes
        }
        if (used + reserve > BUDGET) return null
        val temp = File(dir, "$hash.part")
        try {
            val rotated = clip.rotationDegrees % 180 != 0
            val ok = withContext(Dispatchers.Main.immediate) {
                transcode(source, temp, if (rotated) h else w, if (rotated) w else h, bitrate)
            }
            if (!ok || used + temp.length() > BUDGET) return null
            val meta = reader.readVideoMetadata(Uri.fromFile(temp).toString()) ?: return null
            if (!proxyMatches(clip, meta) || !temp.renameTo(output)) return null
            Log.d("PreviewProxies", "Ready ${w}x$h, ${output.length()} bytes")
            return uri
        } finally {
            temp.delete()
        }
    }

    private suspend fun transcode(source: Uri, file: File, width: Int, height: Int, bitrate: Int): Boolean {
        val settings = VideoEncoderSettings.Builder().setBitrate(bitrate).setiFrameIntervalSeconds(0.5f).build()
        val encoder = DefaultEncoderFactory.Builder(app).setRequestedVideoEncoderSettings(settings).build()
        val item = EditedMediaItem.Builder(MediaItem.fromUri(source))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(
                width, height, Presentation.LAYOUT_SCALE_TO_FIT))))
            .build()
        val result = CompletableDeferred<Boolean>()
        val transformer = Transformer.Builder(app).setLooper(Looper.getMainLooper())
            .setEncoderFactory(encoder).setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    result.complete(true)
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    Log.w("PreviewProxies", "Encoder fallback: " + exportException.errorCodeName)
                    result.complete(false)
                }
            }).build()
        try {
            transformer.start(item, file.absolutePath)
            return withTimeoutOrNull(180_000L) { result.await() } ?: false
        } finally {
            if (!result.isCompleted) transformer.cancel()
        }
    }
}
