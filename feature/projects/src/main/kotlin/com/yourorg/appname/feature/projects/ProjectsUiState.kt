package com.yourorg.appname.feature.projects

import com.yourorg.appname.core.engine.ProjectSummary

/** Immutable UI state for the CapCut-style Projects Home screen. */
data class ProjectsUiState(
    val isLoading: Boolean = false,
    val projects: List<ProjectSummary> = emptyList(),
    val errorMessage: String? = null,
    val showCreateDialog: Boolean = false,
    val projectToRename: ProjectSummary? = null,
    val projectToDelete: ProjectSummary? = null,
)
