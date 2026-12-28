package com.yourorg.appname.core.engine

import android.content.Context
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.ProjectJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * File-backed [ProjectRepository] storing each project at
 * `<projectsRootDir>/<projectId>/project.json` using atomic temp-file replacement.
 */
class FileProjectRepository(
    private val projectsRootDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
) : ProjectRepository {

    // All mutations share a temp file per project. Serialize the full read/modify/write.
    private val mutationLock = Any()

    private suspend fun <T> mutate(block: () -> T): T = withContext(ioDispatcher) {
        synchronized(mutationLock, block)
    }

    override suspend fun listProjects(): List<ProjectSummary> = withContext(ioDispatcher) {
        if (!projectsRootDir.exists() || !projectsRootDir.isDirectory) {
            return@withContext emptyList()
        }
        val directories = projectsRootDir.listFiles { file -> file.isDirectory } ?: return@withContext emptyList()
        directories
            .mapNotNull { dir ->
                val projectFile = File(dir, PROJECT_FILE_NAME)
                readProjectOrNull(projectFile)?.toSummary()
            }
            .sortedByDescending { it.updatedAtEpochMs }
    }

    override suspend fun createProject(
        name: String,
        aspectRatio: AspectRatio,
    ): Project = mutate {
        val now = clockEpochMs()
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = name,
            aspectRatio = aspectRatio,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        writeProjectAtomically(project)
        project
    }

    override suspend fun loadProject(projectId: String): Project? = withContext(ioDispatcher) {
        if (!isValidProjectId(projectId)) return@withContext null
        val projectFile = projectFileFor(projectId)
        readProjectOrNull(projectFile)
    }

    override suspend fun saveProject(project: Project): Unit = mutate {
        require(isValidProjectId(project.id)) { "Invalid project id: ${project.id}" }
        val stored = checkNotNull(readProjectOrNull(projectFileFor(project.id))) {
            "Project deleted or unreadable"
        }
        // Only renameProject owns the name. Editor snapshots may predate a rename.
        writeProjectAtomically(project.copy(
            name = stored.name,
            updatedAtEpochMs = maxOf(stored.updatedAtEpochMs, project.updatedAtEpochMs),
        ))
    }

    override suspend fun renameProject(
        projectId: String,
        newName: String,
    ): Project? = mutate {
        if (!isValidProjectId(projectId)) return@mutate null
        val existing = readProjectOrNull(projectFileFor(projectId)) ?: return@mutate null
        val updated = existing.copy(
            name = newName,
            updatedAtEpochMs = maxOf(clockEpochMs(), existing.updatedAtEpochMs),
        )
        writeProjectAtomically(updated)
        updated
    }

    override suspend fun deleteProject(projectId: String): Unit = mutate {
        if (!isValidProjectId(projectId)) return@mutate
        val dir = projectDirFor(projectId)
        if (dir.exists()) {
            check(dir.deleteRecursively()) { "Failed to delete project" }
        }
    }

    private fun projectDirFor(projectId: String): File = File(projectsRootDir, projectId)

    private fun projectFileFor(projectId: String): File =
        File(projectDirFor(projectId), PROJECT_FILE_NAME)

    private fun readProjectOrNull(file: File): Project? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val content = file.readText(Charsets.UTF_8)
            ProjectJson.decodeFromString(Project.serializer(), content)
        }.getOrNull()
    }

    private fun writeProjectAtomically(project: Project) {
        val dir = projectDirFor(project.id)
        if (!dir.exists() && !dir.mkdirs()) {
            error("Failed to create project directory: ${dir.absolutePath}")
        }
        val targetFile = File(dir, PROJECT_FILE_NAME)
        val tempFile = File(dir, PROJECT_TEMP_FILE_NAME)
        val payload = ProjectJson.encodeToString(Project.serializer(), project)

        FileOutputStream(tempFile).use { stream ->
            stream.write(payload.toByteArray(Charsets.UTF_8))
            stream.flush()
            stream.fd.sync()
        }

        val sourcePath = tempFile.toPath()
        val targetPath = targetFile.toPath()
        try {
            Files.move(
                sourcePath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                sourcePath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun isValidProjectId(projectId: String): Boolean =
        projectId.isNotBlank() &&
            !projectId.contains('/') &&
            !projectId.contains('\\') &&
            projectId != "." &&
            projectId != ".."

    private fun Project.toSummary(): ProjectSummary = ProjectSummary(
        id = id,
        name = name,
        aspectRatio = aspectRatio,
        updatedAtEpochMs = updatedAtEpochMs,
        totalDurationUs = totalDurationUs,
        clipCount = videoClips.size,
        coverClipUri = videoClips.firstOrNull()?.sourceUri,
    )

    companion object {
        private const val PROJECTS_DIR_NAME = "projects"
        private const val PROJECT_FILE_NAME = "project.json"
        private const val PROJECT_TEMP_FILE_NAME = "project.json.tmp"

        fun create(context: Context): FileProjectRepository =
            FileProjectRepository(File(context.filesDir, PROJECTS_DIR_NAME))
    }
}
