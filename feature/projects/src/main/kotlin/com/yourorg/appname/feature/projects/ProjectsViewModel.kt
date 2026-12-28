package com.yourorg.appname.feature.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.engine.ProjectSummary
import com.yourorg.appname.core.model.AspectRatio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ProjectsViewModel(
    private val repository: ProjectRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProjectsUiState(isLoading = true))
    val uiState: StateFlow<ProjectsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching { repository.listProjects() }
                .onSuccess { projects ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            projects = projects,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Failed to load projects",
                        )
                    }
                }
        }
    }

    fun showCreateDialog() {
        _uiState.update { it.copy(showCreateDialog = true) }
    }

    fun dismissCreateDialog() {
        _uiState.update { it.copy(showCreateDialog = false) }
    }

    fun requestRename(project: ProjectSummary) {
        _uiState.update { it.copy(projectToRename = project) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(projectToRename = null) }
    }

    fun requestDelete(project: ProjectSummary) {
        _uiState.update { it.copy(projectToDelete = project) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(projectToDelete = null) }
    }

    fun createProject(
        name: String,
        aspectRatio: AspectRatio,
        onCreated: (String) -> Unit,
    ) {
        val resolvedName = name.trim().ifBlank { DEFAULT_PROJECT_NAME }
        viewModelScope.launch {
            runCatching { repository.createProject(resolvedName, aspectRatio) }
                .onSuccess { created ->
                    val updatedList = runCatching { repository.listProjects() }.getOrElse { emptyList() }
                    _uiState.update {
                        it.copy(
                            showCreateDialog = false,
                            projects = updatedList,
                            isLoading = false,
                        )
                    }
                    onCreated(created.id)
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            showCreateDialog = false,
                            errorMessage = error.message ?: "Failed to create project",
                        )
                    }
                }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) {
            _uiState.update { it.copy(projectToRename = null) }
            return
        }
        viewModelScope.launch {
            runCatching { repository.renameProject(projectId, trimmed) }
                .onSuccess {
                    val updatedList = runCatching { repository.listProjects() }.getOrElse { emptyList() }
                    _uiState.update {
                        it.copy(
                            projectToRename = null,
                            projects = updatedList,
                            isLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            projectToRename = null,
                            errorMessage = error.message ?: "Failed to rename project",
                        )
                    }
                }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteProject(projectId) }
                .onSuccess {
                    val updatedList = runCatching { repository.listProjects() }.getOrElse { emptyList() }
                    _uiState.update {
                        it.copy(
                            projectToDelete = null,
                            projects = updatedList,
                            isLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            projectToDelete = null,
                            errorMessage = error.message ?: "Failed to delete project",
                        )
                    }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    companion object {
        const val DEFAULT_PROJECT_NAME = "Untitled Project"

        fun factory(repository: ProjectRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ProjectsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ProjectsViewModel(repository) as T
                }
            }
    }
}
