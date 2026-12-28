package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.lyrics.InstalledWhisperModel
import com.yourorg.appname.core.lyrics.WhisperModelTier
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project

/** Lifecycle state for local Whisper model setup and offline transcription. */
sealed interface LyricGenerationState {
    data object Idle : LyricGenerationState
    data class DownloadingModel(val progress: Float) : LyricGenerationState
    data class ExtractingAudio(val progress: Float) : LyricGenerationState
    data class Transcribing(val progress: Float) : LyricGenerationState
    data class Error(val message: String) : LyricGenerationState
}

/** Immutable UI state for the CapCut-style Editor screen. */
data class EditorUiState(
    val project: Project? = null,
    val isLoading: Boolean = true,
    val selectedClipId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isImporting: Boolean = false,
    val exportPreset: ExportPreset = ExportPreset.FHD_1080P,
    val lyricGenerationState: LyricGenerationState = LyricGenerationState.Idle,
    val modelReadyName: String? = null,
    val installedModels: List<InstalledWhisperModel> = emptyList(),
    val recommendedModelTier: WhisperModelTier = WhisperModelTier.SMALL_Q5_1,
    val downloadingTier: WhisperModelTier? = null,
    val selectedLanguageCode: String = "auto",
    val useDtwTiming: Boolean = false,
    val streamingLyricCues: List<LyricCue> = emptyList(),
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)
