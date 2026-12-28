package com.yourorg.appname.core.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Safely preserves read access to picked video, audio, and image overlay URIs.
 *
 * Attempts [android.content.ContentResolver.takePersistableUriPermission] first;
 * if the source provider does not allow persistable grants (common with the
 * Android Photo Picker), copies the media file into app-private project storage.
 */
object MediaUriHelper {
    private const val TAG = "MediaUriHelper"
    private const val PROJECTS_DIR_NAME = "projects"
    private const val MEDIA_DIR_NAME = "media"

    suspend fun importVideoUri(
        context: Context,
        projectId: String,
        clipId: String,
        sourceUri: Uri,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Uri? = persistOrCopyUri(
        context = context,
        projectId = projectId,
        fileBaseName = clipId,
        fallbackExt = "mp4",
        sourceUri = sourceUri,
        ioDispatcher = ioDispatcher,
    )

    suspend fun importAudioUri(
        context: Context,
        projectId: String,
        audioId: String,
        sourceUri: Uri,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Pair<Uri, String>? = withContext(ioDispatcher) {
        val displayName = resolveDisplayName(context, sourceUri) ?: "Audio"
        val imported = persistOrCopyUri(
            context = context,
            projectId = projectId,
            fileBaseName = "audio_$audioId",
            fallbackExt = "m4a",
            sourceUri = sourceUri,
            ioDispatcher = ioDispatcher,
        ) ?: return@withContext null
        imported to displayName
    }

    suspend fun importImageOverlayUri(
        context: Context,
        projectId: String,
        overlayId: String,
        sourceUri: Uri,
        isVideo: Boolean = false,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Pair<Uri, String>? = withContext(ioDispatcher) {
        val displayName = resolveDisplayName(context, sourceUri) ?: "Overlay"
        val imported = persistOrCopyUri(
            context = context,
            projectId = projectId,
            fileBaseName = if (isVideo) "pip_$overlayId" else "img_$overlayId",
            fallbackExt = if (isVideo) "mp4" else "png",
            sourceUri = sourceUri,
            ioDispatcher = ioDispatcher,
        ) ?: return@withContext null
        imported to displayName
    }

    private suspend fun persistOrCopyUri(
        context: Context,
        projectId: String,
        fileBaseName: String,
        fallbackExt: String,
        sourceUri: Uri,
        ioDispatcher: CoroutineDispatcher,
    ): Uri? = withContext(ioDispatcher) {
        if (sourceUri.scheme.equals("file", ignoreCase = true)) {
            return@withContext sourceUri
        }

        val persisted = try {
            context.contentResolver.takePersistableUriPermission(
                sourceUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

        if (persisted) {
            return@withContext sourceUri
        }

        val ext = resolveExtension(context, sourceUri) ?: fallbackExt
        val mediaDir = File(context.filesDir, "$PROJECTS_DIR_NAME/$projectId/$MEDIA_DIR_NAME")
        if (!mediaDir.exists() && !mediaDir.mkdirs()) {
            Log.w(TAG, "Failed to create media dir: ${mediaDir.absolutePath}")
            return@withContext null
        }
        val destFile = File(mediaDir, "$fileBaseName.$ext")
        val tempFile = File(mediaDir, "$fileBaseName.$ext.tmp")

        return@withContext try {
            val input = context.contentResolver.openInputStream(sourceUri)
            if (input == null) {
                Log.w(TAG, "openInputStream returned null for $sourceUri")
                return@withContext null
            }
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    src.copyTo(dst)
                    dst.flush()
                    dst.fd.sync()
                }
            }
            if (destFile.exists()) destFile.delete()
            if (tempFile.renameTo(destFile)) {
                Uri.fromFile(destFile)
            } else {
                Log.w(TAG, "Failed to rename ${tempFile.absolutePath} -> ${destFile.absolutePath}")
                tempFile.delete()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to copy picked media $sourceUri: ${e.message}", e)
            tempFile.delete()
            null
        }
    }

    fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val name = runCatching {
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
            if (!name.isNullOrBlank()) return name
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun resolveExtension(context: Context, uri: Uri): String? {
        val displayName = resolveDisplayName(context, uri)
        val fromName = displayName?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase()
            ?.takeIf { it.isNotBlank() && it.length <= 5 && it.all { ch -> ch.isLetterOrDigit() } }
        if (fromName != null) return fromName

        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?.lowercase()
            ?.takeIf { it.isNotBlank() }
    }
}
