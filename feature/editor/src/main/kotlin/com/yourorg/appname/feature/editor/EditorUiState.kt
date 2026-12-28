package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.model.Project

/** Immutable UI state for the CapCut-style Editor screen. */
data class EditorUiState(
    val project: Project? = null,
    val isLoading: Boolean = true,
    val selectedClipId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isImporting: Boolean = false,
    val exportPreset: ExportPreset = ExportPreset.FHD_1080P,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)
