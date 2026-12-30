package com.yourorg.appname.core.lyrics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WhisperModelManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun settingsImportKeepsProviderTierAndUnnamedFilesCannotReplaceSmall() {
        val manager = WhisperModelManager.forDirectoryForTest(tempFolder.newFolder(), InMemoryWhisperPreferences())
        val tiny = WhisperModelTier.TINY_Q5_1.fileName
        assertEquals(tiny, manager.importedModelName(null) { tiny })
        assertEquals("my_model.bin", manager.importedModelName("my model") { error("unexpected lookup") })
        val unnamed = manager.importedModelName(null) { null }
        assertTrue(unnamed.endsWith(".bin"))
        assertNull(WhisperModelTier.fromFileName(unnamed))
        assertFalse(unnamed == manager.importedModelName("") { "" })
    }

    @Test
    fun listsInstalledModelsSortedByQualityRankAndPicksBestAsActive() = runTest {
        val dir = tempFolder.newFolder("models")
        File(dir, WhisperModelTier.TINY_Q5_1.fileName).writeBytes(ByteArray(32))
        File(dir, WhisperModelTier.SMALL_Q5_1.fileName).writeBytes(ByteArray(64))
        File(dir, "custom-urdu.bin").writeBytes(ByteArray(48))
        File(dir, "ignore.txt").writeBytes(ByteArray(16))

        val prefs = InMemoryWhisperPreferences()
        val manager = WhisperModelManager.forDirectoryForTest(dir, prefs)

        val installed = manager.listInstalledModels()
        assertEquals(
            listOf(
                WhisperModelTier.SMALL_Q5_1.fileName,
                WhisperModelTier.TINY_Q5_1.fileName,
                "custom-urdu.bin",
            ),
            installed.map { it.fileName },
        )
        assertTrue(installed.first().isActive)
        assertEquals(WhisperModelTier.SMALL_Q5_1.fileName, prefs.activeModelFileName)
        assertEquals(WhisperModelTier.SMALL_Q5_1.fileName, manager.getActiveModelFile()?.name)
    }

    @Test
    fun setActiveModelPersistsValidChoiceAndRejectsInvalidOrTraversalNames() = runTest {
        val dir = tempFolder.newFolder("models")
        File(dir, WhisperModelTier.TINY_Q5_1.fileName).writeBytes(ByteArray(32))
        File(dir, WhisperModelTier.BASE_Q5_1.fileName).writeBytes(ByteArray(40))

        val prefs = InMemoryWhisperPreferences()
        val manager = WhisperModelManager.forDirectoryForTest(dir, prefs)

        assertTrue(manager.setActiveModel(WhisperModelTier.TINY_Q5_1.fileName))
        assertEquals(WhisperModelTier.TINY_Q5_1.fileName, manager.getActiveModelFile()?.name)
        assertTrue(manager.listInstalledModels().first { it.fileName == WhisperModelTier.TINY_Q5_1.fileName }.isActive)

        assertFalse(manager.setActiveModel("missing.bin"))
        assertFalse(manager.setActiveModel("../escape.bin"))
        assertEquals(WhisperModelTier.TINY_Q5_1.fileName, manager.getActiveModelFile()?.name)
    }

    @Test
    fun deletingActiveModelFallsBackToNextInstalledAndClearsWhenEmpty() = runTest {
        val dir = tempFolder.newFolder("models")
        File(dir, WhisperModelTier.BASE_Q5_1.fileName).writeBytes(ByteArray(40))
        File(dir, WhisperModelTier.SMALL_Q5_1.fileName).writeBytes(ByteArray(64))

        val prefs = InMemoryWhisperPreferences(activeModelFileName = WhisperModelTier.SMALL_Q5_1.fileName)
        val manager = WhisperModelManager.forDirectoryForTest(dir, prefs)

        assertTrue(manager.deleteModel(WhisperModelTier.SMALL_Q5_1.fileName))
        assertEquals(WhisperModelTier.BASE_Q5_1.fileName, prefs.activeModelFileName)
        assertEquals(WhisperModelTier.BASE_Q5_1.fileName, manager.getActiveModelFile()?.name)

        assertTrue(manager.deleteModel(WhisperModelTier.BASE_Q5_1.fileName))
        assertNull(prefs.activeModelFileName)
        assertNull(manager.getActiveModelFile())
        assertTrue(manager.listInstalledModels().isEmpty())
    }
}
