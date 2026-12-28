package com.yourorg.appname.core.engine

import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.VideoClip
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileProjectRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parallelWritesAndRenameProduceOneCompleteProject() = runTest {
        val repo = FileProjectRepository(tempFolder.root)
        val original = repo.createProject("Old", AspectRatio.SQUARE_1_1)
        coroutineScope {
            repeat(12) {
                launch {
                    repo.saveProject(original.copy(aspectRatio = AspectRatio.LANDSCAPE_16_9))
                }
            }
            launch { repo.renameProject(original.id, "New") }
        }
        val saved = repo.loadProject(original.id)!!
        assertEquals("New", saved.name)
        assertEquals(AspectRatio.LANDSCAPE_16_9, saved.aspectRatio)
    }

    @Test
    fun staleEditorCannotUndoRename() = runTest {
        val repo = FileProjectRepository(tempFolder.root)
        val old = repo.createProject("Old", AspectRatio.SQUARE_1_1)
        repo.renameProject(old.id, "New")
        repo.saveProject(old.copy(aspectRatio = AspectRatio.PORTRAIT_9_16))
        val saved = repo.loadProject(old.id)!!
        assertEquals("New", saved.name)
        assertEquals(AspectRatio.PORTRAIT_9_16, saved.aspectRatio)
    }

    @Test
    fun pendingSaveCannotResurrectDeletedProject() = runTest {
        val repo = FileProjectRepository(tempFolder.root)
        val old = repo.createProject("Old", AspectRatio.SQUARE_1_1)
        repo.deleteProject(old.id)
        runCatching { repo.saveProject(old) }
        assertNull(repo.loadProject(old.id))
        assertFalse(File(tempFolder.root, old.id).exists())
    }

    @Test
    fun createSaveLoadRenameListDeleteLifecycle() = runTest {
        var fakeTime = 1_000L
        val rootDir = File(tempFolder.root, "projects")
        val repo = FileProjectRepository(
            projectsRootDir = rootDir,
            clockEpochMs = { fakeTime++ },
        )

        val first = repo.createProject("First", AspectRatio.PORTRAIT_9_16)
        fakeTime = 5_000L
        val second = repo.createProject("Second", AspectRatio.SQUARE_1_1)

        val listed = repo.listProjects()
        assertEquals(listOf(second.id, first.id), listed.map { it.id })
        assertEquals(AspectRatio.SQUARE_1_1, listed.first().aspectRatio)

        val updatedFirst = first.copy(
            updatedAtEpochMs = 9_000L,
            videoClips = listOf(
                VideoClip(
                    id = "clip-1",
                    sourceUri = "content://video/1",
                    sourceDurationUs = 4_000_000L,
                ),
            ),
        )
        repo.saveProject(updatedFirst)

        // Ensure atomic write left no dangling temp file
        val projectDir = File(rootDir, first.id)
        assertTrue(File(projectDir, "project.json").exists())
        assertFalse(File(projectDir, "project.json.tmp").exists())

        val loaded = repo.loadProject(first.id)
        assertEquals(updatedFirst, loaded)

        val reordered = repo.listProjects()
        assertEquals(listOf(first.id, second.id), reordered.map { it.id })
        assertEquals(4_000_000L, reordered.first().totalDurationUs)
        assertEquals(1, reordered.first().clipCount)
        assertEquals("content://video/1", reordered.first().coverClipUri)

        val renamed = repo.renameProject(second.id, "Second Renamed")
        assertNotNull(renamed)
        assertEquals("Second Renamed", renamed?.name)
        assertEquals("Second Renamed", repo.loadProject(second.id)?.name)

        repo.deleteProject(first.id)
        assertNull(repo.loadProject(first.id))
        assertFalse(projectDir.exists())
        assertEquals(listOf(second.id), repo.listProjects().map { it.id })
    }

    @Test
    fun handlesMissingAndCorruptProjectsGracefully() = runTest {
        val rootDir = File(tempFolder.root, "projects")
        val repo = FileProjectRepository(projectsRootDir = rootDir)

        // Non-existent root dir
        assertTrue(repo.listProjects().isEmpty())
        assertNull(repo.loadProject("does-not-exist"))
        assertNull(repo.renameProject("does-not-exist", "New Name"))
        repo.deleteProject("does-not-exist")

        // Corrupt JSON directory alongside a valid project
        val valid = repo.createProject("Valid", AspectRatio.LANDSCAPE_16_9)
        val corruptDir = File(rootDir, "corrupt-id").apply { mkdirs() }
        File(corruptDir, "project.json").writeText("{ not valid json !!!")

        assertNull(repo.loadProject("corrupt-id"))
        assertEquals(listOf(valid.id), repo.listProjects().map { it.id })

        // Rejects path traversal safely
        assertNull(repo.loadProject("../etc"))
        assertNull(repo.renameProject("../etc", "Nope"))
    }
}
