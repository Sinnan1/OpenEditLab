package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.engine.AudioClipMetadata
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.engine.ProjectSummary
import com.yourorg.appname.core.engine.VideoClipMetadata
import com.yourorg.appname.core.lyrics.AudioTranscriptionSource
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.lyrics.RawWhisperSegment
import com.yourorg.appname.core.lyrics.TimelineAudioExtractor
import com.yourorg.appname.core.lyrics.TranscriptionThreadMode
import com.yourorg.appname.core.lyrics.WhisperCallback
import com.yourorg.appname.core.lyrics.WhisperModelManager
import com.yourorg.appname.core.lyrics.WhisperNativeBridge
import com.yourorg.appname.core.lyrics.WhisperPreferences
import com.yourorg.appname.core.model.AdjustmentParams
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.LyricStylePreset
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.VideoTransform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
class EditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createSeededRepo(initialProject: Project): FakeProjectRepository =
        FakeProjectRepository().apply { seed(initialProject) }

    private fun emptyProject(id: String = "proj-1"): Project = Project(
        id = id,
        name = "Edit Test",
        aspectRatio = AspectRatio.PORTRAIT_9_16,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
    )

    @Test
    fun bilingualFeedbackCountsOnlyLinesWithEnglishText() {
        val line = LyricCue("a", "Hola", 0, 100, translatedText = "Hello")
        val partial = listOf(line, line.copy(id = "b", translatedText = " "))
        assertEquals("1 of 2 lines translated. Tap the pencil to add missing English.", bilingualSummary(partial))
        assertEquals("1 bilingual line generated", bilingualSummary(listOf(line)))
    }

    @Test
    fun closingSessionDiscardsHistoryAndReloadsRenamedProject() = runTest {
        val repo = createSeededRepo(emptyProject())
        val session = EditorSession()
        val factory = EditorViewModel.factory("proj-1", repo, FakeMediaMetadataReader(emptyMap()))
        val provider = androidx.lifecycle.ViewModelProvider(session, factory)
        val first = provider["proj-1", EditorViewModel::class.java]
        advanceUntilIdle()
        first.onCycleAspectRatio()
        assertTrue(first.saveBeforeExit())
        session.viewModelStore.clear()
        repo.seed(repo.loadProject("proj-1")!!.copy(name = "Renamed"))
        val reopened = provider["proj-1", EditorViewModel::class.java]
        advanceUntilIdle()
        assertTrue(first !== reopened)
        assertEquals("Renamed", reopened.uiState.value.project?.name)
        assertFalse(reopened.uiState.value.canUndo)
        session.viewModelStore.clear()
    }

    @Test
    fun undoAndRedoUseCurrentSaveTime() = runTest {
        val repo = createSeededRepo(emptyProject())
        var now = 2000L
        val vm = EditorViewModel("proj-1", repo, FakeMediaMetadataReader(emptyMap()), clockEpochMs = { now })
        advanceUntilIdle()
        vm.onCycleAspectRatio()
        now = 3000L
        vm.onUndo()
        assertTrue(vm.saveBeforeExit())
        assertEquals(now, repo.loadProject("proj-1")?.updatedAtEpochMs)
        now = 4000L
        vm.onRedo()
        assertTrue(vm.saveBeforeExit())
        assertEquals(now, repo.loadProject("proj-1")?.updatedAtEpochMs)
    }

    @Test
    fun exitWaitsForLatestEditAndKeepsFailedSaveRetryable() = runTest {
        val repo = createSeededRepo(emptyProject()).apply { writeDelay = 50L }
        val vm = editor(repo)
        advanceUntilIdle()
        assertEquals(SaveStatus.IDLE, vm.uiState.value.saveStatus)
        vm.onCycleAspectRatio()
        vm.flushSave()
        advanceTimeBy(1L)
        vm.onCycleAspectRatio()
        assertEquals(SaveStatus.SAVING, vm.uiState.value.saveStatus)
        assertTrue(vm.saveBeforeExit())
        assertEquals(SaveStatus.SAVED, vm.uiState.value.saveStatus)
        assertEquals(AspectRatio.SQUARE_1_1, repo.loadProject("proj-1")?.aspectRatio)
        repo.failures = 2
        vm.onUndo()
        assertFalse(vm.saveBeforeExit())
        assertEquals(SaveStatus.FAILED, vm.uiState.value.saveStatus)
        assertTrue(vm.saveBeforeExit())
        assertEquals(SaveStatus.SAVED, vm.uiState.value.saveStatus)
        assertEquals(AspectRatio.LANDSCAPE_16_9, repo.loadProject("proj-1")?.aspectRatio)
    }

    private fun editor(repo: FakeProjectRepository) = EditorViewModel(
        projectId = "proj-1",
        projectRepository = repo,
        metadataReader = FakeMediaMetadataReader(
            mapOf("video" to VideoClipMetadata(2000000L, 1080, 1920, 0, true)),
            readDelay = 50L,
        ),
    )

    @Test
    fun flushDuringWriteDoesNotCancelSave() = runTest {
        val repo = createSeededRepo(emptyProject()).apply { writeDelay = 50L }
        val vm = editor(repo)
        advanceUntilIdle()
        vm.onCycleAspectRatio()
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 1L)
        vm.flushSave()
        advanceUntilIdle()
        assertEquals(AspectRatio.LANDSCAPE_16_9, repo.loadProject("proj-1")?.aspectRatio)
    }

    @Test
    fun autosaveRetriesTransientFailure() = runTest {
        val repo = createSeededRepo(emptyProject()).apply { failures = 1 }
        val vm = editor(repo)
        advanceUntilIdle()
        vm.onCycleAspectRatio()
        advanceUntilIdle()
        assertEquals(AspectRatio.LANDSCAPE_16_9, repo.loadProject("proj-1")?.aspectRatio)
    }

    @Test
    fun importPreservesEditsMadeWhileReadingMetadata() = runTest {
        val repo = createSeededRepo(emptyProject())
        val vm = editor(repo)
        advanceUntilIdle()
        vm.onImportVideoUris(listOf("video"))
        advanceTimeBy(1L)
        assertTrue(vm.uiState.value.isImporting)
        vm.onCycleAspectRatio()
        advanceUntilIdle()
        val saved = repo.loadProject("proj-1")!!
        assertEquals(1, saved.videoClips.size)
        assertEquals(AspectRatio.LANDSCAPE_16_9, saved.aspectRatio)
    }

    @Test
    fun diamondAndGestureCreateEditableKeysWithUndoAndAutosave() = runTest {
        val repo = createSeededRepo(emptyProject())
        val reader = FakeMediaMetadataReader(mapOf(
            "base" to VideoClipMetadata(5_000_000L, 360, 640, 0, true),
        ))
        val vm = EditorViewModel("proj-1", repo, reader)
        advanceUntilIdle()
        vm.onImportVideoUris(listOf("base"))
        advanceUntilIdle()
        fun clip() = checkNotNull(vm.uiState.value.project).videoClips.single()
        vm.onSelectClip(clip().id)
        vm.onMotionEdit(0, toggle = true, video = clip())
        vm.onMotionEdit(2_000_000, video = clip().copy(transform = VideoTransform(scale = 2f)))
        vm.onMotionEdit(2_000_000, video = clip().copy(transform = VideoTransform(scale = 3f)))
        assertEquals(listOf(0L,2_000_000L), clip().keys.map { it.timeUs })
        assertEquals(3f, clip().keys.last().scale, .001f)
        val draft = CurveDraft(vm.uiState.value.selection, com.yourorg.appname.core.model.MotionTrack(
            clip().keys, 0, 0, 5_000_000), 0, 0, com.yourorg.appname.core.model.MotionCurve(
                com.yourorg.appname.core.model.CurveType.EASE_IN))
        vm.applyCurve(draft)
        assertEquals(draft.curve,clip().keys.first().curve)
        vm.onUndo()
        assertEquals(com.yourorg.appname.core.model.MotionCurve(),clip().keys.first().curve)
        vm.onRedo()
        assertEquals(draft.curve,clip().keys.first().curve)
        vm.onMotionEdit(2_000_000, toggle = true, video = clip())
        assertEquals(1, clip().keys.size)
        vm.onUndo()
        assertEquals(2, clip().keys.size)
        vm.onRedo()
        assertEquals(1, clip().keys.size)
        vm.onUndo()
        advanceUntilIdle()
        assertEquals(clip().keys, repo.loadProject("proj-1")!!.videoClips.single().keys)
    }

    @Test
    fun simultaneousVideoLayersKeepIndependentOrderAndUndoWithoutChangingMainTracks() = runTest {
        val repo = createSeededRepo(emptyProject())
        val reader = FakeMediaMetadataReader(mapOf(
            "base" to VideoClipMetadata(5_000_000L, 360, 640, 0, true),
            "pip" to VideoClipMetadata(4_000_000L, 640, 360, 90, true),
        ))
        val vm = EditorViewModel("proj-1", repo, reader)
        advanceUntilIdle()
        vm.onImportVideoUris(listOf("base"))
        advanceUntilIdle()
        fun project() = checkNotNull(vm.uiState.value.project)
        val base = project()
        repeat(2) {
            vm.onImportVideoOverlayUri("pip", "Layer $it", 2_000_000L)
            advanceUntilIdle()
        }
        val (first, second) = project().imageOverlays.sortedBy { it.zIndex }
        assertEquals(360, first.video?.width)
        assertEquals(640, first.video?.height)
        assertEquals(5_000_000L, first.endUs)
        assertTrue(first.xNorm != second.xNorm)
        vm.onReorderImageOverlay(second.id, false)
        assertEquals(second.id, project().imageOverlays.minBy { it.zIndex }.id)
        vm.onDeleteImageOverlay(first.id)
        assertEquals(second.id, project().imageOverlays.single().id)
        vm.onUndo()
        advanceUntilIdle()
        assertEquals(2, project().imageOverlays.size)
        val style = first.style.copy(feather = .48f, keyColor = 0x123456)
        vm.onApplyLayerStyle(first.copy(xNorm = .01f, style = style))
        fun edited() = project().imageOverlays.single { it.id == first.id }
        assertEquals(first.xNorm, edited().xNorm)
        assertEquals(style, edited().style)
        vm.onUndo()
        assertEquals(first.style, edited().style)
        vm.onRedo()
        assertEquals(style, edited().style)
        assertEquals(second.style, project().imageOverlays.single { it.id == second.id }.style)
        advanceUntilIdle()
        assertEquals(base.videoClips, project().videoClips)
        assertEquals(base.audioClips, project().audioClips)
        assertEquals(base.totalDurationUs, project().totalDurationUs)
    }

    @Test
    fun importVideosAppendsUpdatesDurationAndPersists() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf(
                "file:///a.mp4" to VideoClipMetadata(2_000_000L, 1080, 1920, 0, true),
                "file:///b.mp4" to VideoClipMetadata(3_000_000L, 1920, 1080, 90, false),
            ),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 2_000L },
            idGenerator = { "clip-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4", "file:///b.mp4"))
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 50L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.project?.videoClips?.size)
        assertEquals(5_000_000L, state.project?.totalDurationUs)
        assertTrue(state.canUndo)
        assertFalse(state.canRedo)
        assertEquals(5_000_000L, repo.loadProject("proj-1")?.totalDurationUs)
        assertEquals(false, state.project?.videoClips?.get(1)?.hasAudio)
    }

    @Test
    fun splitAtValidPositionCreatesTwoClipsAndEnablesUndo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf("file:///a.mp4" to VideoClipMetadata(4_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 3_000L },
            idGenerator = { "clip-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4"))
        advanceUntilIdle()

        viewModel.onSplitAtPosition(1_500_000L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        val clips = state.project!!.videoClips
        assertEquals(2, clips.size)
        assertEquals(1_500_000L, clips[0].trimmedDurationUs)
        assertEquals(2_500_000L, clips[1].trimmedDurationUs)
        assertEquals(clips[1].id, state.selectedClipId)
        assertTrue(state.canUndo)
        assertEquals(2, repo.loadProject("proj-1")?.videoClips?.size)
    }

    @Test
    fun deleteSelectedClipRemovesItAndClearsSelection() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf(
                "file:///a.mp4" to VideoClipMetadata(2_000_000L, 1080, 1920, 0, true),
                "file:///b.mp4" to VideoClipMetadata(3_000_000L, 1080, 1920, 0, true),
            ),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 4_000L },
            idGenerator = { "clip-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4", "file:///b.mp4"))
        advanceUntilIdle()

        viewModel.onSelectClip("clip-1")
        viewModel.onDeleteSelectedClip()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.selectedClipId)
        assertEquals(listOf("clip-2"), state.project?.videoClips?.map { it.id })
        assertEquals(3_000_000L, repo.loadProject("proj-1")?.totalDurationUs)
    }

    @Test
    fun undoAndRedoRestoreSnapshotsAndPersist() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf("file:///a.mp4" to VideoClipMetadata(3_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 5_000L },
            idGenerator = { "clip-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4"))
        advanceUntilIdle()
        val afterImport = viewModel.uiState.value.project!!

        viewModel.onCycleAspectRatio()
        advanceUntilIdle()
        val afterRatio = viewModel.uiState.value.project!!
        assertEquals(AspectRatio.LANDSCAPE_16_9, afterRatio.aspectRatio)

        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(afterImport, viewModel.uiState.value.project)
        assertEquals(afterImport, repo.loadProject("proj-1"))
        assertTrue(viewModel.uiState.value.canRedo)

        viewModel.onRedo()
        advanceUntilIdle()
        assertEquals(afterRatio, viewModel.uiState.value.project)
        assertEquals(afterRatio, repo.loadProject("proj-1"))
        assertFalse(viewModel.uiState.value.canRedo)
    }

    @Test
    fun trimClipUpdatesDurationPushesSingleUndoAndIgnoresNoOp() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf("file:///a.mp4" to VideoClipMetadata(4_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 6_000L },
            idGenerator = { "clip-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4"))
        advanceUntilIdle()
        val beforeTrim = viewModel.uiState.value.project!!

        // No-op trim should not alter project or undo stack
        viewModel.onTrimClip("clip-1", 0L, 4_000_000L)
        advanceUntilIdle()
        assertEquals(beforeTrim, viewModel.uiState.value.project)

        // Real trim updates duration, pushes single undo snapshot, and persists
        viewModel.onTrimClip("clip-1", 500_000L, 2_500_000L)
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 50L)
        advanceUntilIdle()

        val afterTrim = viewModel.uiState.value.project!!
        assertEquals(2_000_000L, afterTrim.totalDurationUs)
        assertEquals(500_000L, afterTrim.videoClips.single().trimStartUs)
        assertEquals(2_500_000L, afterTrim.videoClips.single().trimEndUs)
        assertEquals("clip-1", viewModel.uiState.value.selectedClipId)
        assertEquals(2_000_000L, repo.loadProject("proj-1")?.totalDurationUs)

        // Single undo restores full pre-trim state directly (no duplicate no-op entry)
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(beforeTrim, viewModel.uiState.value.project)
        assertEquals(4_000_000L, viewModel.uiState.value.project?.totalDurationUs)
    }

    @Test
    fun updateClipAdjustmentsCommitsSingleUndoPersistsAndIgnoresNoOp() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf("file:///a.mp4" to VideoClipMetadata(3_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 7_000L },
            idGenerator = { "clip-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4"))
        advanceUntilIdle()
        val beforeAdjust = viewModel.uiState.value.project!!

        // No-op neutral commit should not push undo
        viewModel.onUpdateClipAdjustments("clip-1", AdjustmentParams())
        advanceUntilIdle()
        assertEquals(beforeAdjust, viewModel.uiState.value.project)

        val newParams = AdjustmentParams(
            exposure = 0.35f,
            contrast = 0.2f,
            saturation = -0.15f,
            temperature = 0.1f,
            vignette = 0.5f,
        )
        viewModel.onUpdateClipAdjustments("clip-1", newParams)
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 50L)
        advanceUntilIdle()

        assertEquals(newParams, viewModel.uiState.value.project?.videoClips?.single()?.adjustments)
        assertEquals(newParams, repo.loadProject("proj-1")?.videoClips?.single()?.adjustments)

        // Single undo restores neutral adjustments directly
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(AdjustmentParams(), viewModel.uiState.value.project?.videoClips?.single()?.adjustments)
    }

    @Test
    fun applyUpdateRemoveEffectsAndUndoRedo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            mapOf("file:///a.mp4" to VideoClipMetadata(3_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 8_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///a.mp4"))
        advanceUntilIdle()

        // Apply effect
        viewModel.onApplyOrToggleEffect("id-1", "bw_film", 0.85f)
        advanceUntilIdle()
        val afterApply = viewModel.uiState.value.project!!
        assertEquals(listOf("bw_film"), afterApply.videoClips.single().effects.map { it.effectId })
        assertEquals(0.85f, afterApply.videoClips.single().effects.single().intensity)

        // No-op intensity update should NOT push undo
        viewModel.onUpdateEffectIntensity("id-1", "bw_film", 0.85f)
        advanceUntilIdle()
        assertEquals(afterApply, viewModel.uiState.value.project)

        // Real intensity update pushes single undo entry and persists
        viewModel.onUpdateEffectIntensity("id-1", "bw_film", 0.4f)
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 50L)
        advanceUntilIdle()
        assertEquals(0.4f, repo.loadProject("proj-1")?.videoClips?.single()?.effects?.single()?.intensity)

        // Undo restores 0.85f directly (no duplicate no-op entry)
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(0.85f, viewModel.uiState.value.project?.videoClips?.single()?.effects?.single()?.intensity)

        // Redo restores 0.4f
        viewModel.onRedo()
        advanceUntilIdle()
        assertEquals(0.4f, viewModel.uiState.value.project?.videoClips?.single()?.effects?.single()?.intensity)

        // Remove effect
        viewModel.onRemoveEffect("id-1", "bw_film")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.videoClips.single().effects.isEmpty())

        // Undo restores removed effect
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(listOf("bw_film"), viewModel.uiState.value.project!!.videoClips.single().effects.map { it.effectId })
    }

    @Test
    fun setEditDeleteAndUndoLyricCues() = runTest {
        val repo = createSeededRepo(emptyProject())
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = FakeMediaMetadataReader(emptyMap()),
            clockEpochMs = { 9_000L },
        )
        advanceUntilIdle()

        val cues = listOf(
            LyricCue(id = "l1", text = "Hello", startUs = 0L, endUs = 1_000_000L),
            LyricCue(id = "l2", text = "World", startUs = 1_000_000L, endUs = 2_000_000L),
        )
        viewModel.onSetLyricCues(cues)
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 50L)
        advanceUntilIdle()
        assertEquals(cues, repo.loadProject("proj-1")?.lyricCues)

        viewModel.onUpdateLyricCue("l1", "  Updated Hello  ")
        advanceUntilIdle()
        assertEquals("Updated Hello", viewModel.uiState.value.project?.lyricCues?.get(0)?.text)

        viewModel.onDeleteLyricCue("l2")
        advanceUntilIdle()
        assertEquals(listOf("l1"), viewModel.uiState.value.project?.lyricCues?.map { it.id })

        // Undo delete -> restores l2
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(listOf("l1", "l2"), viewModel.uiState.value.project?.lyricCues?.map { it.id })

        // Undo edit -> restores original text
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals("Hello", viewModel.uiState.value.project?.lyricCues?.get(0)?.text)
    }

    @Test
    fun songAtEndOfVideoStartsInsideTimelineAndLyricsFollowTheTrack() = runTest {
        val repo = createSeededRepo(emptyProject())
        val reader = FakeMediaMetadataReader(
            mapOf("video" to VideoClipMetadata(10_000_000L, 1080, 1920, 0, true)),
            audioMap = mapOf("song" to AudioClipMetadata(20_000_000L, "song.mp3")),
        )
        val vm = EditorViewModel("proj-1", repo, reader)
        advanceUntilIdle()
        vm.onImportVideoUris(listOf("video"))
        advanceUntilIdle()
        vm.onImportAudioUri("song", insertPositionUs = 10_000_000L)
        advanceUntilIdle()
        val song = vm.uiState.value.project!!.audioClips.single()
        assertEquals(0L, song.timelineStartUs)
        assertEquals(AudioTranscriptionSource.MUSIC_TRACKS_ONLY, vm.uiState.value.selectedAudioSource)
        vm.onDeleteAudioClip(song.id)
        assertEquals(AudioTranscriptionSource.TIMELINE_MIX, vm.uiState.value.selectedAudioSource)
        vm.onUndo()
        assertEquals(AudioTranscriptionSource.MUSIC_TRACKS_ONLY, vm.uiState.value.selectedAudioSource)
        vm.onSelectAudioSource(AudioTranscriptionSource.TIMELINE_MIX)
        vm.onCycleAspectRatio()
        assertEquals(AudioTranscriptionSource.TIMELINE_MIX, vm.uiState.value.selectedAudioSource)
    }

    @Test
    fun audioLayerImportMoveTrimVolumeDeleteAndUndo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(10_000_000L, 1080, 1920, 0, true)),
            audioMap = mapOf("file:///bgm.m4a" to AudioClipMetadata(6_000_000L, "bgm.m4a")),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 10_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()

        viewModel.onImportAudioUri("file:///bgm.m4a", displayName = "BGM", insertPositionUs = 1_000_000L)
        advanceUntilIdle()

        val audioId = viewModel.uiState.value.selectedAudioClipId!!
        assertEquals(1, viewModel.uiState.value.project?.audioClips?.size)
        assertEquals("BGM", viewModel.uiState.value.project?.audioClips?.single()?.displayName)
        assertEquals(1_000_000L, viewModel.uiState.value.project?.audioClips?.single()?.timelineStartUs)

        viewModel.onMoveAudioClip(audioId, 2_500_000L)
        advanceUntilIdle()
        assertEquals(2_500_000L, viewModel.uiState.value.project?.audioClips?.single()?.timelineStartUs)

        viewModel.onTrimAudioClip(audioId, 500_000L, 4_500_000L)
        advanceUntilIdle()
        assertEquals(4_000_000L, viewModel.uiState.value.project?.audioClips?.single()?.trimmedDurationUs)

        viewModel.onUpdateAudioClipVolume(audioId, 0.4f)
        advanceUntilIdle()
        assertEquals(0.4f, viewModel.uiState.value.project?.audioClips?.single()?.volume)

        viewModel.onDeleteAudioClip(audioId)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.audioClips.isEmpty())
        assertEquals(TimelineSelection.None, viewModel.uiState.value.selection)

        // Undo delete -> restores audio clip
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.project?.audioClips?.size)
    }

    @Test
    fun imageOverlayImportMoveTrimReorderDeleteAndUndo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(10_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 11_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()

        viewModel.onImportImageOverlayUri("file:///logo.png", displayName = "Logo", insertPositionUs = 1_000_000L)
        viewModel.onImportImageOverlayUri("file:///sticker.png", displayName = "Sticker", insertPositionUs = 2_000_000L)
        advanceUntilIdle()

        val overlays = viewModel.uiState.value.project!!.imageOverlays
        assertEquals(2, overlays.size)
        val firstId = overlays[0].id
        val secondId = overlays[1].id
        assertEquals(secondId, viewModel.uiState.value.selectedImageOverlayId)

        viewModel.onMoveImageOverlay(firstId, 3_000_000L)
        advanceUntilIdle()
        assertEquals(3_000_000L, viewModel.uiState.value.project!!.imageOverlays.first { it.id == firstId }.startUs)
        assertEquals(6_000_000L, viewModel.uiState.value.project!!.imageOverlays.first { it.id == firstId }.endUs)

        viewModel.onTrimImageOverlay(firstId, 3_500_000L, 5_000_000L)
        advanceUntilIdle()
        assertEquals(1_500_000L, viewModel.uiState.value.project!!.imageOverlays.first { it.id == firstId }.durationUs)

        viewModel.onReorderImageOverlay(firstId, bringForward = true)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.project!!.imageOverlays.first { it.id == firstId }.zIndex)

        viewModel.onDeleteImageOverlay(firstId)
        advanceUntilIdle()
        assertEquals(listOf(secondId), viewModel.uiState.value.project!!.imageOverlays.map { it.id })

        // Undo delete -> restores first overlay
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.project!!.imageOverlays.size)
    }

    @Test
    fun textOverlayAddUpdateMoveTrimDeleteUndoAndLyricStyle() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(10_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 12_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()

        val draft = viewModel.newTextDraft(1_000_000L)!!
        assertEquals("", draft.text)
        assertEquals(0.5f, draft.yNorm)
        assertTrue(viewModel.uiState.value.project!!.textOverlays.isEmpty())
        val textId = viewModel.onAddTextOverlay(1_000_000L)!!
        advanceUntilIdle()
        assertEquals(textId, viewModel.uiState.value.selectedTextOverlayId)
        assertEquals(1_000_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)
        assertEquals(4_000_000L, viewModel.uiState.value.project!!.textOverlays.single().endUs)

        val currentText = viewModel.uiState.value.project!!.textOverlays.single()
        viewModel.onUpdateTextOverlay(currentText.copy(text = "Big Title", animation = TextAnimation.POP))
        advanceUntilIdle()
        assertEquals("Big Title", viewModel.uiState.value.project!!.textOverlays.single().text)
        assertEquals(TextAnimation.POP, viewModel.uiState.value.project!!.textOverlays.single().animation)

        viewModel.duplicateCanvasLayer()
        advanceUntilIdle()
        val pair = viewModel.uiState.value.project!!.textOverlays
        assertEquals(2, pair.size)
        assertTrue(pair.first().id != pair.last().id)
        assertTrue(pair.first().xNorm != pair.last().xNorm)
        assertEquals(pair.first().text, pair.last().text)
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(textId, viewModel.uiState.value.project!!.textOverlays.single().id)

        viewModel.onMoveTextOverlay(textId, 2_000_000L)
        advanceUntilIdle()
        assertEquals(2_000_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)
        assertEquals(5_000_000L, viewModel.uiState.value.project!!.textOverlays.single().endUs)

        viewModel.onTrimTextOverlay(textId, 2_500_000L, 4_000_000L)
        advanceUntilIdle()
        assertEquals(1_500_000L, viewModel.uiState.value.project!!.textOverlays.single().durationUs)

        val newStyle = LyricStyleConfig(
            preset = LyricStylePreset.BOLD_REEL,
            yNorm = 0.7f,
            textSizeSp = 32f,
        )
        viewModel.onUpdateLyricStyle(newStyle)
        advanceTimeBy(EditorViewModel.AUTO_SAVE_DEBOUNCE_MS + 50L)
        advanceUntilIdle()
        assertEquals(newStyle, repo.loadProject("proj-1")?.lyricStyle)

        viewModel.onDeleteTextOverlay(textId)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.textOverlays.isEmpty())
        assertEquals(TimelineSelection.None, viewModel.uiState.value.selection)

        // Undo delete -> restores text overlay
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.project!!.textOverlays.size)
    }

    @Test
    fun slipAudioClipSourceEnablesMusicModeAndSupportsUndoRedo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///silent.mp4" to VideoClipMetadata(11_600_000L, 1080, 1920, 0, false)),
            audioMap = mapOf("file:///song.m4a" to AudioClipMetadata(285_100_000L, "song.m4a")),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 13_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///silent.mp4"))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.musicModeEnabled)

        viewModel.onImportAudioUri("file:///song.m4a", displayName = "Song", insertPositionUs = 0L)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.musicModeEnabled)
        assertEquals(AudioTranscriptionSource.MUSIC_TRACKS_ONLY, viewModel.uiState.value.selectedAudioSource)

        val audioId = viewModel.uiState.value.selectedAudioClipId!!
        // Slip 285.1s song under 11.6s video to start at 00:16
        viewModel.onSlipAudioClipSource(audioId, 16_000_000L)
        advanceUntilIdle()
        val slipped = viewModel.uiState.value.project!!.audioClips.single()
        assertEquals(0L, slipped.timelineStartUs)
        assertEquals(16_000_000L, slipped.trimStartUs)
        assertEquals(27_600_000L, slipped.trimEndUs)

        // No-op slip with identical offset doesn't break undo stack
        viewModel.onSlipAudioClipSource(audioId, 16_000_000L)
        advanceUntilIdle()

        // Undo restores original 0..285.1s range directly
        viewModel.onUndo()
        advanceUntilIdle()
        val restored = viewModel.uiState.value.project!!.audioClips.single()
        assertEquals(0L, restored.trimStartUs)
        assertEquals(285_100_000L, restored.trimEndUs)

        // Redo restores 16s..27.6s range
        viewModel.onRedo()
        advanceUntilIdle()
        val redone = viewModel.uiState.value.project!!.audioClips.single()
        assertEquals(16_000_000L, redone.trimStartUs)
        assertEquals(27_600_000L, redone.trimEndUs)
    }

    @Test
    fun toggleBeatAtPlayheadAndClearBeatsSupportUndoRedo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(10_000_000L, 1080, 1920, 0, false)),
            audioMap = mapOf("file:///song.m4a" to AudioClipMetadata(30_000_000L, "song.m4a")),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 14_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()
        viewModel.onImportAudioUri("file:///song.m4a", displayName = "Song", insertPositionUs = 0L)
        advanceUntilIdle()

        val audioId = viewModel.uiState.value.selectedAudioClipId!!
        // Slip to start at 5s inside source
        viewModel.onSlipAudioClipSource(audioId, 5_000_000L)
        advanceUntilIdle()

        // Toggle beat at timeline 2s -> source timestamp 7s
        viewModel.onToggleBeatAtPlayhead(audioId, 2_000_000L)
        advanceUntilIdle()
        assertEquals(listOf(7_000_000L), viewModel.uiState.value.project!!.audioClips.single().beatMarkersUs)

        // Toggle near timeline 2.05s -> removes existing 7s dot
        viewModel.onToggleBeatAtPlayhead(audioId, 2_050_000L)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.audioClips.single().beatMarkersUs.isEmpty())

        // Undo restores the 7s marker
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(listOf(7_000_000L), viewModel.uiState.value.project!!.audioClips.single().beatMarkersUs)

        // Clear removes all markers; Undo restores
        viewModel.onClearBeats(audioId)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.audioClips.single().beatMarkersUs.isEmpty())
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(listOf(7_000_000L), viewModel.uiState.value.project!!.audioClips.single().beatMarkersUs)
    }

    @Test
    fun updateAndResetVideoClipTransformSupportUndoRedo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(6_000_000L, 1920, 1080, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 15_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()

        val zoomed = VideoTransform(
            scale = 2.2f,
            offsetXNorm = 0.15f,
            offsetYNorm = -0.1f,
            rotationDegrees = 15f,
        )
        viewModel.onUpdateVideoClipTransform("id-1", zoomed)
        advanceUntilIdle()
        assertEquals(zoomed, viewModel.uiState.value.project!!.videoClips.single().transform)

        // No-op identical update doesn't push duplicate undo entry
        viewModel.onUpdateVideoClipTransform("id-1", zoomed)
        advanceUntilIdle()

        // Reset to identity
        viewModel.onResetVideoClipTransform("id-1")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.videoClips.single().transform.isIdentity)

        // Undo reset -> restores zoomed transform
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(zoomed, viewModel.uiState.value.project!!.videoClips.single().transform)

        // Undo zoom -> restores identity directly
        viewModel.onUndo()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.project!!.videoClips.single().transform.isIdentity)

        // Redo zoom -> restores zoomed transform
        viewModel.onRedo()
        advanceUntilIdle()
        assertEquals(zoomed, viewModel.uiState.value.project!!.videoClips.single().transform)
    }

    @Test
    fun snapAndTrackLinkTogglesRippleLinkedLayersWithAtomicUndo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf(
                "file:///v1.mp4" to VideoClipMetadata(4_000_000L, 1080, 1920, 0, true),
                "file:///v2.mp4" to VideoClipMetadata(4_000_000L, 1080, 1920, 0, true),
            ),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 16_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSnapEnabled)
        assertFalse(viewModel.uiState.value.isTrackLinkEnabled)

        viewModel.onToggleSnap()
        assertFalse(viewModel.uiState.value.isSnapEnabled)
        viewModel.onToggleTrackLink()
        assertTrue(viewModel.uiState.value.isTrackLinkEnabled)

        viewModel.onImportVideoUris(listOf("file:///v1.mp4", "file:///v2.mp4"))
        advanceUntilIdle()
        viewModel.onAddTextOverlay(atPositionUs = 5_000_000L)
        advanceUntilIdle()
        assertEquals(5_000_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)

        // Trim v1 from 4s -> 2.5s (-1.5s) with Track Link ON -> text shifts 5s -> 3.5s
        viewModel.onTrimClip("id-1", 0L, 2_500_000L)
        advanceUntilIdle()
        assertEquals(3_500_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)

        // Atomic Undo reverts BOTH clip trim and text shift together
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(4_000_000L, viewModel.uiState.value.project!!.videoClips[0].trimmedDurationUs)
        assertEquals(5_000_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)

        // Delete v1 (0..4s) with Track Link ON -> text shifts 5s -> 1s
        viewModel.onSelectClip("id-1")
        viewModel.onDeleteSelectedClip()
        advanceUntilIdle()
        assertEquals(1_000_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)

        // Atomic Undo restores v1 and text at 5s
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.project!!.videoClips.size)
        assertEquals(5_000_000L, viewModel.uiState.value.project!!.textOverlays.single().startUs)
    }

    @Test
    fun autoSeekHelperLogicAndAtomicLyricCommit() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(6_000_000L, 1080, 1920, 0, true)),
        )
        val tempModel = java.io.File.createTempFile("fake_model", ".bin").apply {
            writeBytes(ByteArray(16))
            deleteOnExit()
        }
        val fakeBridge = object : WhisperNativeBridge {
            override val loadedVariant: String = "fake"
            override fun initContext(modelPath: String, useFlashAttn: Boolean, dtwPreset: Int): Long = 1L
            override fun transcribe(
                contextPtr: Long,
                samples: FloatArray,
                language: String,
                numThreads: Int,
                musicMode: Boolean,
                translateToEnglish: Boolean,
                callback: WhisperCallback,
            ): Array<RawWhisperSegment> = arrayOf(
                RawWhisperSegment(
                    startUs = 1_800_000L,
                    endUs = 3_200_000L,
                    text = "Hello sky",
                    tokens = emptyList(),
                ),
            )
            override fun cancel() = Unit
            override fun resetCancel() = Unit
            override fun freeContext(contextPtr: Long) = Unit
        }
        val prefs = object : WhisperPreferences {
            override var activeModelFileName: String? = tempModel.name
            override var threadMode: TranscriptionThreadMode = TranscriptionThreadMode.AUTO
            override var skipSilenceGaps: Boolean = false
            override var useAccurateDtw: Boolean = false
        }
        val mockCtx = android.content.ContextWrapper(null)
        val fakeExtractor = object : TimelineAudioExtractor(mockCtx, testDispatcher) {
            override suspend fun extractTimelineAudioResult(
                project: Project,
                source: AudioTranscriptionSource,
                onProgress: (Float) -> Unit,
            ): com.yourorg.appname.core.lyrics.ExtractedAudioResult =
                com.yourorg.appname.core.lyrics.ExtractedAudioResult(
                    samples = FloatArray(16_000) { 0.5f },
                    peakAmplitude = 0.5f,
                    videoTrackSamples = 16_000,
                    audioTrackSamples = 0,
                )
        }
        val generator = OfflineLyricsGenerator(
            context = mockCtx,
            preferences = prefs,
            modelManager = WhisperModelManager(mockCtx, prefs),
            audioExtractor = fakeExtractor,
            inferenceDispatcher = testDispatcher,
            nativeBridge = fakeBridge,
            activeModelProvider = { tempModel },
        )

        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            lyricsGenerator = generator,
            clockEpochMs = { 17_000L },
        )
        advanceUntilIdle()
        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()

        // Case 1: paused at 00:00 (outside 1.8s..3.2s) -> auto-seeks to 1.8s and commits atomically
        viewModel.onGenerateAutoLyrics(currentPlayheadUs = 0L, isPlaying = false)
        advanceUntilIdle()
        val state1 = viewModel.uiState.value
        assertEquals(LyricGenerationState.Idle, state1.lyricGenerationState)
        assertTrue(state1.streamingLyricCues.isEmpty())
        assertEquals(1, state1.project!!.lyricCues.size)
        assertEquals(1_800_000L, state1.pendingSeekUs)
        viewModel.onConsumePendingSeek()
        assertNull(viewModel.uiState.value.pendingSeekUs)

        // Case 2: paused already inside cue (2.2s) -> does NOT auto-seek
        viewModel.onGenerateAutoLyrics(currentPlayheadUs = 2_200_000L, isPlaying = false)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.pendingSeekUs)

        // Case 3: actively playing -> does NOT auto-seek
        viewModel.onGenerateAutoLyrics(currentPlayheadUs = 0L, isPlaying = true)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.pendingSeekUs)
    }

    @Test
    fun applyingTextStylePresetAndRichStylesSupportsUndoRedo() = runTest {
        val repo = createSeededRepo(emptyProject())
        val metadataReader = FakeMediaMetadataReader(
            map = mapOf("file:///v1.mp4" to VideoClipMetadata(6_000_000L, 1080, 1920, 0, true)),
        )
        var nextId = 1
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = metadataReader,
            clockEpochMs = { 18_000L },
            idGenerator = { "id-${nextId++}" },
        )
        advanceUntilIdle()

        viewModel.onImportVideoUris(listOf("file:///v1.mp4"))
        advanceUntilIdle()
        viewModel.onAddTextOverlay(atPositionUs = 1_000_000L)
        advanceUntilIdle()

        val initial = viewModel.uiState.value.project!!.textOverlays.single()
        val neonPreset = TextStylePresets.ALL.first { it.id == "neon_cyan" }
        val presetApplied = neonPreset.apply(initial)
        viewModel.onUpdateTextOverlay(presetApplied)
        advanceUntilIdle()

        val afterPreset = viewModel.uiState.value.project!!.textOverlays.single()
        assertTrue(afterPreset.glow.enabled)
        assertEquals(0xFF00D1FFL, afterPreset.glow.colorArgb)
        assertEquals(com.yourorg.appname.core.model.TextCase.UPPERCASE, afterPreset.textCase)

        val curvedShadow = afterPreset.copy(
            shadow = afterPreset.shadow.copy(enabled = true, distance = 9f, blurRadius = 14f),
            curveAmount = 0.45f,
        )
        viewModel.onUpdateTextOverlay(curvedShadow)
        advanceUntilIdle()
        val afterCurve = viewModel.uiState.value.project!!.textOverlays.single()
        assertTrue(afterCurve.shadow.enabled)
        assertEquals(0.45f, afterCurve.curveAmount, 0.001f)

        // Undo curved shadow -> restores neon preset state
        viewModel.onUndo()
        advanceUntilIdle()
        val undoneCurve = viewModel.uiState.value.project!!.textOverlays.single()
        assertEquals(0f, undoneCurve.curveAmount, 0.001f)
        assertFalse(undoneCurve.shadow.enabled)
        assertTrue(undoneCurve.glow.enabled)

        // Undo preset -> restores initial overlay
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(initial, viewModel.uiState.value.project!!.textOverlays.single())

        // Redo preset + curved shadow
        viewModel.onRedo()
        viewModel.onRedo()
        advanceUntilIdle()
        assertEquals(0.45f, viewModel.uiState.value.project!!.textOverlays.single().curveAmount, 0.001f)
    }

    @Test
    fun bilingualLyricsOpsUndoRedoAndCapCutToolbarModes() = runTest {
        val repo = createSeededRepo(emptyProject())
        val viewModel = EditorViewModel(
            projectId = "proj-1",
            projectRepository = repo,
            metadataReader = FakeMediaMetadataReader(emptyMap()),
            clockEpochMs = { 19_000L },
        )
        advanceUntilIdle()

        // CapCut context-sensitive bottom toolbar mode transitions
        assertEquals(BottomToolbarMode.ROOT, viewModel.uiState.value.bottomToolbarMode)
        viewModel.onSetBottomToolbarMode(BottomToolbarMode.AUDIO_MENU)
        assertEquals(BottomToolbarMode.AUDIO_MENU, viewModel.uiState.value.bottomToolbarMode)
        viewModel.onClearSelection()
        assertEquals(BottomToolbarMode.ROOT, viewModel.uiState.value.bottomToolbarMode)

        viewModel.onSetBottomToolbarMode(BottomToolbarMode.TEXT_MENU)
        assertEquals(BottomToolbarMode.TEXT_MENU, viewModel.uiState.value.bottomToolbarMode)
        viewModel.onSetBottomToolbarMode(BottomToolbarMode.ROOT)
        assertEquals(BottomToolbarMode.ROOT, viewModel.uiState.value.bottomToolbarMode)

        // Bilingual lyric operations + Undo/Redo
        val cues = listOf(
            LyricCue(id = "c1", text = "Salam", startUs = 0L, endUs = 1_500_000L),
            LyricCue(id = "c2", text = "Duniya", startUs = 1_500_000L, endUs = 3_000_000L),
        )
        viewModel.onSetLyricCues(cues)
        advanceUntilIdle()

        viewModel.onUpdateLyricCueTranslation("c1", "Peace")
        advanceUntilIdle()
        assertEquals("Peace", viewModel.uiState.value.project!!.lyricCues[0].translatedText)

        viewModel.onApplyLyricTranslations(
            translationsByCueId = mapOf("c1" to "Hello", "c2" to "World"),
            switchToMode = com.yourorg.appname.core.model.LyricDisplayMode.BILINGUAL_STACKED,
        )
        advanceUntilIdle()
        assertEquals("Hello", viewModel.uiState.value.project!!.lyricCues[0].translatedText)
        assertEquals("World", viewModel.uiState.value.project!!.lyricCues[1].translatedText)
        assertEquals(
            com.yourorg.appname.core.model.LyricDisplayMode.BILINGUAL_STACKED,
            viewModel.uiState.value.project!!.lyricStyle.displayMode,
        )

        viewModel.onSetLyricDisplayMode(com.yourorg.appname.core.model.LyricDisplayMode.TRANSLATED_ONLY)
        advanceUntilIdle()
        assertEquals(
            com.yourorg.appname.core.model.LyricDisplayMode.TRANSLATED_ONLY,
            viewModel.uiState.value.project!!.lyricStyle.displayMode,
        )

        // Undo display mode switch -> back to BILINGUAL_STACKED
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals(
            com.yourorg.appname.core.model.LyricDisplayMode.BILINGUAL_STACKED,
            viewModel.uiState.value.project!!.lyricStyle.displayMode,
        )

        // Undo batch translations -> back to single "Peace" + ORIGINAL_ONLY
        viewModel.onUndo()
        advanceUntilIdle()
        assertEquals("Peace", viewModel.uiState.value.project!!.lyricCues[0].translatedText)
        assertNull(viewModel.uiState.value.project!!.lyricCues[1].translatedText)
        assertEquals(
            com.yourorg.appname.core.model.LyricDisplayMode.ORIGINAL_ONLY,
            viewModel.uiState.value.project!!.lyricStyle.displayMode,
        )
    }

    private class FakeMediaMetadataReader(
        private val map: Map<String, VideoClipMetadata>,
        private val audioMap: Map<String, AudioClipMetadata> = emptyMap(),
        private val readDelay: Long = 0L,
    ) : MediaMetadataReader {
        override suspend fun readVideoMetadata(uriString: String): VideoClipMetadata? {
            kotlinx.coroutines.delay(readDelay)
            return map[uriString]
        }

        override suspend fun readAudioMetadata(uriString: String): AudioClipMetadata? =
            audioMap[uriString]
    }

    private class FakeProjectRepository : ProjectRepository {
        var writeDelay = 0L
        var failures = 0
        private val store = linkedMapOf<String, Project>()

        fun seed(project: Project) {
            store[project.id] = project
        }

        override suspend fun listProjects(): List<ProjectSummary> =
            store.values.map {
                ProjectSummary(
                    id = it.id,
                    name = it.name,
                    aspectRatio = it.aspectRatio,
                    updatedAtEpochMs = it.updatedAtEpochMs,
                    totalDurationUs = it.totalDurationUs,
                    clipCount = it.videoClips.size,
                    coverClipUri = it.videoClips.firstOrNull()?.sourceUri,
                )
            }

        override suspend fun createProject(name: String, aspectRatio: AspectRatio): Project =
            error("Unused in EditorViewModelTest")

        override suspend fun loadProject(projectId: String): Project? = store[projectId]

        override suspend fun saveProject(project: Project) {
            kotlinx.coroutines.delay(writeDelay)
            if (failures > 0) {
                failures--
                error("disk unavailable")
            }
            store[project.id] = project
        }

        override suspend fun renameProject(projectId: String, newName: String): Project? = null

        override suspend fun deleteProject(projectId: String) {
            store.remove(projectId)
        }
    }
}
