package com.yourorg.appname.core.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Output resolution presets for hardware MP4 export. */
enum class ExportPreset(
    val shortEdgePx: Int,
    val label: String,
) {
    HD_720P(720, "720P"),
    FHD_1080P(1080, "1080P"),
}

/** State emitted by [ExportManager] during hardware MP4 export. */
sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progressPercent: Int) : ExportState
    data class Success(val displayName: String, val contentUri: String) : ExportState
    data class Error(val message: String) : ExportState
}

/**
 * Hardware-accelerated H.264/AAC MP4 exporter wrapping Media3 [Transformer].
 *
 * Exports to a temp file in `cacheDir/exports/`, then publishes the completed
 * video to `MediaStore` under `Movies/APP_NAME/` (API 29+) or app-external
 * Movies storage (API 26-28).
 */
@OptIn(UnstableApi::class)
class ExportManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeTransformer: Transformer? = null
    private var activeTempFile: File? = null
    private var progressJob: Job? = null
    private val progressHolder = ProgressHolder()

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    fun startExport(
        project: Project,
        preset: ExportPreset,
        compiler: CompositionCompiler = CompositionCompiler(),
        overlayBitmapCache: OverlayBitmapCache? = null,
        fontRegistry: FontRegistry? = null,
    ) {
        if (_state.value is ExportState.Exporting) {
            cancel()
        }

        val composition = compiler.compile(
            project = project,
            targetShortEdgePx = preset.shortEdgePx,
            liveAdjustmentLookup = null,
            overlayBitmapCache = overlayBitmapCache,
            fontRegistry = fontRegistry,
        )
        if (composition == null) {
            _state.value = ExportState.Error("Add at least one video clip before exporting")
            return
        }

        val exportsDir = File(appContext.cacheDir, EXPORTS_DIR_NAME)
        if (!exportsDir.exists() && !exportsDir.mkdirs()) {
            _state.value = ExportState.Error("Could not create temporary export folder")
            return
        }

        val timestamp = System.currentTimeMillis()
        val displayName = "${sanitizeFileName(project.name)}_${preset.label}_$timestamp.mp4"
        val tempFile = File(exportsDir, "tmp_$timestamp.mp4")
        activeTempFile = tempFile
        _state.value = ExportState.Exporting(progressPercent = 0)

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                stopProgressPolling()
                activeTransformer = null
                mainScope.launch {
                    val published = withContext(Dispatchers.IO) {
                        publishToGallery(tempFile, displayName)
                    }
                    cleanupTempFile(tempFile)
                    activeTempFile = null
                    if (published != null) {
                        _state.value = ExportState.Success(
                            displayName = displayName,
                            contentUri = published.toString(),
                        )
                    } else {
                        _state.value = ExportState.Error("Export finished, but saving to Movies failed")
                    }
                }
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException,
            ) {
                stopProgressPolling()
                activeTransformer = null
                cleanupTempFile(tempFile)
                activeTempFile = null
                _state.value = ExportState.Error(
                    exportException.localizedMessage ?: "Export failed (${exportException.errorCodeName})",
                )
            }
        }

        val transformer = Transformer.Builder(appContext)
            .setLooper(Looper.getMainLooper())
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(listener)
            .build()

        activeTransformer = transformer
        try {
            transformer.start(composition, tempFile.absolutePath)
            startProgressPolling(transformer)
        } catch (e: Exception) {
            stopProgressPolling()
            activeTransformer = null
            cleanupTempFile(tempFile)
            activeTempFile = null
            _state.value = ExportState.Error(e.localizedMessage ?: "Failed to start export")
        }
    }

    fun cancel() {
        stopProgressPolling()
        val transformer = activeTransformer
        activeTransformer = null
        val tempFile = activeTempFile
        activeTempFile = null

        runCatching { transformer?.cancel() }
        cleanupTempFile(tempFile)
        _state.value = ExportState.Idle
    }

    fun reset() {
        if (_state.value !is ExportState.Exporting) {
            _state.value = ExportState.Idle
        }
    }

    fun release() {
        if (_state.value is ExportState.Exporting) {
            cancel()
        } else {
            stopProgressPolling()
            cleanupTempFile(activeTempFile)
            activeTempFile = null
        }
        mainScope.cancel()
    }

    private fun startProgressPolling(transformer: Transformer) {
        stopProgressPolling()
        progressJob = mainScope.launch {
            while (isActive && activeTransformer === transformer) {
                val stateCode = transformer.getProgress(progressHolder)
                if (stateCode == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _state.value = ExportState.Exporting(progressHolder.progress.coerceIn(0, 100))
                }
                delay(PROGRESS_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun publishToGallery(sourceFile: File, displayName: String): Uri? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/$GALLERY_SUBDIR",
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                val out = resolver.openOutputStream(itemUri) ?: error("Could not open output stream")
                out.use { dst ->
                    FileInputStream(sourceFile).use { src ->
                        src.copyTo(dst)
                    }
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
                itemUri
            } catch (_: Exception) {
                runCatching { resolver.delete(itemUri, null, null) }
                null
            }
        } else {
            val baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: return null
            val targetDir = File(baseDir, GALLERY_SUBDIR)
            if (!targetDir.exists() && !targetDir.mkdirs()) return null
            val destFile = File(targetDir, displayName)
            try {
                FileInputStream(sourceFile).use { src ->
                    FileOutputStream(destFile).use { dst ->
                        src.copyTo(dst)
                        dst.flush()
                        dst.fd.sync()
                    }
                }
                Uri.fromFile(destFile)
            } catch (_: Exception) {
                destFile.delete()
                null
            }
        }
    }

    private fun cleanupTempFile(file: File?) {
        if (file != null && file.exists()) {
            runCatching { file.delete() }
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(32)
        return cleaned.ifBlank { "APP_NAME" }
    }

    companion object {
        private const val EXPORTS_DIR_NAME = "exports"
        private const val GALLERY_SUBDIR = "APP_NAME"
        private const val PROGRESS_POLL_INTERVAL_MS = 100L
    }
}
