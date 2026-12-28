package com.yourorg.appname.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.inspector.frame.FrameExtractor
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/** Cache key for quantized filmstrip thumbnail frames. */
data class ThumbnailCacheKey(
    val sourceUri: String,
    val timestampBucketUs: Long,
    val targetHeightPx: Int,
)

/** Extracts and caches downscaled video frames for timeline filmstrips. */
interface ThumbnailExtractor {
    suspend fun getThumbnail(
        sourceUri: String,
        timestampUs: Long,
        targetHeightPx: Int = DEFAULT_THUMBNAIL_HEIGHT_PX,
    ): Bitmap?

    fun release()

    companion object {
        const val DEFAULT_THUMBNAIL_HEIGHT_PX = 120
        const val TIMESTAMP_BUCKET_US = 500_000L

        fun quantizeTimestampUs(timestampUs: Long): Long {
            val safe = timestampUs.coerceAtLeast(0L)
            return ((safe + TIMESTAMP_BUCKET_US / 2L) / TIMESTAMP_BUCKET_US) * TIMESTAMP_BUCKET_US
        }
    }
}

/**
 * [ThumbnailExtractor] backed by Media3 [FrameExtractor] with an automatic
 * [MediaMetadataRetriever] fallback, 24 MB byte-bounded [LruCache], 500ms
 * timestamp bucketing, in-flight request deduplication, and bounded IO parallelism.
 */
