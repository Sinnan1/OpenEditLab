package com.yourorg.appname.core.engine

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Extracted technical metadata for an imported video clip. */
data class VideoClipMetadata(
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val hasAudio: Boolean,
)

/** Extracted technical metadata for an imported audio clip. */
data class AudioClipMetadata(
    val durationUs: Long,
    val displayName: String,
)

/** Abstraction for reading video/audio metadata so ViewModels remain JVM unit-testable. */
interface MediaMetadataReader {
    suspend fun readVideoMetadata(uriString: String): VideoClipMetadata?
    suspend fun readAudioMetadata(uriString: String): AudioClipMetadata? = null
}

/** [MediaMetadataReader] backed by Android's [MediaMetadataRetriever] on [Dispatchers.IO]. */
class AndroidMediaMetadataReader(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MediaMetadataReader {

    override suspend fun readVideoMetadata(uriString: String): VideoClipMetadata? =
        withContext(ioDispatcher) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: return@withContext null
                if (durationMs <= 0L) return@withContext null

                val width = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                )?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
                )?.toIntOrNull() ?: 0
                val rotation = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
                )?.toIntOrNull() ?: 0
                val hasAudio = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO,
                )?.equals("yes", ignoreCase = true) == true

                VideoClipMetadata(
                    durationUs = durationMs * 1_000L,
                    width = width,
                    height = height,
                    rotationDegrees = rotation,
                    hasAudio = hasAudio,
                )
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    override suspend fun readAudioMetadata(uriString: String): AudioClipMetadata? =
        withContext(ioDispatcher) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: return@withContext null
                if (durationMs <= 0L) return@withContext null

                val displayName = resolveDisplayName(uri)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf { it.isNotBlank() }
                    ?: "Audio"

                AudioClipMetadata(
                    durationUs = durationMs * 1_000L,
                    displayName = displayName,
                )
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val queried = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            if (!queried.isNullOrBlank()) return queried
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }
}
