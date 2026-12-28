package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.lyrics.AudioTranscriptionSource
import com.yourorg.appname.core.lyrics.InstalledWhisperModel
import com.yourorg.appname.core.lyrics.LyricGenerationMode
import com.yourorg.appname.core.lyrics.WhisperModelTier
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.FontSpec

/** Lifecycle state for local Whisper model setup and offline transcription. */
sealed interface LyricGenerationState {
    data object Idle : LyricGenerationState
    data class DownloadingModel(val progress: Float) : LyricGenerationState
    data class ExtractingAudio(val progress: Float) : LyricGenerationState
    data object LoadingModel : LyricGenerationState
    data class Transcribing(val progress: Float) : LyricGenerationState
    data class Translating(val progress: Float) : LyricGenerationState
    data class Error(val message: String) : LyricGenerationState
}

/** Context-sensitive CapCut bottom toolbar menu level when no item is selected. */
enum class BottomToolbarMode {
    ROOT,
    AUDIO_MENU,
    TEXT_MENU,
}

/** Active selection across all tracks in the multi-track timeline. */
sealed interface TimelineSelection {
    data object None : TimelineSelection
    data class VideoClipSelection(val clipId: String) : TimelineSelection
    data class AudioClipSelection(val clipId: String) : TimelineSelection
    data class ImageOverlaySelection(val overlayId: String) : TimelineSelection
    data class TextOverlaySelection(val overlayId: String) : TimelineSelection
}

enum class SaveStatus(val label: String) {
    IDLE(""), SAVING("Saving…"), SAVED("Saved"), FAILED("Not saved"),
}

internal fun bilingualSummary(cues: List<LyricCue>): String {
    val count = cues.count { !it.translatedText.isNullOrBlank() }
    return when {
        count < cues.size -> "$count of ${cues.size} lines translated. Tap the pencil to add missing English."
        count == 1 -> "1 bilingual line generated"
        else -> "$count bilingual lines generated"
    }
}

/** Immutable UI state for the CapCut-style Editor screen. */
data class EditorUiState(
    val project: Project? = null,
    val isLoading: Boolean = true,
    val saveStatus: SaveStatus = SaveStatus.IDLE,
    val selection: TimelineSelection = TimelineSelection.None,
    val bottomToolbarMode: BottomToolbarMode = BottomToolbarMode.ROOT,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isImporting: Boolean = false,
    val exportPreset: ExportPreset = ExportPreset.FHD_1080P,
    val lyricGenerationState: LyricGenerationState = LyricGenerationState.Idle,
    val selectedLyricGenerationMode: LyricGenerationMode = LyricGenerationMode.TRANSCRIBE_ORIGINAL,
    val modelReadyName: String? = null,
    val installedModels: List<InstalledWhisperModel> = emptyList(),
    val recommendedModelTier: WhisperModelTier = WhisperModelTier.SMALL_Q5_1,
    val downloadingTier: WhisperModelTier? = null,
    val selectedLanguageCode: String = "auto",
    val selectedAudioSource: AudioTranscriptionSource = AudioTranscriptionSource.TIMELINE_MIX,
    val musicModeEnabled: Boolean = false,
    val isDetectingBeats: Boolean = false,
    val isSnapEnabled: Boolean = true,
    val isTrackLinkEnabled: Boolean = false,
    val useDtwTiming: Boolean = false,
    val streamingLyricCues: List<LyricCue> = emptyList(),
    val pendingSeekUs: Long? = null,
    val availableFonts: List<FontSpec> = FontRegistry.builtInFonts(),
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val selectedClipId: String?
        get() = (selection as? TimelineSelection.VideoClipSelection)?.clipId

    val selectedAudioClipId: String?
        get() = (selection as? TimelineSelection.AudioClipSelection)?.clipId

    val selectedImageOverlayId: String?
        get() = (selection as? TimelineSelection.ImageOverlaySelection)?.overlayId

    val selectedTextOverlayId: String?
        get() = (selection as? TimelineSelection.TextOverlaySelection)?.overlayId
}