@OptIn(UnstableApi::class)
class AndroidThumbnailExtractor(
    context: Context,
) : ThumbnailExtractor {

    private val appContext = context.applicationContext
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(MAX_PARALLEL_DECODES)
    private val extractorScope = CoroutineScope(SupervisorJob() + decodeDispatcher)

    private val memoryCache = object : LruCache<ThumbnailCacheKey, Bitmap>(CACHE_MAX_BYTES) {
        override fun sizeOf(key: ThumbnailCacheKey, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1)
    }

    private val inFlightMutex = Mutex()
    private val inFlight = HashMap<ThumbnailCacheKey, Deferred<Bitmap?>>()

    private val frameExtractorsLock = Any()
    private val frameExtractors = object : LinkedHashMap<Pair<String, Int>, FrameExtractor>(
        MAX_OPEN_EXTRACTORS,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<String, Int>, FrameExtractor>?,
        ): Boolean {
            if (size > MAX_OPEN_EXTRACTORS) {
                eldest?.value?.let { extractor -> runCatching { extractor.close() } }
                return true
            }
            return false
        }
    }

    @Volatile
    private var isReleased = false

    override suspend fun getThumbnail(
        sourceUri: String,
        timestampUs: Long,
        targetHeightPx: Int,
    ): Bitmap? {
        if (isReleased || sourceUri.isBlank() || targetHeightPx <= 0) return null

        val key = ThumbnailCacheKey(
            sourceUri = sourceUri,
            timestampBucketUs = ThumbnailExtractor.quantizeTimestampUs(timestampUs),
            targetHeightPx = targetHeightPx,
        )

        synchronized(memoryCache) {
            memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        val deferred = inFlightMutex.withLock {
            if (isReleased) return null
            synchronized(memoryCache) {
                memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
            }
            inFlight[key] ?: extractorScope.async {
                try {
                    if (isReleased) return@async null
                    val bitmap = extractFrame(key)
                    if (!isReleased && bitmap != null && !bitmap.isRecycled) {
                        synchronized(memoryCache) {
                            memoryCache.put(key, bitmap)
                        }
                    }
                    bitmap
                } finally {
                    withContext(NonCancellable) {
                        inFlightMutex.withLock {
                            inFlight.remove(key)
                        }
                    }
                }
            }.also { created ->
                inFlight[key] = created
            }
        }

        return runCatching { deferred.await() }.getOrNull()
    }

    override fun release() {
        if (isReleased) return
        isReleased = true
        extractorScope.cancel()
        val toClose = synchronized(frameExtractorsLock) {
            val snapshot = frameExtractors.values.toList()
            frameExtractors.clear()
            snapshot
        }
        toClose.forEach { extractor -> runCatching { extractor.close() } }
        synchronized(memoryCache) {
            memoryCache.evictAll()
        }
    }

    private suspend fun extractFrame(key: ThumbnailCacheKey): Bitmap? {
        val frameExtractorResult = runCatching {
            withTimeoutOrNull(FRAME_EXTRACTOR_TIMEOUT_MS) {
                extractWithFrameExtractor(
                    sourceUri = key.sourceUri,
                    timestampUs = key.timestampBucketUs,
                    targetHeightPx = key.targetHeightPx,
                )
            }
        }.getOrNull()

        if (frameExtractorResult != null && !frameExtractorResult.isRecycled) {
            return frameExtractorResult
        }

        return extractWithMetadataRetriever(
            sourceUri = key.sourceUri,
            timestampUs = key.timestampBucketUs,
            targetHeightPx = key.targetHeightPx,
        )
    }

    private suspend fun extractWithFrameExtractor(
        sourceUri: String,
        timestampUs: Long,
        targetHeightPx: Int,
    ): Bitmap? {
        val extractor = getOrCreateFrameExtractor(sourceUri, targetHeightPx) ?: return null
        val positionMs = timestampUs / 1_000L
        val frame = extractor.getFrame(positionMs).awaitResult()
        return frame.bitmap.takeIf { !it.isRecycled }
    }

    private fun getOrCreateFrameExtractor(
        sourceUri: String,
        targetHeightPx: Int,
    ): FrameExtractor? {
        if (isReleased) return null
        val cacheKey = sourceUri to targetHeightPx
        synchronized(frameExtractorsLock) {
            frameExtractors[cacheKey]?.let { return it }
        }

        val mediaItem = MediaItem.Builder()
            .setUri(sourceUri)
            .build()

        val created = runCatching {
            FrameExtractor.Builder(appContext, mediaItem)
                .setEffects(listOf(Presentation.createForHeight(targetHeightPx)))
                .setSeekParameters(SeekParameters.CLOSEST_SYNC)
                .build()
        }.getOrNull() ?: return null

        val duplicateOrReleased = synchronized(frameExtractorsLock) {
            if (isReleased) {
                true
            } else {
                val existing = frameExtractors[cacheKey]
                if (existing != null) {
                    return existing.also { runCatching { created.close() } }
                }
                frameExtractors[cacheKey] = created
                false
            }
        }
        if (duplicateOrReleased) {
            runCatching { created.close() }
            return null
        }
        return created
    }

    private fun extractWithMetadataRetriever(
        sourceUri: String,
        timestampUs: Long,
        targetHeightPx: Int,
    ): Bitmap? {
        val uri = runCatching { Uri.parse(sourceUri) }.getOrNull() ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val rawWidth = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
            )?.toIntOrNull() ?: 0
            val rawHeight = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
            )?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0

            val (displayW, displayH) = if (rotation == 90 || rotation == 270) {
                rawHeight to rawWidth
            } else {
                rawWidth to rawHeight
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && displayW > 0 && displayH > 0) {
                val scale = targetHeightPx.toFloat() / displayH.toFloat()
                val targetW = (displayW * scale).roundToInt().coerceAtLeast(1)
                retriever.getScaledFrameAtTime(
                    timestampUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetW,
                    targetHeightPx,
                )
            } else {
                val full = retriever.getFrameAtTime(
                    timestampUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: return null
                scaleToHeight(full, targetHeightPx)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleToHeight(source: Bitmap, targetHeightPx: Int): Bitmap {
        if (source.height <= targetHeightPx || source.height <= 0) return source
        val scale = targetHeightPx.toFloat() / source.height.toFloat()
        val targetWidth = (source.width * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeightPx, true)
        if (scaled !== source) {
            source.recycle()
        }
        return scaled
    }

    private suspend fun <T> ListenableFuture<T>.awaitResult(): T =
        suspendCancellableCoroutine { cont ->
            addListener(
                {
                    try {
                        cont.resume(get())
                    } catch (e: Exception) {
                        cont.resumeWithException(e.cause ?: e)
                    }
                },
                MoreExecutors.directExecutor(),
            )
            cont.invokeOnCancellation {
                cancel(true)
            }
        }

    companion object {
        private const val CACHE_MAX_BYTES = 24 * 1024 * 1024 // 24 MB
        private const val MAX_PARALLEL_DECODES = 2
        private const val MAX_OPEN_EXTRACTORS = 3
        private const val FRAME_EXTRACTOR_TIMEOUT_MS = 5_000L
    }
}
