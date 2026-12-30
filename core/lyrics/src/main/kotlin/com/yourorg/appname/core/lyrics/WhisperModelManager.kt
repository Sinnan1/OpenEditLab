package com.yourorg.appname.core.lyrics

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
 * Manages local Whisper GGML `.bin` model files inside `filesDir/models/`.
 *
 * Supports multi-tier downloads (Tiny / Base / Small), 100% offline `.bin` import,
 * optional bundled asset extraction, active-model persistence, and safe deletion.
 */
class WhisperModelManager private constructor(
    private val modelsDirProvider: () -> File,
    private val preferences: WhisperPreferences,
    private val openAssetStream: ((String) -> java.io.InputStream)?,
    private val openContentStream: ((Uri) -> java.io.InputStream?)?,
    private val ioDispatcher: CoroutineDispatcher,
    private val minValidSizeBytes: Long,
    private val sourceName: (Uri) -> String? = { null },
) {
    constructor(
        context: Context,
        preferences: WhisperPreferences = SharedPrefsWhisperPreferences(context),
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        modelsDirProvider = { File(context.applicationContext.filesDir, MODELS_DIR_NAME) },
        preferences = preferences,
        openAssetStream = { path -> context.applicationContext.assets.open(path) },
        openContentStream = { uri -> context.applicationContext.contentResolver.openInputStream(uri) },
        ioDispatcher = ioDispatcher,
        minValidSizeBytes = MIN_MODEL_SIZE_BYTES,
        sourceName = { uri ->
            context.applicationContext.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        },
    )

    suspend fun listInstalledModels(): List<InstalledWhisperModel> = withContext(ioDispatcher) {
        val dir = modelsDirProvider()
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()

        val validFiles = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".bin", ignoreCase = true) && isValidModelFile(file)
        }?.toList().orEmpty()
        if (validFiles.isEmpty()) return@withContext emptyList()

        val activeName = resolveActiveFileName(validFiles)
        validFiles
            .sortedWith(
                compareByDescending<File> { WhisperModelTier.fromFileName(it.name)?.qualityRank ?: 0 }
                    .thenBy { it.name.lowercase() },
            )
            .map { file ->
                val tier = WhisperModelTier.fromFileName(file.name)
                InstalledWhisperModel(
                    fileName = file.name,
                    displayName = tier?.displayName ?: file.name.removeSuffix(".bin"),
                    sizeBytes = file.length(),
                    tier = tier,
                    isActive = file.name == activeName,
                )
            }
    }

    suspend fun getActiveModelFile(): File? = withContext(ioDispatcher) {
        val dir = modelsDirProvider()

        val persistedName = preferences.activeModelFileName
        if (persistedName != null && isSafeFileName(persistedName)) {
            val candidate = File(dir, persistedName)
            if (isValidModelFile(candidate)) return@withContext candidate
        }

        // Check installed valid models (highest quality first)
        val installed = listValidModelFiles(dir)
        if (installed.isNotEmpty()) {
            val best = pickBestModel(installed)
            preferences.activeModelFileName = best.name
            return@withContext best
        }

        // Auto-extract bundled asset once if present in APK
        val preferred = File(dir, DEFAULT_MODEL_NAME)
        val extracted = extractBundledAssetIfPresent(preferred)
        if (extracted != null && isValidModelFile(extracted)) {
            preferences.activeModelFileName = extracted.name
            return@withContext extracted
        }

        null
    }

    suspend fun getReadyModelFile(): File? = getActiveModelFile()

    suspend fun setActiveModel(fileName: String): Boolean = withContext(ioDispatcher) {
        if (!isSafeFileName(fileName)) return@withContext false
        val target = File(modelsDirProvider(), fileName)
        if (!isValidModelFile(target)) return@withContext false
        preferences.activeModelFileName = target.name
        true
    }

    suspend fun deleteModel(fileName: String): Boolean = withContext(ioDispatcher) {
        if (!isSafeFileName(fileName)) return@withContext false
        val dir = modelsDirProvider()
        val target = File(dir, fileName)
        if (!target.exists() || !target.isFile) return@withContext false

        val deleted = target.delete()
        if (deleted && preferences.activeModelFileName == fileName) {
            val remaining = listValidModelFiles(dir)
            preferences.activeModelFileName = if (remaining.isNotEmpty()) {
                pickBestModel(remaining).name
            } else {
                null
            }
        }
        deleted
    }

    suspend fun importLocalModel(
        uri: Uri,
        displayName: String? = null,
    ): File = withContext(ioDispatcher) {
        val streamProvider = openContentStream ?: error("ContentResolver unavailable")
        val dir = ensureModelsDir()
        val safeName = importedModelName(displayName) { runCatching { sourceName(uri) }.getOrNull() }
        val destFile = File(dir, safeName)
        val tempFile = File(dir, "$safeName.tmp")

        try {
            val input = streamProvider(uri) ?: error("Could not open selected model file")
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
            preferences.activeModelFileName = destFile.name
            destFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    suspend fun downloadModel(
        tier: WhisperModelTier,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = withContext(ioDispatcher) {
        val dir = ensureModelsDir()
        val destFile = File(dir, tier.fileName)
        val tempFile = File(dir, "${tier.fileName}.tmp")

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(tier.url).openConnection() as HttpURLConnection).apply {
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
            if (preferences.activeModelFileName == null) {
                preferences.activeModelFileName = destFile.name
            }
            destFile
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadSmallModel(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = downloadModel(WhisperModelTier.SMALL_Q5_1, onProgress)

    private fun resolveActiveFileName(validFiles: List<File>): String {
        val persisted = preferences.activeModelFileName
        if (persisted != null && validFiles.any { it.name == persisted }) {
            return persisted
        }
        val best = pickBestModel(validFiles)
        preferences.activeModelFileName = best.name
        return best.name
    }

    private fun listValidModelFiles(dir: File): List<File> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles { file ->
            file.isFile && file.name.endsWith(".bin", ignoreCase = true) && isValidModelFile(file)
        }?.toList().orEmpty()
    }

    private fun pickBestModel(files: List<File>): File =
        files.sortedWith(
            compareByDescending<File> { WhisperModelTier.fromFileName(it.name)?.qualityRank ?: 0 }
                .thenBy { it.name.lowercase() },
        ).first()

    private fun extractBundledAssetIfPresent(destFile: File): File? {
        val opener = openAssetStream ?: return null
        val assetPath = "$MODELS_DIR_NAME/$DEFAULT_MODEL_NAME"
        return runCatching {
            val dir = ensureModelsDir()
            val tempFile = File(dir, "$DEFAULT_MODEL_NAME.tmp")
            opener(assetPath).use { src ->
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
        val dir = modelsDirProvider()
        if (!dir.exists() && !dir.mkdirs()) {
            error("Failed to create models directory: ${dir.absolutePath}")
        }
        return dir
    }

    private fun isValidModelFile(file: File): Boolean =
        file.exists() && file.isFile && file.length() >= minValidSizeBytes

    private fun isSafeFileName(fileName: String): Boolean =
        fileName.isNotBlank() &&
            !fileName.contains('/') &&
            !fileName.contains('\\') &&
            fileName != "." &&
            fileName != ".."

    private fun replaceAtomically(tempFile: File, destFile: File) {
        if (destFile.exists()) destFile.delete()
        if (!tempFile.renameTo(destFile)) {
            error("Failed to move model file into place")
        }
    }

    internal fun importedModelName(displayName: String?, lookup: () -> String?): String {
        val raw = displayName?.takeIf { it.isNotBlank() } ?: lookup()
        // Unknown document names must never replace the bundled Small tier.
        if (raw.isNullOrBlank()) return "import-${java.util.UUID.randomUUID()}.bin"
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9._-]+"), "_")
        return if (cleaned.endsWith(".bin", ignoreCase = true)) cleaned else "$cleaned.bin"
    }

    companion object {
        const val DEFAULT_MODEL_NAME = "ggml-small-q5_1.bin"
        private const val MODELS_DIR_NAME = "models"
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val MIN_MODEL_SIZE_BYTES = 1024L * 1024L // 1 MB sanity floor

        internal fun forDirectoryForTest(
            modelsDir: File,
            preferences: WhisperPreferences,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            minValidSizeBytes: Long = 1L,
        ): WhisperModelManager = WhisperModelManager(
            modelsDirProvider = { modelsDir },
            preferences = preferences,
            openAssetStream = null,
            openContentStream = null,
            ioDispatcher = ioDispatcher,
            minValidSizeBytes = minValidSizeBytes,
        )
    }
}
