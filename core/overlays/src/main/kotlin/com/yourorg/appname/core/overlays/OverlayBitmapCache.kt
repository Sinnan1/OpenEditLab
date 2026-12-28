package com.yourorg.appname.core.overlays

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Memory-bounded [LruCache] for decoded overlay bitmaps with strict downsampling
 * (`<= maxDimensionPx`) and EXIF orientation correction so high-resolution photos
 * never cause OOMs or exceed the LRU cache budget.
 */
class OverlayBitmapCache(
    context: Context,
    private val maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
    maxCacheBytes: Int = DEFAULT_MAX_CACHE_BYTES,
) {
    internal val appContext = context.applicationContext

    private val cache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Returns the cached bitmap for [sourceUri], decoding synchronously if needed. */
    fun getOrDecode(sourceUri: String): Bitmap? {
        if (sourceUri.isBlank()) return null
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

    /**
     * Returns a non-zero identity token if [sourceUri] currently has a live cached bitmap,
     * or `0` if not yet loaded/evicted. Used to keep frame signatures honest.
     */
    fun getCachedToken(sourceUri: String): Int {
        synchronized(cache) {
            val cached = cache.get(sourceUri)
            if (cached == null || cached.isRecycled) return 0
            return computeBitmapToken(cached)
        }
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
        val localFile = resolveLocalFile(sourceUri)
        val uri = if (localFile == null) {
            runCatching { Uri.parse(sourceUri) }.getOrNull()
        } else {
            null
        }
        if (localFile == null && uri == null) {
            Log.w(TAG, "Invalid overlay image URI: $sourceUri")
            return null
        }

        return try {
            if (localFile != null && (!localFile.exists() || !localFile.canRead())) {
                Log.w(TAG, "Overlay image file missing or unreadable: ${localFile.absolutePath}")
                return null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val openedBounds = openStream(localFile, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
                true
            } ?: false
            if (!openedBounds) {
                Log.w(TAG, "Could not open overlay image stream for bounds: $sourceUri")
                return null
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Log.w(
                    TAG,
                    "Invalid overlay image bounds (${bounds.outWidth}x${bounds.outHeight}) for $sourceUri",
                )
                return null
            }

            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawBitmap = openStream(localFile, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }
            if (rawBitmap == null) {
                Log.w(TAG, "BitmapFactory returned null for overlay image: $sourceUri (sample=$sampleSize)")
                return null
            }

            val exifOrientation = readExifOrientation(localFile, uri)
            val oriented = applyExifOrientation(rawBitmap, exifOrientation)
            val scaled = ensureMaxDimension(oriented, maxDimensionPx)
            val finalBitmap = if (scaled.config != Bitmap.Config.ARGB_8888) {
                val copy = scaled.copy(Bitmap.Config.ARGB_8888, false)
                if (copy != null && copy !== scaled) {
                    scaled.recycle()
                    copy
                } else {
                    scaled
                }
            } else {
                scaled
            }
            Log.d(
                TAG,
                "Decoded overlay $sourceUri: ${bounds.outWidth}x${bounds.outHeight} -> ${finalBitmap.width}x${finalBitmap.height} (sample=$sampleSize, exif=$exifOrientation)",
            )
            finalBitmap
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode overlay image $sourceUri: ${e.message}", e)
            null
        }
    }

    private fun resolveLocalFile(sourceUri: String): File? {
        if (sourceUri.startsWith("file://", ignoreCase = true)) {
            val parsed = runCatching { Uri.parse(sourceUri) }.getOrNull()
            val path = parsed?.path
            if (!path.isNullOrBlank()) return File(path)
        }
        if (sourceUri.startsWith("/")) {
            return File(sourceUri)
        }
        return null
    }

    private fun openStream(localFile: File?, uri: Uri?): InputStream? {
        if (localFile != null) {
            return runCatching { FileInputStream(localFile) }
                .onFailure { Log.w(TAG, "FileInputStream failed for ${localFile.absolutePath}: ${it.message}") }
                .getOrNull()
        }
        if (uri != null) {
            return runCatching { appContext.contentResolver.openInputStream(uri) }
                .onFailure { Log.w(TAG, "contentResolver.openInputStream failed for $uri: ${it.message}") }
                .getOrNull()
        }
        return null
    }

    private fun readExifOrientation(localFile: File?, uri: Uri?): Int {
        return try {
            if (localFile != null) {
                ExifInterface(localFile.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } else if (uri != null) {
                openStream(null, uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } else {
                ExifInterface.ORIENTATION_NORMAL
            }
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun ensureMaxDimension(bitmap: Bitmap, maxDim: Int): Bitmap {
        if (maxDim <= 0) return bitmap
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return runCatching {
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
            }
            scaled
        }.getOrDefault(bitmap)
    }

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
        private const val TAG = "OverlayBitmapCache"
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

        internal fun computeBitmapToken(bitmap: Bitmap): Int {
            val identity = System.identityHashCode(bitmap)
            return if (identity == 0) 1 else identity
        }
    }
}
