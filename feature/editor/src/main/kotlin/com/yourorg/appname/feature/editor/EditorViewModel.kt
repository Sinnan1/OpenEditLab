package com.yourorg.appname.feature.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.lyrics.LyricsGenerationProgress
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.lyrics.WhisperModelTier
import com.yourorg.appname.core.model.AdjustmentParams
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.EffectNode
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.UndoRedoStack
import com.yourorg.appname.core.model.VideoClip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs

class EditorViewModel(
    private val projectId: String,
    private val projectRepository: ProjectRepository,
    private val metadataReader: MediaMetadataReader,
    private val lyricsGenerator: OfflineLyricsGenerator? = null,
    private val recommendedModelTier: WhisperModelTier = WhisperModelTier.SMALL_Q5_1,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val undoRedoStack = UndoRedoStack<Project>()
    private var autoSaveJob: Job? = null
    private var lyricsJob: Job? = null
    private var hasUnsavedChanges = false

    private val _uiState = MutableStateFlow(
        EditorUiState(
            isLoading = true,
            recommendedModelTier = recommendedModelTier,
            useDtwTiming = lyricsGenerator?.preferences?.useAccurateDtw ?: false,
        ),
    )
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    init {
        loadProject()
        refreshModelStatus()
    }

    fun refreshModelStatus() {
        val generator = lyricsGenerator ?: return
        viewModelScope.launch {
            val installed = runCatching { generator.modelManager.listInstalledModels() }
                .getOrDefault(emptyList())
            val activeName = installed.firstOrNull { it.isActive }?.fileName
                ?: runCatching { generator.modelManager.getActiveModelFile()?.name }.getOrNull()
            val refreshedList = if (installed.isEmpty() && activeName != null) {
                runCatching { generator.modelManager.listInstalledModels() }.getOrDefault(emptyList())
            } else {
                installed
            }
            val useDtw = generator.preferences.useAccurateDtw
            _uiState.update {
                it.copy(
                    installedModels = refreshedList,
                    modelReadyName = activeName,
                    useDtwTiming = useDtw,
                )
            }
        }
    }

    private fun loadProject() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { projectRepository.loadProject(projectId) }
                .onSuccess { loaded ->
                    if (loaded == null) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                project = null,
                                errorMessage = "Project not found",
                            )
                        }
                    } else {
                        undoRedoStack.push(loaded)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                project = loaded,
                                canUndo = undoRedoStack.canUndo,
                                canRedo = undoRedoStack.canRedo,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Failed to load project",
                        )
                    }
                }
        }
    }

    fun onImportVideos(uris: List<Uri>) {
        onImportVideoUris(uris.map { it.toString() })
    }

    fun onImportVideoUris(uriStrings: List<String>) {
        if (uriStrings.isEmpty()) return
        val currentProject = _uiState.value.project ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            var updated = currentProject
            var addedCount = 0
            var failedCount = 0

            for (uriString in uriStrings) {
                val metadata = runCatching { metadataReader.readVideoMetadata(uriString) }.getOrNull()
                if (metadata == null || metadata.durationUs <= 0L) {
                    failedCount++
                    continue
                }
                val clip = VideoClip(
                    id = idGenerator(),
                    sourceUri = uriString,
                    sourceDurationUs = metadata.durationUs,
                    trimStartUs = 0L,
                    trimEndUs = metadata.durationUs,
                    width = metadata.width,
                    height = metadata.height,
                    rotationDegrees = metadata.rotationDegrees,
                    hasAudio = metadata.hasAudio,
                )
                updated = TimelineOperations.appendClip(updated, clip)
                addedCount++
            }

            if (addedCount > 0) {
                val timestamped = updated.copy(updatedAtEpochMs = clockEpochMs())
                undoRedoStack.push(timestamped)
                _uiState.update {
                    it.copy(
                        project = timestamped,
                        isImporting = false,
                        canUndo = undoRedoStack.canUndo,
                        canRedo = undoRedoStack.canRedo,
                        snackbarMessage = if (failedCount > 0) {
                            "Added $addedCount clip(s); skipped $failedCount unreadable"
                        } else {
                            null
                        },
                    )
                }
                scheduleAutoSave()
            } else {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        snackbarMessage = "Could not read selected video(s)",
                    )
                }
            }
        }
    }

    fun setImporting(importing: Boolean) {
        _uiState.update { it.copy(isImporting = importing) }
    }

    fun onSelectClip(clipId: String?) {
        _uiState.update { it.copy(selectedClipId = clipId) }
    }

    fun onSelectClipAtPosition(positionUs: Long) {
        val project = _uiState.value.project ?: return
        if (project.videoClips.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Tap + to add clips first") }
            return
        }
        val match = findClipAtPosition(project, positionUs) ?: project.videoClips.lastOrNull()
        _uiState.update { it.copy(selectedClipId = match?.id) }
    }

    fun onSplitAtPosition(positionUs: Long) {
        val current = _uiState.value.project ?: return
        val newClipId = idGenerator()
        val split = TimelineOperations.splitClipAtTimelinePosition(current, positionUs, newClipId)
        if (split == current) {
            _uiState.update {
                it.copy(snackbarMessage = "Move playhead away from clip edges to split")
            }
            return
        }
        applyEdit(split, selectedClipId = newClipId)
    }

    fun onDeleteSelectedClip() {
        val current = _uiState.value.project ?: return
        val targetId = _uiState.value.selectedClipId ?: return
        val deleted = TimelineOperations.deleteClip(current, targetId)
        if (deleted == current) return
        applyEdit(deleted, selectedClipId = null)
    }

    fun onTrimClip(
        clipId: String,
        newTrimStartUs: Long,
        newTrimEndUs: Long,
    ) {
        val current = _uiState.value.project ?: return
        val trimmed = TimelineOperations.trimClip(current, clipId, newTrimStartUs, newTrimEndUs)
        if (trimmed == current) return
        applyEdit(trimmed, selectedClipId = clipId)
    }

    fun onUpdateClipAdjustments(
        clipId: String,
        adjustments: AdjustmentParams,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateClipAdjustments(current, clipId, adjustments)
        if (updated == current) return
        applyEdit(updated, selectedClipId = clipId)
    }

    fun onApplyOrToggleEffect(
        clipId: String,
        effectId: String,
        intensity: Float,
    ) {
        val current = _uiState.value.project ?: return
        val clip = current.videoClips.firstOrNull { it.id == clipId } ?: return
        val alreadyApplied = clip.effects.any { it.effectId == effectId }
        val updated = if (alreadyApplied) {
            TimelineOperations.removeClipEffect(current, clipId, effectId)
        } else {
            val node = EffectNode(
                id = idGenerator(),
                effectId = effectId,
                intensity = intensity.coerceIn(0f, 1f),
            )
            TimelineOperations.setClipEffect(current, clipId, node)
        }
        if (updated == current) return
        applyEdit(updated, selectedClipId = clipId)
    }

    fun onUpdateEffectIntensity(
        clipId: String,
        effectId: String,
        intensity: Float,
    ) {
        val current = _uiState.value.project ?: return
        val clip = current.videoClips.firstOrNull { it.id == clipId } ?: return
        val existing = clip.effects.firstOrNull { it.effectId == effectId } ?: return
        val clamped = intensity.coerceIn(0f, 1f)
        if (abs(existing.intensity - clamped) < 0.0001f) return
        val updated = TimelineOperations.setClipEffect(
            current,
            clipId,
            existing.copy(intensity = clamped),
        )
        if (updated == current) return
        applyEdit(updated, selectedClipId = clipId)
    }

    fun onRemoveEffect(
        clipId: String,
        effectId: String,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.removeClipEffect(current, clipId, effectId)
        if (updated == current) return
        applyEdit(updated, selectedClipId = clipId)
    }

    fun onClearClipEffects(clipId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.clearClipEffects(current, clipId)
        if (updated == current) return
        applyEdit(updated, selectedClipId = clipId)
    }

    fun onToggleExportPreset() {
        _uiState.update { state ->
            val next = if (state.exportPreset == ExportPreset.FHD_1080P) {
                ExportPreset.HD_720P
            } else {
                ExportPreset.FHD_1080P
            }
            state.copy(exportPreset = next)
        }
    }

    fun onSelectLanguage(code: String) {
        _uiState.update { it.copy(selectedLanguageCode = code) }
    }

    fun onToggleUseDtwTiming() {
        val next = !_uiState.value.useDtwTiming
        lyricsGenerator?.preferences?.useAccurateDtw = next
        _uiState.update { it.copy(useDtwTiming = next) }
    }

    fun onSelectActiveModel(fileName: String) {
        val generator = lyricsGenerator ?: return
        viewModelScope.launch {
            val switched = runCatching { generator.modelManager.setActiveModel(fileName) }
                .getOrDefault(false)
            if (switched) {
                val installed = runCatching { generator.modelManager.listInstalledModels() }
                    .getOrDefault(emptyList())
                _uiState.update {
                    it.copy(
                        installedModels = installed,
                        modelReadyName = fileName,
                    )
                }
            }
        }
    }

    fun onDownloadModel(tier: WhisperModelTier) {
        val generator = lyricsGenerator ?: run {
            _uiState.update {
                it.copy(lyricGenerationState = LyricGenerationState.Error("Lyrics engine unavailable"))
            }
            return
        }
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadingTier = tier,
                    lyricGenerationState = LyricGenerationState.DownloadingModel(0f),
                )
            }
            try {
                val modelFile = generator.modelManager.downloadModel(tier) { downloaded, total ->
                    val progress = if (total > 0L) {
                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    _uiState.update {
                        it.copy(lyricGenerationState = LyricGenerationState.DownloadingModel(progress))
                    }
                }
                val installed = runCatching { generator.modelManager.listInstalledModels() }
                    .getOrDefault(emptyList())
                val activeName = installed.firstOrNull { it.isActive }?.fileName ?: modelFile.name
                _uiState.update {
                    it.copy(
                        installedModels = installed,
                        modelReadyName = activeName,
                        downloadingTier = null,
                        lyricGenerationState = LyricGenerationState.Idle,
                        snackbarMessage = "Whisper ${tier.shortLabel} ready",
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        downloadingTier = null,
                        lyricGenerationState = LyricGenerationState.Idle,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        downloadingTier = null,
                        lyricGenerationState = LyricGenerationState.Error(
                            e.localizedMessage ?: "Failed to download Whisper model",
                        ),
                    )
                }
            }
        }
    }

    fun onDownloadSmallModel() {
        onDownloadModel(WhisperModelTier.SMALL_Q5_1)
    }

    fun onImportModelUri(uri: Uri, displayName: String? = null) {
        val generator = lyricsGenerator ?: return
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadingTier = null,
                    lyricGenerationState = LyricGenerationState.DownloadingModel(0f),
                )
            }
            try {
                val modelFile = generator.modelManager.importLocalModel(uri, displayName)
                val installed = runCatching { generator.modelManager.listInstalledModels() }
                    .getOrDefault(emptyList())
                _uiState.update {
                    it.copy(
                        installedModels = installed,
                        modelReadyName = modelFile.name,
                        lyricGenerationState = LyricGenerationState.Idle,
                        snackbarMessage = "Imported model ${modelFile.name}",
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(lyricGenerationState = LyricGenerationState.Idle) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        lyricGenerationState = LyricGenerationState.Error(
                            e.localizedMessage ?: "Failed to import model",
                        ),
                    )
                }
            }
        }
    }

    fun onGenerateAutoLyrics() {
        val generator = lyricsGenerator ?: return
        val currentProject = _uiState.value.project ?: return
        if (currentProject.videoClips.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Tap + to add clips first") }
            return
        }

        val languageCode = _uiState.value.selectedLanguageCode
        val useDtw = _uiState.value.useDtwTiming
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    lyricGenerationState = LyricGenerationState.ExtractingAudio(0f),
                    streamingLyricCues = emptyList(),
                )
            }
            try {
                val cues = generator.generateLyrics(
                    project = currentProject,
                    languageCode = languageCode,
                    useDtwOverride = useDtw,
                    onProgress = { progress ->
                        val mapped = when (progress) {
                            is LyricsGenerationProgress.ExtractingAudio ->
                                LyricGenerationState.ExtractingAudio(progress.progress)

                            is LyricsGenerationProgress.Transcribing ->
                                LyricGenerationState.Transcribing(progress.progress)
                        }
                        _uiState.update { it.copy(lyricGenerationState = mapped) }
                    },
                    onPartialCues = { partial ->
                        _uiState.update { it.copy(streamingLyricCues = partial) }
                    },
                )
                onSetLyricCues(cues)
                _uiState.update {
                    it.copy(
                        lyricGenerationState = LyricGenerationState.Idle,
                        streamingLyricCues = emptyList(),
                        snackbarMessage = if (cues.isEmpty()) {
                            "No speech detected"
                        } else {
                            "Generated ${cues.size} lyric line(s)"
                        },
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        lyricGenerationState = LyricGenerationState.Idle,
                        streamingLyricCues = emptyList(),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        lyricGenerationState = LyricGenerationState.Error(
                            e.localizedMessage ?: "Auto-lyrics failed",
                        ),
                        streamingLyricCues = emptyList(),
                    )
                }
            }
        }
    }

    fun onCancelAutoLyrics() {
        lyricsGenerator?.cancelActiveInference()
        lyricsJob?.cancel()
        lyricsJob = null
        _uiState.update {
            it.copy(
                downloadingTier = null,
                lyricGenerationState = LyricGenerationState.Idle,
                streamingLyricCues = emptyList(),
            )
        }
    }

    fun onSetLyricCues(cues: List<LyricCue>) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.setLyricCues(current, cues)
        if (updated == current) return
        applyEdit(updated, selectedClipId = _uiState.value.selectedClipId)
    }

    fun onUpdateLyricCue(cueId: String, text: String) {
        val current = _uiState.value.project ?: return
        val existing = current.lyricCues.firstOrNull { it.id == cueId } ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val updated = TimelineOperations.updateLyricCue(
            project = current,
            cueId = cueId,
            newText = trimmed,
            newStartUs = existing.startUs,
            newEndUs = existing.endUs,
        )
        if (updated == current) return
        applyEdit(updated, selectedClipId = _uiState.value.selectedClipId)
    }

    fun onDeleteLyricCue(cueId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.deleteLyricCue(current, cueId)
        if (updated == current) return
        applyEdit(updated, selectedClipId = _uiState.value.selectedClipId)
    }

    fun onClearLyrics() {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.clearLyricCues(current)
        if (updated == current) return
        applyEdit(updated, selectedClipId = _uiState.value.selectedClipId)
    }

    fun onCycleAspectRatio() {
        val current = _uiState.value.project ?: return
        val nextRatio = when (current.aspectRatio) {
            AspectRatio.PORTRAIT_9_16 -> AspectRatio.LANDSCAPE_16_9
            AspectRatio.LANDSCAPE_16_9 -> AspectRatio.SQUARE_1_1
            AspectRatio.SQUARE_1_1 -> AspectRatio.PORTRAIT_9_16
        }
        applyEdit(current.copy(aspectRatio = nextRatio), selectedClipId = _uiState.value.selectedClipId)
    }

    fun onUndo() {
        val restored = undoRedoStack.undo() ?: return
        val selectedStillExists = _uiState.value.selectedClipId?.let { id ->
            restored.videoClips.any { it.id == id }
        } == true
        _uiState.update {
            it.copy(
                project = restored,
                selectedClipId = if (selectedStillExists) it.selectedClipId else null,
                canUndo = undoRedoStack.canUndo,
                canRedo = undoRedoStack.canRedo,
            )
        }
        scheduleAutoSave()
    }

    fun onRedo() {
        val restored = undoRedoStack.redo() ?: return
        val selectedStillExists = _uiState.value.selectedClipId?.let { id ->
            restored.videoClips.any { it.id == id }
        } == true
        _uiState.update {
            it.copy(
                project = restored,
                selectedClipId = if (selectedStillExists) it.selectedClipId else null,
                canUndo = undoRedoStack.canUndo,
                canRedo = undoRedoStack.canRedo,
            )
        }
        scheduleAutoSave()
    }

    fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun flushSave() {
        autoSaveJob?.cancel()
        autoSaveJob = null
        val snapshot = _uiState.value.project ?: return
        if (!hasUnsavedChanges) return
        hasUnsavedChanges = false
        viewModelScope.launch {
            runCatching { projectRepository.saveProject(snapshot) }
                .onFailure { error ->
                    hasUnsavedChanges = true
                    _uiState.update {
                        it.copy(errorMessage = error.message ?: "Failed to save project")
                    }
                }
        }
    }

    override fun onCleared() {
        lyricsGenerator?.cancelActiveInference()
        lyricsJob?.cancel()
        autoSaveJob?.cancel()
        val snapshot = _uiState.value.project
        if (hasUnsavedChanges && snapshot != null) {
            hasUnsavedChanges = false
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { projectRepository.saveProject(snapshot) }
            }
        }
        super.onCleared()
    }

    private fun applyEdit(
        updatedProject: Project,
        selectedClipId: String?,
    ) {
        val timestamped = updatedProject.copy(updatedAtEpochMs = clockEpochMs())
        undoRedoStack.push(timestamped)
        _uiState.update {
            it.copy(
                project = timestamped,
                selectedClipId = selectedClipId,
                canUndo = undoRedoStack.canUndo,
                canRedo = undoRedoStack.canRedo,
            )
        }
        scheduleAutoSave()
    }

    private fun scheduleAutoSave() {
        hasUnsavedChanges = true
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(AUTO_SAVE_DEBOUNCE_MS)
            val snapshot = _uiState.value.project ?: return@launch
            if (!hasUnsavedChanges) return@launch
            hasUnsavedChanges = false
            runCatching { projectRepository.saveProject(snapshot) }
                .onFailure { error ->
                    hasUnsavedChanges = true
                    _uiState.update {
                        it.copy(errorMessage = error.message ?: "Failed to save project")
                    }
                }
        }
    }

    private fun findClipAtPosition(project: Project, positionUs: Long): VideoClip? {
        var cursorUs = 0L
        for (clip in project.videoClips) {
            val endUs = cursorUs + clip.trimmedDurationUs
            if (positionUs in cursorUs until endUs) return clip
            cursorUs = endUs
        }
        return null
    }

    companion object {
        const val AUTO_SAVE_DEBOUNCE_MS = 400L

        fun factory(
            projectId: String,
            projectRepository: ProjectRepository,
            metadataReader: MediaMetadataReader,
            lyricsGenerator: OfflineLyricsGenerator? = null,
            recommendedModelTier: WhisperModelTier = WhisperModelTier.SMALL_Q5_1,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(EditorViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return EditorViewModel(
                    projectId = projectId,
                    projectRepository = projectRepository,
                    metadataReader = metadataReader,
                    lyricsGenerator = lyricsGenerator,
                    recommendedModelTier = recommendedModelTier,
                ) as T
            }
        }
    }
}
