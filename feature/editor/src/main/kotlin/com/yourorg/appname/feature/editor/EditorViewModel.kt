package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.*
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.lyrics.AudioTranscriptionSource
import com.yourorg.appname.core.lyrics.LyricGenerationMode
import com.yourorg.appname.core.lyrics.LyricsGenerationProgress
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.lyrics.WhisperModelTier
import com.yourorg.appname.core.lyrics.beats.AudioBeatAnalyzer
import com.yourorg.appname.core.lyrics.beats.BeatDensity
import com.yourorg.appname.core.model.AdjustmentParams
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.EffectNode
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.OverlayVideo
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricDisplayMode
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.UndoRedoStack
import com.yourorg.appname.core.model.VideoClip
import com.yourorg.appname.core.model.VideoTransform
import com.yourorg.appname.core.overlays.FontRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private val audioBeatAnalyzer: AudioBeatAnalyzer? = null,
    private val fontRegistry: FontRegistry? = null,
    private val recommendedModelTier: WhisperModelTier = WhisperModelTier.SMALL_Q5_1,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val undoRedoStack = UndoRedoStack<Project>()
    private var autoSaveJob: Job? = null
    private var lyricsJob: Job? = null
    private var pendingSave: Project? = null
    private var writer: Job? = null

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
        refreshFonts()
    }

    fun refreshFonts() {
        val registry = fontRegistry ?: return
        _uiState.update { it.copy(availableFonts = registry.listFonts()) }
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
                                musicModeEnabled = loaded.audioClips.isNotEmpty(),
                                selectedAudioSource = if (loaded.audioClips.isNotEmpty()) {
                                    AudioTranscriptionSource.MUSIC_TRACKS_ONLY
                                } else AudioTranscriptionSource.TIMELINE_MIX,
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
        if (_uiState.value.project == null) return

        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            val clips = mutableListOf<VideoClip>()
            var failedCount = 0

            for (uriString in uriStrings) {
                val metadata = runCatching { metadataReader.readVideoMetadata(uriString) }.getOrNull()
                coroutineContext.ensureActive()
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
                clips += clip
            }

            val addedCount = clips.size
            if (addedCount > 0) {
                val latest = _uiState.value.project ?: return@launch
                val updated = clips.fold(latest, TimelineOperations::appendClip)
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
        val next = if (clipId == null) {
            TimelineSelection.None
        } else {
            TimelineSelection.VideoClipSelection(clipId)
        }
        _uiState.update {
            it.copy(
                selection = next,
                bottomToolbarMode = if (clipId != null) BottomToolbarMode.ROOT else it.bottomToolbarMode,
            )
        }
    }

    fun onSelectAudioClip(clipId: String?) {
        val next = if (clipId == null) {
            TimelineSelection.None
        } else {
            TimelineSelection.AudioClipSelection(clipId)
        }
        _uiState.update {
            it.copy(
                selection = next,
                bottomToolbarMode = if (clipId != null) BottomToolbarMode.ROOT else it.bottomToolbarMode,
            )
        }
    }

    fun onSelectImageOverlay(overlayId: String?) {
        val next = if (overlayId == null) {
            TimelineSelection.None
        } else {
            TimelineSelection.ImageOverlaySelection(overlayId)
        }
        _uiState.update {
            it.copy(
                selection = next,
                bottomToolbarMode = if (overlayId != null) BottomToolbarMode.ROOT else it.bottomToolbarMode,
            )
        }
    }

    fun onSelectTextOverlay(overlayId: String?) {
        val next = if (overlayId == null) {
            TimelineSelection.None
        } else {
            TimelineSelection.TextOverlaySelection(overlayId)
        }
        _uiState.update {
            it.copy(
                selection = next,
                bottomToolbarMode = if (overlayId != null) BottomToolbarMode.ROOT else it.bottomToolbarMode,
            )
        }
    }

    fun onClearSelection() {
        _uiState.update {
            it.copy(
                selection = TimelineSelection.None,
                bottomToolbarMode = BottomToolbarMode.ROOT,
            )
        }
    }

    fun onSetBottomToolbarMode(mode: BottomToolbarMode) {
        _uiState.update {
            it.copy(
                selection = if (mode == BottomToolbarMode.ROOT) it.selection else TimelineSelection.None,
                bottomToolbarMode = mode,
            )
        }
    }

    fun onSelectClipAtPosition(positionUs: Long) {
        val project = _uiState.value.project ?: return
        if (project.videoClips.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Tap + to add clips first") }
            return
        }
        val match = findClipAtPosition(project, positionUs) ?: project.videoClips.lastOrNull()
        onSelectClip(match?.id)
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
        applyEdit(split, selection = TimelineSelection.VideoClipSelection(newClipId))
    }

    fun onDeleteSelectedClip() {
        val current = _uiState.value.project ?: return
        val targetId = _uiState.value.selectedClipId ?: return
        val deleted = TimelineOperations.deleteVideoClip(
            project = current,
            clipId = targetId,
            rippleLinkedLayers = _uiState.value.isTrackLinkEnabled,
        )
        if (deleted == current) return
        applyEdit(deleted, selection = TimelineSelection.None)
    }

    fun applyTransition(draft: CutDraft) {
        val current = _uiState.value.project ?: return
        val edited = draft.applyTo(current)
        if (edited != current) applyEdit(edited, selection = TimelineSelection.None)
    }

    fun onReorderVideo(id: String, target: Int) {
        val project = _uiState.value.project ?: return
        val result = TimelineOperations.reorderVideo(project, id, target, _uiState.value.isTrackLinkEnabled)
        if (result != project) applyEdit(result, selection = TimelineSelection.VideoClipSelection(id))
    }

    fun onAudioFades(id: String, fadeIn: Long, fadeOut: Long) {
        val project = _uiState.value.project ?: return
        val result = project.copy(audioClips = project.audioClips.map {
            if (it.id != id) it else it.copy(fadeInUs = fadeIn, fadeOutUs = fadeOut)
        })
        if (result != project) applyEdit(result, selection = TimelineSelection.AudioClipSelection(id))
    }

    fun onTrimClip(
        clipId: String,
        newTrimStartUs: Long,
        newTrimEndUs: Long,
    ) {
        val current = _uiState.value.project ?: return
        val trimmed = TimelineOperations.trimVideoClip(
            project = current,
            clipId = clipId,
            newTrimStartUs = newTrimStartUs,
            newTrimEndUs = newTrimEndUs,
            rippleLinkedLayers = _uiState.value.isTrackLinkEnabled,
        )
        if (trimmed == current) return
        applyEdit(trimmed, selection = TimelineSelection.VideoClipSelection(clipId))
    }

    fun onToggleSnap() {
        _uiState.update { it.copy(isSnapEnabled = !it.isSnapEnabled) }
    }

    fun onToggleTrackLink() {
        _uiState.update { it.copy(isTrackLinkEnabled = !it.isTrackLinkEnabled) }
    }

    fun onUpdateVideoClipVolume(
        clipId: String,
        volume: Float,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateVideoClipVolume(current, clipId, volume)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
    }

    internal fun applyCurve(draft: CurveDraft) {
        val state = _uiState.value
        val project = state.project ?: return
        val edited = draft.applyTo(project)
        if (edited != project) applyEdit(edited, state.selection)
    }

    /** Commit one gesture or diamond tap as one undoable change. */
    fun onMotionEdit(
        us: Long, toggle: Boolean = false, image: ImageOverlay? = null,
        text: TextOverlay? = null, video: VideoClip? = null,
    ) {
        val state = _uiState.value
        val project = state.project ?: return
        val updated = when {
            image != null -> {
                val layer = project.imageOverlays.firstOrNull { it.id == image.id } ?: return
                val track = layer.motion()
                if (us !in track.start until track.end) return
                val keys = if (toggle || layer.keys.isNotEmpty()) track.edit(us, image.pose(0), toggle) else emptyList()
                project.copy(imageOverlays = project.imageOverlays.map {
                    if (it.id == layer.id) image.copy(keys = keys) else it
                })
            }
            text != null -> {
                val layer = project.textOverlays.firstOrNull { it.id == text.id } ?: return
                val track = layer.motion()
                if (us !in track.start until track.end) return
                val keys = if (toggle || layer.keys.isNotEmpty()) track.edit(us, text.pose(0), toggle) else emptyList()
                TimelineOperations.updateTextOverlay(project, text.copy(keys = keys))
            }
            video != null -> {
                val clip = project.videoClips.firstOrNull { it.id == video.id } ?: return
                val track = clip.motion(TimelineOperations.clipStartPositionUs(project, clip.id) ?: return)
                if (us !in track.start until track.end) return
                val pose = TimelineOperations.clampVideoTransform(video.transform)
                val keys = if (toggle || clip.keys.isNotEmpty()) track.edit(us, pose.pose(0), toggle) else emptyList()
                project.copy(videoClips = project.videoClips.map {
                    if (it.id == clip.id) clip.copy(keys = keys, transform = pose) else it
                })
            }
            else -> return
        }
        if (updated != project) applyEdit(updated, state.selection)
    }

    fun onUpdateVideoClipTransform(
        clipId: String,
        transform: VideoTransform,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateVideoClipTransform(current, clipId, transform)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
    }

    fun onResetVideoClipTransform(clipId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.resetVideoClipTransform(current, clipId)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
    }

    // ---- Audio layer operations ----

    fun onImportAudioUri(
        uriString: String,
        displayName: String? = null,
        insertPositionUs: Long = 0L,
    ) {
        val current = _uiState.value.project ?: return
        viewModelScope.launch {
            val metadata = runCatching { metadataReader.readAudioMetadata(uriString) }.getOrNull()
            if (metadata == null || metadata.durationUs <= 0L) {
                _uiState.update { it.copy(snackbarMessage = "Could not read selected audio file") }
                return@launch
            }
            val latestProject = _uiState.value.project ?: current
            val audioId = idGenerator()
            // At playback end the playhead is outside the half-open video timeline.
            val atEnd = latestProject.totalDurationUs > 0 && insertPositionUs >= latestProject.totalDurationUs
            val clip = AudioClip(
                id = audioId,
                sourceUri = uriString,
                sourceDurationUs = metadata.durationUs,
                timelineStartUs = if (atEnd) 0L else insertPositionUs.coerceAtLeast(0L),
                trimStartUs = 0L,
                trimEndUs = metadata.durationUs,
                volume = 1f,
                displayName = displayName?.takeIf { it.isNotBlank() } ?: metadata.displayName,
            )
            val updated = TimelineOperations.addAudioClip(latestProject, clip)
            if (atEnd) showSnackbar("Added audio at the start because playback was at the end.")
            applyEdit(updated, selection = TimelineSelection.AudioClipSelection(audioId))
        }
    }

    fun onSlipAudioClipSource(clipId: String, newTrimStartUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.slipAudioClipSource(current, clipId, newTrimStartUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
    }

    fun onAutoGenerateBeats(clipId: String, density: BeatDensity) {
        val analyzer = audioBeatAnalyzer ?: run {
            _uiState.update { it.copy(snackbarMessage = "Beat detector unavailable") }
            return
        }
        val current = _uiState.value.project ?: return
        val clip = current.audioClips.firstOrNull { it.id == clipId } ?: return
        if (_uiState.value.isDetectingBeats) return

        viewModelScope.launch {
            _uiState.update { it.copy(isDetectingBeats = true) }
            runCatching {
                analyzer.analyzeAudioClip(
                    clip = clip,
                    maxTimelineDurationUs = current.totalDurationUs,
                    density = density,
                )
            }.onSuccess { result ->
                val latestProject = _uiState.value.project ?: current
                val updated = TimelineOperations.setAudioBeatMarkers(
                    project = latestProject,
                    clipId = clipId,
                    markersUs = result.beatTimestampsUs,
                    bpm = if (result.bpm > 0f) result.bpm else null,
                )
                if (updated != latestProject) {
                    applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
                }
                _uiState.update {
                    it.copy(
                        isDetectingBeats = false,
                        snackbarMessage = if (result.beatTimestampsUs.isEmpty()) {
                            "No clear beats detected in this section"
                        } else {
                            "Detected ${result.beatTimestampsUs.size} beats (${kotlin.math.round(result.bpm).toInt()} BPM)"
                        },
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDetectingBeats = false,
                        snackbarMessage = err.localizedMessage ?: "Beat detection failed",
                    )
                }
            }
        }
    }

    fun onToggleBeatAtPlayhead(clipId: String, playheadTimelineUs: Long) {
        val current = _uiState.value.project ?: return
        val clip = current.audioClips.firstOrNull { it.id == clipId } ?: return
        val sourceTimestampUs = clip.trimStartUs + (playheadTimelineUs - clip.timelineStartUs)
        if (sourceTimestampUs < clip.trimStartUs || sourceTimestampUs > clip.trimEndUs) {
            _uiState.update { it.copy(snackbarMessage = "Move playhead inside the audio clip") }
            return
        }
        val removed = TimelineOperations.removeAudioBeatMarkerNear(
            project = current,
            clipId = clipId,
            sourceTimestampUs = sourceTimestampUs,
        )
        val updated = if (removed != current) {
            removed
        } else {
            TimelineOperations.addAudioBeatMarker(
                project = current,
                clipId = clipId,
                sourceTimestampUs = sourceTimestampUs,
            )
        }
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
    }

    fun onClearBeats(clipId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.clearAudioBeatMarkers(current, clipId)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
    }

    fun onMoveAudioClip(clipId: String, newTimelineStartUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.moveAudioClip(current, clipId, newTimelineStartUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
    }

    fun onTrimAudioClip(clipId: String, newTrimStartUs: Long, newTrimEndUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.trimAudioClip(current, clipId, newTrimStartUs, newTrimEndUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
    }

    fun onUpdateAudioClipVolume(clipId: String, volume: Float) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateAudioClipVolume(current, clipId, volume)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.AudioClipSelection(clipId))
    }

    fun onDeleteAudioClip(clipId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.deleteAudioClip(current, clipId)
        if (updated == current) return
        val nextSelection = if (_uiState.value.selectedAudioClipId == clipId) {
            TimelineSelection.None
        } else {
            _uiState.value.selection
        }
        applyEdit(updated, selection = nextSelection)
    }

    // ---- Image overlay layer operations ----

    fun onImportVideoOverlayUri(uri: String, displayName: String, insertPositionUs: Long) {
        viewModelScope.launch {
            val info = metadataReader.readVideoMetadata(uri)
            if (info == null || info.durationUs <= 0 || info.width <= 0 || info.height <= 0) {
                showSnackbar("Could not read this video overlay")
                return@launch
            }
            val project = _uiState.value.project ?: return@launch
            if (project.totalDurationUs <= 0) {
                showSnackbar("Add the main video first")
                return@launch
            }
            val start = insertPositionUs.coerceAtLeast(0L).takeIf {
                project.totalDurationUs - it >= minOf(TimelineOperations.MIN_CLIP_DURATION_US, info.durationUs)
            } ?: 0L
            val rotated = info.rotationDegrees % 180 != 0
            val video = OverlayVideo(
                durationUs = info.durationUs,
                width = if (rotated) info.height else info.width,
                height = if (rotated) info.width else info.height,
            )
            val ratio = project.aspectRatio
            val canvasAspect = ratio.widthRatio.toFloat() / ratio.heightRatio
            val scale = minOf(0.38f, 0.42f * video.width / video.height / canvasAspect)
            val layer = project.imageOverlays.count { it.startUs <= start && start < it.endUs }
            val overlay = ImageOverlay(
                id = idGenerator(), sourceUri = uri, displayName = displayName.ifBlank { "Video" },
                startUs = start, endUs = minOf(project.totalDurationUs, start + info.durationUs),
                xNorm = if (layer % 2 == 0) 0.75f else 0.25f,
                yNorm = if (layer % 4 < 2) 0.27f else 0.73f,
                scale = scale, video = video,
            )
            applyEdit(TimelineOperations.addImageOverlay(project, overlay),
                TimelineSelection.ImageOverlaySelection(overlay.id))
            showSnackbar("Video overlay added · muted")
        }
    }

    fun onImportImageOverlayUri(
        uriString: String,
        displayName: String = "Overlay",
        insertPositionUs: Long = 0L,
    ) {
        val current = _uiState.value.project ?: return
        val startUs = insertPositionUs.coerceAtLeast(0L)
        val totalUs = current.totalDurationUs
        val defaultDurationUs = DEFAULT_IMAGE_OVERLAY_DURATION_US
        val endUs = if (totalUs >= TimelineOperations.MIN_CLIP_DURATION_US) {
            (startUs + defaultDurationUs).coerceAtMost(totalUs)
                .coerceAtLeast(startUs + TimelineOperations.MIN_CLIP_DURATION_US)
        } else {
            startUs + defaultDurationUs
        }
        val overlayId = idGenerator()
        val overlay = ImageOverlay(
            id = overlayId,
            sourceUri = uriString,
            displayName = displayName.ifBlank { "Overlay" },
            startUs = startUs,
            endUs = endUs,
        )
        val updated = TimelineOperations.addImageOverlay(current, overlay)
        applyEdit(updated, selection = TimelineSelection.ImageOverlaySelection(overlayId))
    }

    fun onMoveImageOverlay(overlayId: String, newStartUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.moveImageOverlay(current, overlayId, newStartUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.ImageOverlaySelection(overlayId))
    }

    fun onTrimImageOverlay(overlayId: String, newStartUs: Long, newEndUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.trimImageOverlay(current, overlayId, newStartUs, newEndUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.ImageOverlaySelection(overlayId))
    }

    fun onUpdateImageOverlayTransform(
        overlayId: String,
        xNorm: Float? = null,
        yNorm: Float? = null,
        scale: Float? = null,
        rotationDegrees: Float? = null,
        opacity: Float? = null,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateImageOverlayTransform(
            project = current,
            overlayId = overlayId,
            xNorm = xNorm,
            yNorm = yNorm,
            scale = scale,
            rotationDegrees = rotationDegrees,
            opacity = opacity,
        )
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.ImageOverlaySelection(overlayId))
    }

    fun onApplyLayerStyle(layer: ImageOverlay) {
        val project = _uiState.value.project ?: return
        val updated = project.copy(imageOverlays = project.imageOverlays.map {
            if (it.id == layer.id) it.copy(style = layer.style) else it
        })
        if (updated != project) applyEdit(updated, TimelineSelection.ImageOverlaySelection(layer.id))
    }

    fun onReorderImageOverlay(overlayId: String, bringForward: Boolean) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.reorderImageOverlay(current, overlayId, bringForward)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.ImageOverlaySelection(overlayId))
    }

    fun duplicateCanvasLayer() {
        val state = _uiState.value
        val project = state.project ?: return
        fun shift(value: Float) = if (value > .88f) -.06f else .06f
        fun shifted(keys: List<MotionKey>, dx: Float, dy: Float) = keys.map {
            it.copy(x = (it.x+dx).coerceIn(0f,1f), y = (it.y+dy).coerceIn(0f,1f))
        }
        project.textOverlays.firstOrNull { it.id == state.selectedTextOverlayId }?.let {
            val dx = shift(it.xNorm)
            val dy = shift(it.yNorm)
            insertText(it.copy(id = idGenerator(), xNorm = it.xNorm+dx, yNorm = it.yNorm+dy,
                keys = shifted(it.keys, dx, dy)))
            return
        }
        project.imageOverlays.firstOrNull { it.id == state.selectedImageOverlayId }?.let {
            val dx = shift(it.xNorm)
            val dy = shift(it.yNorm)
            val copy = it.copy(id = idGenerator(), xNorm = it.xNorm+dx, yNorm = it.yNorm+dy,
                keys = shifted(it.keys, dx, dy))
            applyEdit(TimelineOperations.addImageOverlay(project, copy), selection = TimelineSelection.ImageOverlaySelection(copy.id))
        }
    }

    fun onDeleteImageOverlay(overlayId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.deleteImageOverlay(current, overlayId)
        if (updated == current) return
        val nextSelection = if (_uiState.value.selectedImageOverlayId == overlayId) {
            TimelineSelection.None
        } else {
            _uiState.value.selection
        }
        applyEdit(updated, selection = nextSelection)
    }

    // ---- Text overlay & lyric style operations ----

    fun newTextDraft(atPositionUs: Long): TextOverlay? {
        val current = _uiState.value.project ?: return null
        val totalUs = current.totalDurationUs
        val startUs = atPositionUs.coerceIn(0L, (totalUs - TimelineOperations.MIN_CLIP_DURATION_US).coerceAtLeast(0L))
        val endUs = if (totalUs >= TimelineOperations.MIN_CLIP_DURATION_US) {
            (startUs + DEFAULT_TEXT_OVERLAY_DURATION_US).coerceAtMost(totalUs)
                .coerceAtLeast(startUs + TimelineOperations.MIN_CLIP_DURATION_US)
        } else {
            startUs + DEFAULT_TEXT_OVERLAY_DURATION_US
        }
        val overlayId = idGenerator()
        return TextOverlay(
            id = overlayId,
            text = "",
            startUs = startUs,
            endUs = endUs,
            fontId = FontRegistry.FONT_ID_SANS_BOLD,
            xNorm = 0.5f,
            yNorm = 0.5f,
            scale = 1f,
            colorArgb = 0xFFFFFFFF,
            fontSizeSp = 32f,
            strokeColorArgb = 0xFF000000,
            strokeWidthPx = 4f,
        )
    }

    fun onAddTextOverlay(atPositionUs: Long): String? =
        newTextDraft(atPositionUs)?.let { insertText(it) }

    fun insertText(overlay: TextOverlay): String? {
        val current = _uiState.value.project ?: return null
        val overlayId = overlay.id
        val updated = TimelineOperations.addTextOverlay(current, overlay)
        applyEdit(updated, selection = TimelineSelection.TextOverlaySelection(overlayId))
        return overlayId
    }

    fun onUpdateTextOverlay(overlay: TextOverlay) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateTextOverlay(current, overlay)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.TextOverlaySelection(overlay.id))
    }

    fun onMoveTextOverlay(overlayId: String, newStartUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.moveTextOverlay(current, overlayId, newStartUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.TextOverlaySelection(overlayId))
    }

    fun onTrimTextOverlay(overlayId: String, newStartUs: Long, newEndUs: Long) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.trimTextOverlay(current, overlayId, newStartUs, newEndUs)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.TextOverlaySelection(overlayId))
    }

    fun onDeleteTextOverlay(overlayId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.deleteTextOverlay(current, overlayId)
        if (updated == current) return
        val nextSelection = if (_uiState.value.selectedTextOverlayId == overlayId) {
            TimelineSelection.None
        } else {
            _uiState.value.selection
        }
        applyEdit(updated, selection = nextSelection)
    }

    fun onUpdateLyricStyle(style: LyricStyleConfig) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateLyricStyle(current, style)
        if (updated == current) return
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onImportCustomFont(
        uri: Uri,
        displayName: String? = null,
        applyToTextOverlayId: String? = null,
        applyToLyrics: Boolean = false,
    ) {
        val registry = fontRegistry ?: run {
            _uiState.update { it.copy(snackbarMessage = "Font manager unavailable") }
            return
        }
        viewModelScope.launch {
            runCatching { registry.importFont(uri, displayName) }
                .onSuccess { spec ->
                    _uiState.update {
                        it.copy(
                            availableFonts = registry.listFonts(),
                            snackbarMessage = "Imported font ${spec.displayName}",
                        )
                    }
                    if (applyToTextOverlayId != null) {
                        val existing = _uiState.value.project?.textOverlays
                            ?.firstOrNull { it.id == applyToTextOverlayId }
                        if (existing != null) {
                            onUpdateTextOverlay(existing.copy(fontId = spec.id))
                        }
                    } else if (applyToLyrics) {
                        val style = _uiState.value.project?.lyricStyle
                        if (style != null) {
                            onUpdateLyricStyle(style.copy(fontId = spec.id))
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(snackbarMessage = error.localizedMessage ?: "Failed to import font")
                    }
                }
        }
    }

    fun onUpdateClipAdjustments(
        clipId: String,
        adjustments: AdjustmentParams,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateClipAdjustments(current, clipId, adjustments)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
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
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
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
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
    }

    fun onRemoveEffect(
        clipId: String,
        effectId: String,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.removeClipEffect(current, clipId, effectId)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
    }

    fun onClearClipEffects(clipId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.clearClipEffects(current, clipId)
        if (updated == current) return
        applyEdit(updated, selection = TimelineSelection.VideoClipSelection(clipId))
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

    fun onSelectLyricGenerationMode(mode: LyricGenerationMode) {
        _uiState.update { it.copy(selectedLyricGenerationMode = mode) }
    }

    fun onSelectAudioSource(source: AudioTranscriptionSource) {
        _uiState.update { it.copy(selectedAudioSource = source) }
    }

    fun onToggleMusicMode() {
        _uiState.update { it.copy(musicModeEnabled = !it.musicModeEnabled) }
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

    fun onGenerateAutoLyrics(
        currentPlayheadUs: Long = 0L,
        isPlaying: Boolean = false,
        mode: LyricGenerationMode = _uiState.value.selectedLyricGenerationMode,
    ) {
        val generator = lyricsGenerator ?: return
        val currentProject = _uiState.value.project ?: return
        if (currentProject.videoClips.isEmpty() && currentProject.audioClips.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Add a video or audio track first") }
            return
        }

        val languageCode = _uiState.value.selectedLanguageCode
        val audioSource = _uiState.value.selectedAudioSource
        val musicMode = _uiState.value.musicModeEnabled
        val useDtw = _uiState.value.useDtwTiming
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    lyricGenerationState = LyricGenerationState.ExtractingAudio(0f),
                    streamingLyricCues = emptyList(),
                    pendingSeekUs = null,
                )
            }
            try {
                val result = generator.generateLyricsWithResult(
                    project = currentProject,
                    languageCode = languageCode,
                    audioSource = audioSource,
                    musicMode = musicMode,
                    mode = mode,
                    useDtwOverride = useDtw,
                    onProgress = { progress ->
                        val mapped = when (progress) {
                            is LyricsGenerationProgress.ExtractingAudio ->
                                LyricGenerationState.ExtractingAudio(progress.progress)

                            LyricsGenerationProgress.LoadingModel ->
                                LyricGenerationState.LoadingModel

                            is LyricsGenerationProgress.Transcribing ->
                                LyricGenerationState.Transcribing(progress.progress)

                            is LyricsGenerationProgress.Translating ->
                                LyricGenerationState.Translating(progress.progress)
                        }
                        _uiState.update { it.copy(lyricGenerationState = mapped) }
                    },
                    onPartialCues = { partial ->
                        _uiState.update { it.copy(streamingLyricCues = partial) }
                    },
                )
                val message = when {
                    result.cues.isNotEmpty() -> when (mode) {
                        LyricGenerationMode.TRANSCRIBE_ORIGINAL ->
                            "Generated ${result.cues.size} lyric line(s)"
                        LyricGenerationMode.TRANSLATE_TO_ENGLISH ->
                            "Translated ${result.cues.size} English line(s)"
                        LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH ->
                            bilingualSummary(result.cues)
                    }
                    result.hadRawNonSpeechOutput ->
                        "Only instrumental music detected in this range — try sliding Song Part to where vocals begin."
                    else -> "No speech detected in timeline audio"
                }

                // Single atomic state update: commit lyricCues, clear streamingLyricCues,
                // transition to Idle, auto-switch display mode, and schedule one-shot auto-seek.
                val shouldSeekToFirstCue = result.cues.isNotEmpty() &&
                    !isPlaying &&
                    result.cues.none { currentPlayheadUs in it.startUs until it.endUs }
                val autoSeekTargetUs = if (shouldSeekToFirstCue) result.cues.first().startUs else null

                if (result.cues.isNotEmpty()) {
                    val latest = _uiState.value.project ?: currentProject
                    var updatedProject = TimelineOperations.setLyricCues(latest, result.cues)
                    updatedProject = when (mode) {
                        LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH ->
                            TimelineOperations.setLyricDisplayMode(updatedProject, LyricDisplayMode.BILINGUAL_STACKED)
                        LyricGenerationMode.TRANSLATE_TO_ENGLISH ->
                            TimelineOperations.setLyricDisplayMode(updatedProject, LyricDisplayMode.TRANSLATED_ONLY)
                        LyricGenerationMode.TRANSCRIBE_ORIGINAL -> updatedProject
                    }
                    if (updatedProject != latest) {
                        val timestamped = updatedProject.copy(updatedAtEpochMs = clockEpochMs())
                        undoRedoStack.push(timestamped)
                        _uiState.update {
                            it.copy(
                                project = timestamped,
                                canUndo = undoRedoStack.canUndo,
                                canRedo = undoRedoStack.canRedo,
                                lyricGenerationState = LyricGenerationState.Idle,
                                streamingLyricCues = emptyList(),
                                pendingSeekUs = autoSeekTargetUs,
                                snackbarMessage = message,
                            )
                        }
                        scheduleAutoSave()
                    } else {
                        _uiState.update {
                            it.copy(
                                lyricGenerationState = LyricGenerationState.Idle,
                                streamingLyricCues = emptyList(),
                                pendingSeekUs = autoSeekTargetUs,
                                snackbarMessage = message,
                            )
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            lyricGenerationState = LyricGenerationState.Idle,
                            streamingLyricCues = emptyList(),
                            pendingSeekUs = null,
                            snackbarMessage = message,
                        )
                    }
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

    fun onTranslateExistingLyrics(
        currentPlayheadUs: Long = 0L,
        isPlaying: Boolean = false,
    ) {
        val generator = lyricsGenerator ?: return
        val currentProject = _uiState.value.project ?: return
        val existingCues = currentProject.lyricCues
        if (existingCues.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Generate lyrics first to translate") }
            return
        }

        val languageCode = _uiState.value.selectedLanguageCode
        val audioSource = _uiState.value.selectedAudioSource
        val musicMode = _uiState.value.musicModeEnabled
        val useDtw = _uiState.value.useDtwTiming
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    lyricGenerationState = LyricGenerationState.ExtractingAudio(0f),
                    streamingLyricCues = emptyList(),
                    pendingSeekUs = null,
                )
            }
            try {
                val result = generator.translateExistingCues(
                    project = currentProject,
                    existingCues = existingCues,
                    languageCode = languageCode,
                    audioSource = audioSource,
                    musicMode = musicMode,
                    useDtwOverride = useDtw,
                    onProgress = { progress ->
                        val mapped = when (progress) {
                            is LyricsGenerationProgress.ExtractingAudio ->
                                LyricGenerationState.ExtractingAudio(progress.progress)

                            LyricsGenerationProgress.LoadingModel ->
                                LyricGenerationState.LoadingModel

                            is LyricsGenerationProgress.Transcribing ->
                                LyricGenerationState.Transcribing(progress.progress)

                            is LyricsGenerationProgress.Translating ->
                                LyricGenerationState.Translating(progress.progress)
                        }
                        _uiState.update { it.copy(lyricGenerationState = mapped) }
                    },
                    onPartialCues = { partial ->
                        _uiState.update { it.copy(streamingLyricCues = partial) }
                    },
                )
                val translationsMap = result.cues.mapNotNull { cue ->
                    cue.translatedText?.takeIf { it.isNotBlank() }?.let { cue.id to it }
                }.toMap()
                val latest = _uiState.value.project ?: currentProject
                val updatedProject = TimelineOperations.applyLyricTranslations(
                    project = latest,
                    translationsByCueId = translationsMap,
                    switchToMode = if (translationsMap.isNotEmpty()) {
                        LyricDisplayMode.BILINGUAL_STACKED
                    } else {
                        null
                    },
                )
                val shouldSeekToFirstCue = translationsMap.isNotEmpty() &&
                    !isPlaying &&
                    updatedProject.lyricCues.none { currentPlayheadUs in it.startUs until it.endUs }
                val autoSeekTargetUs = if (shouldSeekToFirstCue) {
                    updatedProject.lyricCues.firstOrNull()?.startUs
                } else {
                    null
                }
                val message = if (translationsMap.isNotEmpty()) {
                    "Translated ${translationsMap.size} line(s) to English"
                } else if (result.hadRawNonSpeechOutput) {
                    "Only instrumental music detected in this range — try sliding Song Part to where vocals begin."
                } else {
                    "No translatable speech detected"
                }
                if (updatedProject != latest) {
                    val timestamped = updatedProject.copy(updatedAtEpochMs = clockEpochMs())
                    undoRedoStack.push(timestamped)
                    _uiState.update {
                        it.copy(
                            project = timestamped,
                            canUndo = undoRedoStack.canUndo,
                            canRedo = undoRedoStack.canRedo,
                            lyricGenerationState = LyricGenerationState.Idle,
                            streamingLyricCues = emptyList(),
                            pendingSeekUs = autoSeekTargetUs,
                            snackbarMessage = message,
                        )
                    }
                    scheduleAutoSave()
                } else {
                    _uiState.update {
                        it.copy(
                            lyricGenerationState = LyricGenerationState.Idle,
                            streamingLyricCues = emptyList(),
                            pendingSeekUs = autoSeekTargetUs,
                            snackbarMessage = message,
                        )
                    }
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
                            e.localizedMessage ?: "Translation failed",
                        ),
                        streamingLyricCues = emptyList(),
                    )
                }
            }
        }
    }

    fun onConsumePendingSeek() {
        _uiState.update { it.copy(pendingSeekUs = null) }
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
        applyEdit(updated, selection = _uiState.value.selection)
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
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onUpdateLyricCueTranslation(cueId: String, translatedText: String?) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.updateLyricCueTranslation(current, cueId, translatedText)
        if (updated == current) return
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onApplyLyricTranslations(
        translationsByCueId: Map<String, String>,
        switchToMode: LyricDisplayMode? = null,
    ) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.applyLyricTranslations(current, translationsByCueId, switchToMode)
        if (updated == current) return
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onSetLyricDisplayMode(mode: LyricDisplayMode) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.setLyricDisplayMode(current, mode)
        if (updated == current) return
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onDeleteLyricCue(cueId: String) {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.deleteLyricCue(current, cueId)
        if (updated == current) return
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onClearLyrics() {
        val current = _uiState.value.project ?: return
        val updated = TimelineOperations.clearLyricCues(current)
        if (updated == current) return
        applyEdit(updated, selection = _uiState.value.selection)
    }

    fun onCycleAspectRatio() {
        val current = _uiState.value.project ?: return
        val nextRatio = when (current.aspectRatio) {
            AspectRatio.PORTRAIT_9_16 -> AspectRatio.LANDSCAPE_16_9
            AspectRatio.LANDSCAPE_16_9 -> AspectRatio.SQUARE_1_1
            AspectRatio.SQUARE_1_1 -> AspectRatio.PORTRAIT_9_16
        }
        applyEdit(current.copy(aspectRatio = nextRatio), selection = _uiState.value.selection)
    }

    fun onUndo() {
        val restored = undoRedoStack.undo() ?: return
        val nextSelection = validateSelection(_uiState.value.selection, restored)
        _uiState.update {
            it.withAudioDefaults(restored).copy(
                project = restored.copy(
                    name = it.project?.name ?: restored.name,
                    updatedAtEpochMs = clockEpochMs(),
                ),
                selection = nextSelection,
                canUndo = undoRedoStack.canUndo,
                canRedo = undoRedoStack.canRedo,
            )
        }
        scheduleAutoSave()
    }

    fun onRedo() {
        val restored = undoRedoStack.redo() ?: return
        val nextSelection = validateSelection(_uiState.value.selection, restored)
        _uiState.update {
            it.withAudioDefaults(restored).copy(
                project = restored.copy(
                    name = it.project?.name ?: restored.name,
                    updatedAtEpochMs = clockEpochMs(),
                ),
                selection = nextSelection,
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

    // Only the debounce timer is cancellable. A write owns its snapshot until
    // the repository acknowledges it, even if the editor is being cleared.
    fun flushSave() {
        autoSaveJob?.cancel()
        autoSaveJob = null
        if (pendingSave == null || writer?.isActive == true) return
        _uiState.update { it.copy(saveStatus = SaveStatus.SAVING) }
        writer = CoroutineScope(Dispatchers.Main.immediate).launch {
            var failedSnapshot: Project? = null
            while (true) {
                val snapshot = pendingSave ?: break
                try {
                    projectRepository.saveProject(snapshot)
                    if (pendingSave === snapshot) {
                        pendingSave = null
                        _uiState.update { it.copy(saveStatus = SaveStatus.SAVED) }
                    }
                    failedSnapshot = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (pendingSave !== snapshot) continue
                    if (failedSnapshot === snapshot) {
                        _uiState.update {
                            it.copy(
                                saveStatus = SaveStatus.FAILED,
                                errorMessage = "Project not saved. Check storage and try again.",
                            )
                        }
                        break
                    }
                    failedSnapshot = snapshot
                    delay(AUTO_SAVE_DEBOUNCE_MS)
                }
            }
        }
    }

    suspend fun saveBeforeExit(): Boolean {
        flushSave()
        writer?.join()
        return pendingSave == null
    }

    override fun onCleared() {
        lyricsGenerator?.cancelActiveInference()
        lyricsJob?.cancel()
        flushSave()
        super.onCleared()
    }

    // Only change the default on the first/last music layer transition. Keep a
    // deliberate Mix or Video selection during ordinary edits, including undo.
    private fun EditorUiState.withAudioDefaults(next: Project): EditorUiState {
        val hasMusic = next.audioClips.isNotEmpty()
        if (hasMusic == (project?.audioClips?.isNotEmpty() == true)) return this
        return copy(
            musicModeEnabled = hasMusic,
            selectedAudioSource = if (hasMusic) AudioTranscriptionSource.MUSIC_TRACKS_ONLY
                else AudioTranscriptionSource.TIMELINE_MIX,
        )
    }

    private fun applyEdit(
        updatedProject: Project,
        selection: TimelineSelection,
    ) {
        val timestamped = updatedProject.copy(updatedAtEpochMs = clockEpochMs())
        undoRedoStack.push(timestamped)
        _uiState.update {
            it.withAudioDefaults(timestamped).copy(
                project = timestamped,
                selection = selection,
                canUndo = undoRedoStack.canUndo,
                canRedo = undoRedoStack.canRedo,
            )
        }
        scheduleAutoSave()
    }

    private fun validateSelection(
        selection: TimelineSelection,
        project: Project,
    ): TimelineSelection = when (selection) {
        TimelineSelection.None -> TimelineSelection.None
        is TimelineSelection.VideoClipSelection ->
            if (project.videoClips.any { it.id == selection.clipId }) selection else TimelineSelection.None
        is TimelineSelection.AudioClipSelection ->
            if (project.audioClips.any { it.id == selection.clipId }) selection else TimelineSelection.None
        is TimelineSelection.ImageOverlaySelection ->
            if (project.imageOverlays.any { it.id == selection.overlayId }) selection else TimelineSelection.None
        is TimelineSelection.TextOverlaySelection ->
            if (project.textOverlays.any { it.id == selection.overlayId }) selection else TimelineSelection.None
    }

    private fun scheduleAutoSave() {
        pendingSave = _uiState.value.project
        _uiState.update { it.copy(saveStatus = SaveStatus.SAVING) }
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(AUTO_SAVE_DEBOUNCE_MS)
            autoSaveJob = null
            flushSave()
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
        const val DEFAULT_IMAGE_OVERLAY_DURATION_US = 3_000_000L
        const val DEFAULT_TEXT_OVERLAY_DURATION_US = 3_000_000L

        fun factory(
            projectId: String,
            projectRepository: ProjectRepository,
            metadataReader: MediaMetadataReader,
            lyricsGenerator: OfflineLyricsGenerator? = null,
            audioBeatAnalyzer: AudioBeatAnalyzer? = null,
            fontRegistry: FontRegistry? = null,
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
                    audioBeatAnalyzer = audioBeatAnalyzer,
                    fontRegistry = fontRegistry,
                    recommendedModelTier = recommendedModelTier,
                ) as T
            }
        }
    }
}
