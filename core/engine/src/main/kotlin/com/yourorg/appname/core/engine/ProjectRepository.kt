package com.yourorg.appname.core.engine

import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project

/** Lightweight metadata projection for displaying project lists. */
data class ProjectSummary(
    val id: String,
    val name: String,
    val aspectRatio: AspectRatio,
    val updatedAtEpochMs: Long,
    val totalDurationUs: Long,
    val clipCount: Int,
    val coverClipUri: String?,
)

/** Persistence contract for offline video editor projects. */
interface ProjectRepository {
    suspend fun listProjects(): List<ProjectSummary>
    suspend fun createProject(name: String, aspectRatio: AspectRatio): Project
    suspend fun loadProject(projectId: String): Project?
    suspend fun saveProject(project: Project)
    suspend fun renameProject(projectId: String, newName: String): Project?
    suspend fun deleteProject(projectId: String)
}
