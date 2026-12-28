package com.yourorg.appname.core.lyrics

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Manages local Whisper GGML model files inside `filesDir/models/`.
 *
 * Supports:
 * 1. Auto-extracting a bundled `assets/models/ggml-small-q5_1.bin` asset if present.
 * 2. 100% offline import of any local `.bin` model via Android `OpenDocument`.
 * 3. Optional, user-triggered one-time HTTPS download of `ggml-small-q5_1.bin`.
 */
class WhisperModelManager(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val modelsDir: File
        get() = File(context.filesDir, MODELS_DIR_NAME)

    suspend fun getReadyModelFile(): File? = withContext(ioDispatcher) {
        val dir = modelsDir
        val preferred = File(dir, DEFAULT_MODEL_NAME)
        if (isValidModelFile(preferred)) return@withContext preferred

        // Auto-extract bundled asset once if present in APK
        val extracted = extractBundledAssetIfPresent(preferred)
        if (extracted != null && isValidModelFile(extracted)) return@withContext extracted

        if (dir.exists() && dir.isDirectory) {
            val anyModel = dir.listFiles { f ->
                f.isFile && f.name.endsWith(".bin", ignoreCase = true) && isValidModelFile(f)
            }?.sortedBy { it.name }?.firstOrNull()
            if (anyModel != null) return@withContext anyModel
        }
        null
    }

    suspend fun importLocalModel(
        uri: Uri,
        displayName: String? = null,
    ): File = withContext(ioDispatcher) {
        val dir = ensureModelsDir()
        val safeName = sanitizeModelName(displayName ?: DEFAULT_MODEL_NAME)
        val destFile = File(dir, safeName)
        val tempFile = File(dir, "$safeName.tmp")

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open selected model file")
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = src.read(buffer)
                        if (read < 0) break
                        dst.write(buffer, 0, read)
                    }
                    dst.flush()
                    dst.fd.sync()
                }
            }
            if (!isValidModelFile(tempFile)) {
                error("Selected file is too small to be a valid Whisper model")
            }
            replaceAtomically(tempFile, destFile)
            destFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    suspend fun downloadSmallModel(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = withContext(ioDispatcher) {
        val dir = ensureModelsDir()
        val destFile = File(dir, DEFAULT_MODEL_NAME)
        val tempFile = File(dir, "$DEFAULT_MODEL_NAME.tmp")

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(SMALL_MODEL_URL).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 30_000
                requestMethod = "GET"
            }
            connection.connect()
            val code = connection.responseCode
            if (code !in 200..299) {
                error("Download failed (HTTP $code)")
            }

            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L

            connection.inputStream.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = src.read(buffer)
                        if (read < 0) break
                        dst.write(buffer, 0, read)
                        downloadedBytes += read
                        onProgress(downloadedBytes, totalBytes)
                    }
                    dst.flush()
                    dst.fd.sync()
                }
            }
            if (!isValidModelFile(tempFile)) {
                error("Downloaded model file appears incomplete")
            }
            replaceAtomically(tempFile, destFile)
            destFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    private fun extractBundledAssetIfPresent(destFile: File): File? {
        val assetPath = "$MODELS_DIR_NAME/$DEFAULT_MODEL_NAME"
        return runCatching {
            val dir = ensureModelsDir()
            val tempFile = File(dir, "$DEFAULT_MODEL_NAME.tmp")
            context.assets.open(assetPath).use { src ->
                FileOutputStream(tempFile).use { dst ->
                    src.copyTo(dst)
                    dst.flush()
                    dst.fd.sync()
                }
            }
            replaceAtomically(tempFile, destFile)
            destFile
        }.getOrNull()
    }

    private fun ensureModelsDir(): File {
        val dir = modelsDir
        if (!dir.exists() && !dir.mkdirs()) {
            error("Failed to create models directory: ${dir.absolutePath}")
        }
        return dir
    }

    private fun isValidModelFile(file: File): Boolean =
        file.exists() && file.isFile && file.length() >= MIN_MODEL_SIZE_BYTES

    private fun replaceAtomically(tempFile: File, destFile: File) {
        if (destFile.exists()) destFile.delete()
        if (!tempFile.renameTo(destFile)) {
            error("Failed to move model file into place")
        }
    }

    private fun sanitizeModelName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9._-]+"), "_")
        val withExt = if (cleaned.endsWith(".bin", ignoreCase = true)) cleaned else "$cleaned.bin"
        return withExt.ifBlank { DEFAULT_MODEL_NAME }
    }

    companion object {
        const val DEFAULT_MODEL_NAME = "ggml-small-q5_1.bin"
        private const val MODELS_DIR_NAME = "models"
        private const val SMALL_MODEL_URL =
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin"
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val MIN_MODEL_SIZE_BYTES = 1024L * 1024L // 1 MB sanity floor
    }
}
