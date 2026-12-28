package com.yourorg.appname.core.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Safely preserves read access to picked video URIs.
 *
 * Attempts [android.content.ContentResolver.takePersistableUriPermission] first;
 * if the source provider does not allow persistable grants (common with the
 * Android Photo Picker), copies the video into app-private project storage.
 */
object MediaUriHelper {
    private const val PROJECTS_DIR_NAME = "projects"
    private const val MEDIA_DIR_NAME = "media"

    suspend fun importVideoUri(
        context: Context,
        projectId: String,
        clipId: String,
        sourceUri: Uri,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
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

        // Fallback: copy into filesDir/projects/<projectId>/media/<clipId>.mp4
        val mediaDir = File(context.filesDir, "$PROJECTS_DIR_NAME/$projectId/$MEDIA_DIR_NAME")
        if (!mediaDir.exists() && !mediaDir.mkdirs()) {
            return@withContext null
        }
        val destFile = File(mediaDir, "$clipId.mp4")
        val tempFile = File(mediaDir, "$clipId.mp4.tmp")

        return@withContext try {
            val input = context.contentResolver.openInputStream(sourceUri) ?: return@withContext null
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
                tempFile.delete()
                null
            }
        } catch (_: Exception) {
            tempFile.delete()
            null
        }
    }
}
