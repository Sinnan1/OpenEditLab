package com.yourorg.appname.core.overlays

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import kotlin.math.max

/**
 * Memory-bounded [LruCache] for decoded overlay bitmaps with power-of-two downsampling
 * and EXIF orientation correction so high-resolution photos never cause OOMs.
 */
class OverlayBitmapCache(
    context: Context,
    private val maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
    maxCacheBytes: Int = DEFAULT_MAX_CACHE_BYTES,
) {
    private val appContext = context.applicationContext

    private val cache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Returns the cached bitmap for [sourceUri], decoding synchronously if needed. */
    fun getOrDecode(sourceUri: String): Bitmap? {
        synchronized(cache) {
            val cached = cache.get(sourceUri)
            if (cached != null && !cached.isRecycled) {
                return cached
            }
        }
        val decoded = decodeDownsampled(sourceUri) ?: return null
        synchronized(cache) {
            cache.put(sourceUri, decoded)
        }
        return decoded
    }

    /** Pre-warms the bitmap cache on [ioDispatcher] so the first rendered frame never stalls. */
    suspend fun preload(
        sourceUri: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Bitmap? = withContext(ioDispatcher) {
        getOrDecode(sourceUri)
    }

    fun getAspectRatio(sourceUri: String): Float? {
        val bitmap = getOrDecode(sourceUri) ?: return null
        if (bitmap.height <= 0) return null
        return bitmap.width.toFloat() / bitmap.height.toFloat()
    }

    fun evictAll() {
        synchronized(cache) {
            cache.evictAll()
        }
    }

    private fun decodeDownsampled(sourceUri: String): Bitmap? {
        val uri = runCatching { Uri.parse(sourceUri) }.getOrNull() ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawBitmap = openStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            val exifOrientation = openStream(uri)?.use { stream ->
                runCatching {
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL

            applyExifOrientation(rawBitmap, exifOrientation)
        } catch (_: Exception) {
            null
        }
    }

    private fun openStream(uri: Uri): InputStream? =
        runCatching { appContext.contentResolver.openInputStream(uri) }.getOrNull()

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val transformed = Bitmap.createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                matrix,
                true,
            )
            if (transformed !== bitmap) {
                bitmap.recycle()
            }
            transformed
        }.getOrDefault(bitmap)
    }

    companion object {
        const val DEFAULT_MAX_DIMENSION_PX: Int = 1280
        const val DEFAULT_MAX_CACHE_BYTES: Int = 24 * 1024 * 1024

        internal fun computeInSampleSize(
            width: Int,
            height: Int,
            maxDimensionPx: Int,
        ): Int {
            var sampleSize = 1
            val largest = max(width, height)
            if (largest > maxDimensionPx && maxDimensionPx > 0) {
                while ((largest / (sampleSize * 2)) >= maxDimensionPx) {
                    sampleSize *= 2
                }
            }
            return sampleSize
        }
    }
}
