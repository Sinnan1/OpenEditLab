package com.yourorg.appname.feature.projects

import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.engine.ProjectSummary
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun refreshLoadsProjectsSortedDescending() = runTest {
        val repo = FakeProjectRepository()
        val older = repo.seed("Older", AspectRatio.PORTRAIT_9_16, updatedAtEpochMs = 1_000L)
        val newer = repo.seed("Newer", AspectRatio.LANDSCAPE_16_9, updatedAtEpochMs = 5_000L)

        val viewModel = ProjectsViewModel(repo)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
        assertEquals(listOf(newer.id, older.id), state.projects.map { it.id })
    }

    @Test
    fun createProjectDefaultsBlankNameAndInvokesCallback() = runTest {
        val repo = FakeProjectRepository()
        val viewModel = ProjectsViewModel(repo)
        advanceUntilIdle()

        var createdId: String? = null
        viewModel.showCreateDialog()
        assertTrue(viewModel.uiState.value.showCreateDialog)

        viewModel.createProject("   ", AspectRatio.SQUARE_1_1) { id ->
            createdId = id
        }
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.showCreateDialog)
        assertEquals(1, state.projects.size)
        assertEquals(createdId, state.projects.single().id)
        assertEquals(ProjectsViewModel.DEFAULT_PROJECT_NAME, state.projects.single().name)
        assertEquals(AspectRatio.SQUARE_1_1, state.projects.single().aspectRatio)
    }

    @Test
    fun createProjectTrimsCustomName() = runTest {
        val repo = FakeProjectRepository()
        val viewModel = ProjectsViewModel(repo)
        advanceUntilIdle()

        viewModel.createProject("  Trip Reel  ", AspectRatio.PORTRAIT_9_16) {}
        advanceUntilIdle()

        assertEquals("Trip Reel", viewModel.uiState.value.projects.single().name)
    }

    @Test
    fun renameProjectIgnoresBlankAndUpdatesValidName() = runTest {
        val repo = FakeProjectRepository()
        val project = repo.seed("Original", AspectRatio.PORTRAIT_9_16, updatedAtEpochMs = 1_000L)
        val viewModel = ProjectsViewModel(repo)
        advanceUntilIdle()

        viewModel.renameProject(project.id, "   ")
        advanceUntilIdle()
        assertEquals("Original", viewModel.uiState.value.projects.single().name)

        viewModel.renameProject(project.id, "Renamed Reel")
        advanceUntilIdle()
        assertEquals("Renamed Reel", viewModel.uiState.value.projects.single().name)
        assertNull(viewModel.uiState.value.projectToRename)
    }

    @Test
    fun deleteProjectRemovesAndRefreshes() = runTest {
        val repo = FakeProjectRepository()
        val project = repo.seed("To Delete", AspectRatio.PORTRAIT_9_16, updatedAtEpochMs = 1_000L)
        val viewModel = ProjectsViewModel(repo)
        advanceUntilIdle()

        viewModel.deleteProject(project.id)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.projects.isEmpty())
        assertNull(viewModel.uiState.value.projectToDelete)
    }

    @Test
    fun repositoryFailureSetsErrorAndClearErrorResetsIt() = runTest {
        val repo = FakeProjectRepository(shouldFailList = true)
        val viewModel = ProjectsViewModel(repo)
        advanceUntilIdle()

        assertEquals("Disk unavailable", viewModel.uiState.value.errorMessage)

        viewModel.clearError()
        assertNull(viewModel.uiState.value.errorMessage)
    }

    private class FakeProjectRepository(
        private val shouldFailList: Boolean = false,
    ) : ProjectRepository {
        private val store = linkedMapOf<String, Project>()
        private var counter = 1L

        fun seed(
            name: String,
            aspectRatio: AspectRatio,
            updatedAtEpochMs: Long,
        ): Project {
            val id = "p-${counter++}"
            val project = Project(
                id = id,
                name = name,
                aspectRatio = aspectRatio,
                createdAtEpochMs = updatedAtEpochMs,
                updatedAtEpochMs = updatedAtEpochMs,
            )
            store[id] = project
            return project
        }

        override suspend fun listProjects(): List<ProjectSummary> {
            if (shouldFailList) error("Disk unavailable")
            return store.values
                .sortedByDescending { it.updatedAtEpochMs }
                .map { project ->
                    ProjectSummary(
                        id = project.id,
                        name = project.name,
                        aspectRatio = project.aspectRatio,
                        updatedAtEpochMs = project.updatedAtEpochMs,
                        totalDurationUs = project.totalDurationUs,
                        clipCount = project.videoClips.size,
                        coverClipUri = project.videoClips.firstOrNull()?.sourceUri,
                    )
                }
        }

        override suspend fun createProject(name: String, aspectRatio: AspectRatio): Project =
            seed(name, aspectRatio, updatedAtEpochMs = 10_000L + counter)

        override suspend fun loadProject(projectId: String): Project? = store[projectId]

        override suspend fun saveProject(project: Project) {
            store[project.id] = project
        }

        override suspend fun renameProject(projectId: String, newName: String): Project? {
            val existing = store[projectId] ?: return null
            val updated = existing.copy(name = newName, updatedAtEpochMs = existing.updatedAtEpochMs + 1)
            store[projectId] = updated
            return updated
        }

        override suspend fun deleteProject(projectId: String) {
            store.remove(projectId)
        }
    }
}
