package com.yourorg.appname.feature.editor

import android.app.ActivityManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import com.yourorg.appname.core.engine.AndroidThumbnailExtractor
import com.yourorg.appname.core.engine.CompositionCompiler
import com.yourorg.appname.core.engine.ExportManager
import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.MediaUriHelper
import com.yourorg.appname.core.engine.PreviewController
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.engine.ThumbnailExtractor
import com.yourorg.appname.core.lyrics.CpuTopology
import com.yourorg.appname.core.lyrics.DeviceTierRecommender
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.shaders.LiveAdjustmentHolder
import com.yourorg.appname.core.shaders.LiveEffectHolder
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private val EditorCanvas = Color(0xFF000000)
private val EditorDockBg = Color(0xFF0D0D10)
private val EditorSurface = Color(0xFF1A1A20)
private val EditorBorder = Color(0xFF282832)
private val EditorAccent = Color(0xFF00D1FF)
private val EditorOnAccent = Color(0xFF061318)
private val EditorTextPrimary = Color(0xFFF4F4F7)
private val EditorTextMuted = Color(0xFF8A8A98)
private val EditorTextDisabled = Color(0xFF4A4A55)
private val EditorDanger = Color(0xFFFF5C5C)

private const val COMING_NEXT_STEP_MESSAGE = "Coming in next step"

private data class CompositionStructureKey(
    val aspectRatio: AspectRatio,
    val clipKeys: List<ClipStructureKey>,
)

private data class ClipStructureKey(
    val id: String,
    val sourceUri: String,
    val trimStartUs: Long,
    val trimEndUs: Long,
    val hasAudio: Boolean,
    val effectIds: List<String>,
)

@OptIn(UnstableApi::class)
@Composable
fun EditorShellScreen(
    projectId: String,
    repository: ProjectRepository,
    metadataReader: MediaMetadataReader,
    lyricsGenerator: OfflineLyricsGenerator? = null,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val recommendedModelTier = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        DeviceTierRecommender.recommend(
            totalRamBytes = memInfo.totalMem,
            fastCoreCount = CpuTopology.recommendedThreadCount(),
            supportsV82 = CpuTopology.supportsV82OnDevice(),
        )
    }
    val viewModel: EditorViewModel = viewModel(
        key = projectId,
        factory = EditorViewModel.factory(
            projectId = projectId,
            projectRepository = repository,
            metadataReader = metadataReader,
            lyricsGenerator = lyricsGenerator,
            recommendedModelTier = recommendedModelTier,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val compositionCompiler = remember { CompositionCompiler() }
    val previewController = remember(context) { PreviewController(context) }
    val thumbnailExtractor: ThumbnailExtractor = remember(context) {
        AndroidThumbnailExtractor(context)
    }
    val exportManager = remember(context) { ExportManager(context) }
    val liveAdjustmentHolders = remember(projectId) { mutableMapOf<String, LiveAdjustmentHolder>() }
    val liveEffectHolders = remember(projectId) {
        mutableMapOf<Pair<String, String>, LiveEffectHolder>()
    }

    val isPlaying by previewController.isPlaying.collectAsStateWithLifecycle()
    val currentPositionUs by previewController.currentPositionUs.collectAsStateWithLifecycle()
    val playbackError by previewController.playbackError.collectAsStateWithLifecycle()
    val exportState by exportManager.state.collectAsStateWithLifecycle()

    var scrubPositionUs by remember { mutableStateOf<Long?>(null) }
    var showAdjustDrawer by remember { mutableStateOf(false) }
    var showEffectsDrawer by remember { mutableStateOf(false) }
    var showLyricsDrawer by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    val displayedPositionUs = scrubPositionUs ?: currentPositionUs

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val pickModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImportModelUri(uri)
        }
    }

    val pickVideosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            viewModel.setImporting(true)
            val persistedUris = uris.mapNotNull { sourceUri ->
                val clipKey = UUID.randomUUID().toString()
                MediaUriHelper.importVideoUri(
                    context = context,
                    projectId = projectId,
                    clipId = clipKey,
                    sourceUri = sourceUri,
                )?.toString()
            }
            if (persistedUris.isNotEmpty()) {
                viewModel.onImportVideoUris(persistedUris)
            } else {
                viewModel.setImporting(false)
                viewModel.showSnackbar("Could not import selected video(s)")
            }
        }
    }

    fun launchVideoPicker() {
        pickVideosLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
        )
    }

    fun openAdjustDrawer() {
        val currentProject = uiState.project ?: return
        if (currentProject.videoClips.isEmpty()) {
            viewModel.showSnackbar("Tap + to add clips first")
            return
        }
        if (uiState.selectedClipId == null) {
            viewModel.onSelectClipAtPosition(displayedPositionUs)
        }
        showEffectsDrawer = false
        showLyricsDrawer = false
        showAdjustDrawer = true
    }

    fun openEffectsDrawer() {
        val currentProject = uiState.project ?: return
        if (currentProject.videoClips.isEmpty()) {
            viewModel.showSnackbar("Tap + to add clips first")
            return
        }
        if (uiState.selectedClipId == null) {
            viewModel.onSelectClipAtPosition(displayedPositionUs)
        }
        showAdjustDrawer = false
        showLyricsDrawer = false
        showEffectsDrawer = true
    }

    fun openLyricsDrawer() {
        showAdjustDrawer = false
        showEffectsDrawer = false
        showLyricsDrawer = true
    }

    fun openExportAndStart() {
        val currentProject = uiState.project ?: return
        if (currentProject.videoClips.isEmpty()) {
            viewModel.showSnackbar("Add at least one clip to export")
            return
        }
        previewController.pause()
        viewModel.flushSave()
        showAdjustDrawer = false
        showEffectsDrawer = false
        showLyricsDrawer = false
        showExportSheet = true
        exportManager.startExport(
            project = currentProject,
            preset = uiState.exportPreset,
            compiler = compositionCompiler,
        )
    }

    val project = uiState.project
    val currentRatio = project?.aspectRatio ?: AspectRatio.PORTRAIT_9_16
    val totalDurationUs = project?.totalDurationUs ?: 0L
    val hasClips = project?.videoClips?.isNotEmpty() == true
    val selectedClip = remember(project?.videoClips, uiState.selectedClipId) {
        project?.videoClips?.firstOrNull { it.id == uiState.selectedClipId }
    }

    // Close drawers cleanly if the selected clip disappears (e.g. deleted / undone)
    LaunchedEffect(selectedClip) {
        if (selectedClip == null) {
            showAdjustDrawer = false
            showEffectsDrawer = false
        }
    }

    // Sync live GPU holders whenever project clips change (load, commit, undo, redo)
    LaunchedEffect(project?.videoClips) {
        val clips = project?.videoClips ?: return@LaunchedEffect
        val validClipIds = clips.mapTo(HashSet()) { it.id }
        liveAdjustmentHolders.keys.retainAll(validClipIds)

        val validEffectKeys = HashSet<Pair<String, String>>()
        clips.forEach { clip ->
            liveAdjustmentHolders.getOrPut(clip.id) {
                LiveAdjustmentHolder(clip.adjustments)
            }.update(clip.adjustments)

            clip.effects.forEach { node ->
                val key = clip.id to node.effectId
                validEffectKeys.add(key)
                liveEffectHolders.getOrPut(key) {
                    LiveEffectHolder(node.intensity)
                }.update(node.intensity)
            }
        }
        liveEffectHolders.keys.retainAll(validEffectKeys)
    }

    // Recompile Media3 Composition only when structure/trim/ratio/effectIds change
    // (NOT on color slider or effect intensity slider edits)
    val compositionStructureKey = remember(project?.aspectRatio, project?.videoClips) {
        project?.let { p ->
            CompositionStructureKey(
                aspectRatio = p.aspectRatio,
                clipKeys = p.videoClips.map { clip ->
                    ClipStructureKey(
                        id = clip.id,
                        sourceUri = clip.sourceUri,
                        trimStartUs = clip.trimStartUs,
                        trimEndUs = clip.trimEndUs,
                        hasAudio = clip.hasAudio,
                        effectIds = clip.effects.map { it.effectId },
                    )
                },
            )
        }
    }

    LaunchedEffect(compositionStructureKey) {
        val currentProject = project ?: return@LaunchedEffect
        currentProject.videoClips.forEach { clip ->
            liveAdjustmentHolders.getOrPut(clip.id) {
                LiveAdjustmentHolder(clip.adjustments)
            }.update(clip.adjustments)
            clip.effects.forEach { node ->
                liveEffectHolders.getOrPut(clip.id to node.effectId) {
                    LiveEffectHolder(node.intensity)
                }.update(node.intensity)
            }
        }
        runCatching {
            val composition = compositionCompiler.compile(
                project = currentProject,
                targetShortEdgePx = CompositionCompiler.DEFAULT_PREVIEW_SHORT_EDGE_PX,
                liveAdjustmentLookup = { clipId ->
                    liveAdjustmentHolders[clipId]?.provider()
                },
                liveEffectLookup = { clipId, effectId ->
                    liveEffectHolders[clipId to effectId]?.provider()
                },
            )
            previewController.setComposition(
                composition = composition,
                seekPositionUs = currentPositionUs,
                totalDurationUs = currentProject.totalDurationUs,
            )
        }.onFailure { error ->
            viewModel.showSnackbar(
                error.localizedMessage ?: "Failed to prepare video preview",
            )
        }
    }

    DisposableEffect(previewController, thumbnailExtractor, exportManager) {
        onDispose {
            previewController.release()
            thumbnailExtractor.release()
            exportManager.release()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshModelStatus()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        previewController.pause()
        viewModel.flushSave()
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearError()
    }

    LaunchedEffect(playbackError) {
        val message = playbackError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(EditorCanvas)
            .statusBarsPadding()
            .navigationBarsPadding(),
        containerColor = EditorCanvas,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(EditorCanvas),
        ) {
            // 1. Top Bar (48dp)
            EditorTopBar(
                title = project?.name ?: "Untitled Project",
                exportPreset = uiState.exportPreset,
                hasClips = hasClips,
                onClose = {
                    previewController.pause()
                    viewModel.flushSave()
                    onNavigateBack()
                },
                onToggleResolution = viewModel::onToggleExportPreset,
                onExportClick = ::openExportAndStart,
            )

            val visibleLyricCues = if (uiState.streamingLyricCues.isNotEmpty()) {
                uiState.streamingLyricCues
            } else {
                project?.lyricCues.orEmpty()
            }
            val activeLyricCue = remember(visibleLyricCues, displayedPositionUs) {
                visibleLyricCues.firstOrNull { cue ->
                    displayedPositionUs in cue.startUs..cue.endUs
                }
            }

            // 2. Preview Viewport (weight 1f) — SURFACE_TYPE_SURFACE_VIEW required by CompositionPlayer
            EditorPreviewViewport(
                aspectRatio = currentRatio,
                hasClips = hasClips,
                previewController = previewController,
                activeLyricCue = activeLyricCue,
                currentPositionUs = displayedPositionUs,
                onEmptyTap = ::launchVideoPicker,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            // 3. Transport Bar (44dp)
            EditorTransportBar(
                currentPositionUs = displayedPositionUs,
                totalDurationUs = totalDurationUs,
                isPlaying = isPlaying,
                hasClips = hasClips,
                canUndo = uiState.canUndo,
                canRedo = uiState.canRedo,
                onTogglePlayPause = previewController::togglePlayPause,
                onUndo = viewModel::onUndo,
                onRedo = viewModel::onRedo,
            )

            // 4 & 5. Active drawer (Adjust / Effects) OR Filmstrip Timeline + Tool Dock
            when {
                showAdjustDrawer && selectedClip != null -> {
                    AdjustDrawer(
                        currentParams = selectedClip.adjustments,
                        onLiveChange = { updated ->
                            liveAdjustmentHolders
                                .getOrPut(selectedClip.id) { LiveAdjustmentHolder(updated) }
                                .update(updated)
                        },
                        onCommit = { updated ->
                            viewModel.onUpdateClipAdjustments(selectedClip.id, updated)
                        },
                        onDismiss = { showAdjustDrawer = false },
                    )
                }

                showEffectsDrawer && selectedClip != null -> {
                    EffectsDrawer(
                        appliedEffects = selectedClip.effects,
                        onApplyEffect = { effectId, defaultIntensity ->
                            liveEffectHolders
                                .getOrPut(selectedClip.id to effectId) {
                                    LiveEffectHolder(defaultIntensity)
                                }
                                .update(defaultIntensity)
                            viewModel.onApplyOrToggleEffect(selectedClip.id, effectId, defaultIntensity)
                        },
                        onLiveIntensityChange = { effectId, intensity ->
                            liveEffectHolders
                                .getOrPut(selectedClip.id to effectId) {
                                    LiveEffectHolder(intensity)
                                }
                                .update(intensity)
                        },
                        onCommitIntensity = { effectId, intensity ->
                            viewModel.onUpdateEffectIntensity(selectedClip.id, effectId, intensity)
                        },
                        onRemoveEffect = { effectId ->
                            viewModel.onRemoveEffect(selectedClip.id, effectId)
                        },
                        onClearAll = {
                            viewModel.onClearClipEffects(selectedClip.id)
                        },
                        onDismiss = { showEffectsDrawer = false },
                    )
                }

                showLyricsDrawer -> {
                    LyricsDrawer(
                        modelReadyName = uiState.modelReadyName,
                        installedModels = uiState.installedModels,
                        recommendedModelTier = uiState.recommendedModelTier,
                        downloadingTier = uiState.downloadingTier,
                        selectedLanguageCode = uiState.selectedLanguageCode,
                        useDtwTiming = uiState.useDtwTiming,
                        generationState = uiState.lyricGenerationState,
                        lyricCues = project?.lyricCues.orEmpty(),
                        streamingCues = uiState.streamingLyricCues,
                        onSelectLanguage = viewModel::onSelectLanguage,
                        onToggleUseDtw = viewModel::onToggleUseDtwTiming,
                        onSelectActiveModel = viewModel::onSelectActiveModel,
                        onDownloadTier = viewModel::onDownloadModel,
                        onImportLocalModel = {
                            pickModelLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        onGenerateLyrics = viewModel::onGenerateAutoLyrics,
                        onCancel = viewModel::onCancelAutoLyrics,
                        onSeekToCue = { startUs -> previewController.seekToUs(startUs) },
                        onEditCue = viewModel::onUpdateLyricCue,
                        onDeleteCue = viewModel::onDeleteLyricCue,
                        onClearAll = viewModel::onClearLyrics,
                        onDismiss = { showLyricsDrawer = false },
                    )
                }

                else -> {
                    FilmstripTimeline(
                        clips = project?.videoClips.orEmpty(),
                        selectedClipId = uiState.selectedClipId,
                        currentPositionUs = currentPositionUs,
                        totalDurationUs = totalDurationUs,
                        isPlaying = isPlaying,
                        isImporting = uiState.isImporting,
                        thumbnailExtractor = thumbnailExtractor,
                        onPausePlayback = previewController::pause,
                        onSeekToUs = previewController::seekToUs,
                        onScrubPositionChanged = { scrubPositionUs = it },
                        onSelectClip = viewModel::onSelectClip,
                        onTrimClip = viewModel::onTrimClip,
                        onAddClipClick = ::launchVideoPicker,
                        onAddAudioClick = { viewModel.showSnackbar(COMING_NEXT_STEP_MESSAGE) },
                    )

                    EditorToolDock(
                        hasSelectedClip = uiState.selectedClipId != null,
                        aspectRatio = currentRatio,
                        onBackClick = { viewModel.onSelectClip(null) },
                        onEditClick = { viewModel.onSelectClipAtPosition(displayedPositionUs) },
                        onSplitClick = { viewModel.onSplitAtPosition(displayedPositionUs) },
                        onDeleteClick = viewModel::onDeleteSelectedClip,
                        onAdjustClick = ::openAdjustDrawer,
                        onEffectsClick = ::openEffectsDrawer,
                        onTextClick = ::openLyricsDrawer,
                        onRatioClick = viewModel::onCycleAspectRatio,
                        onStubClick = { viewModel.showSnackbar(COMING_NEXT_STEP_MESSAGE) },
                    )
                }
            }
        }
    }

    if (showExportSheet) {
        ExportSheet(
            exportState = exportState,
            preset = uiState.exportPreset,
            totalDurationUs = totalDurationUs,
            onStartExport = {
                val currentProject = uiState.project ?: return@ExportSheet
                exportManager.startExport(
                    project = currentProject,
                    preset = uiState.exportPreset,
                    compiler = compositionCompiler,
                )
            },
            onCancelExport = exportManager::cancel,
            onDismiss = {
                exportManager.reset()
                showExportSheet = false
            },
        )
    }
}

@Composable
private fun EditorTopBar(
    title: String,
    exportPreset: ExportPreset,
    hasClips: Boolean,
    onClose: () -> Unit,
    onToggleResolution: () -> Unit,
    onExportClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close editor",
                tint = EditorTextPrimary,
            )
        }

        Text(
            text = title,
            color = EditorTextPrimary.copy(alpha = 0.85f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
        )

        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggleResolution),
            shape = RoundedCornerShape(6.dp),
            color = EditorSurface,
            border = BorderStroke(1.dp, EditorBorder),
        ) {
            Text(
                text = exportPreset.label,
                color = EditorTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onExportClick),
            shape = RoundedCornerShape(8.dp),
            color = if (hasClips) EditorAccent else EditorAccent.copy(alpha = 0.45f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Upload,
                    contentDescription = "Export",
                    tint = EditorOnAccent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Export",
                    color = EditorOnAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun EditorPreviewViewport(
    aspectRatio: AspectRatio,
    hasClips: Boolean,
    previewController: PreviewController,
    activeLyricCue: LyricCue?,
    currentPositionUs: Long,
    onEmptyTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ratioValue = aspectRatio.widthRatio.toFloat() / aspectRatio.heightRatio.toFloat()
    Box(
        modifier = modifier
            .background(EditorCanvas)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(ratioValue, matchHeightConstraintsFirst = ratioValue < 1f)
                .background(Color(0xFF0A0A0D))
                .border(1.dp, EditorBorder)
                .then(
                    if (!hasClips) Modifier.clickable(onClick = onEmptyTap) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (hasClips) {
                PlayerSurface(
                    player = previewController.player,
                    surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                    modifier = Modifier.fillMaxSize(),
                )
                if (activeLyricCue != null) {
                    LiveLyricOverlay(
                        cue = activeLyricCue,
                        currentPositionUs = currentPositionUs,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = EditorTextMuted,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap + to add clips",
                        color = EditorTextMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${aspectRatio.widthRatio}:${aspectRatio.heightRatio}",
                        color = EditorTextDisabled,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveLyricOverlay(
    cue: LyricCue,
    currentPositionUs: Long,
    modifier: Modifier = Modifier,
) {
    val annotated = remember(cue, currentPositionUs) {
        buildAnnotatedString {
            if (cue.words.isEmpty()) {
                append(cue.text)
            } else {
                cue.words.forEachIndexed { index, word ->
                    if (index > 0) append(' ')
                    val isActive = currentPositionUs in word.startUs..word.endUs
                    if (isActive) {
                        withStyle(
                            SpanStyle(
                                color = EditorAccent,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                        ) {
                            append(word.text)
                        }
                    } else {
                        withStyle(
                            SpanStyle(
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            ),
                        ) {
                            append(word.text)
                        }
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = annotated,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EditorTransportBar(
    currentPositionUs: Long,
    totalDurationUs: Long,
    isPlaying: Boolean,
    hasClips: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onTogglePlayPause: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(EditorCanvas)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${formatDurationUs(currentPositionUs)} / ${formatDurationUs(totalDurationUs)}",
            color = if (hasClips) EditorTextPrimary else EditorTextMuted,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )

        IconButton(onClick = onTogglePlayPause, enabled = hasClips) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = if (hasClips) EditorTextPrimary else EditorTextDisabled,
                modifier = Modifier.size(28.dp),
            )
        }

        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onUndo, enabled = canUndo) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = if (canUndo) EditorTextPrimary else EditorTextDisabled,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onRedo, enabled = canRedo) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = if (canRedo) EditorTextPrimary else EditorTextDisabled,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EditorToolDock(
    hasSelectedClip: Boolean,
    aspectRatio: AspectRatio,
    onBackClick: () -> Unit,
    onEditClick: () -> Unit,
    onSplitClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onAdjustClick: () -> Unit,
    onEffectsClick: () -> Unit,
    onTextClick: () -> Unit,
    onRatioClick: () -> Unit,
    onStubClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(EditorDockBg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (hasSelectedClip) {
            DockToolItem(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                label = "Back",
                onClick = onBackClick,
            )
            DockToolItem(
                icon = Icons.Rounded.ContentCut,
                label = "Split",
                onClick = onSplitClick,
            )
            DockToolItem(
                icon = Icons.Rounded.DeleteOutline,
                label = "Delete",
                tint = EditorDanger,
                onClick = onDeleteClick,
            )
            DockToolItem(
                icon = Icons.Rounded.Tune,
                label = "Adjust",
                onClick = onAdjustClick,
            )
            DockToolItem(
                icon = Icons.Rounded.AutoAwesome,
                label = "Effects",
                onClick = onEffectsClick,
            )
        } else {
            DockToolItem(icon = Icons.Rounded.ContentCut, label = "Edit", onClick = onEditClick)
            DockToolItem(icon = Icons.Rounded.MusicNote, label = "Audio", onClick = onStubClick)
            DockToolItem(icon = Icons.Rounded.TextFields, label = "Text", onClick = onTextClick)
            DockToolItem(icon = Icons.Rounded.AutoAwesome, label = "Effects", onClick = onEffectsClick)
            DockToolItem(icon = Icons.Rounded.Tune, label = "Adjust", onClick = onAdjustClick)
            DockToolItem(
                icon = Icons.Rounded.AspectRatio,
                label = "${aspectRatio.widthRatio}:${aspectRatio.heightRatio}",
                tint = EditorAccent,
                onClick = onRatioClick,
            )
        }
    }
}

@Composable
private fun DockToolItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = EditorTextPrimary,
) {
    Column(
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = if (tint == EditorTextPrimary) EditorTextMuted else tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun formatDurationUs(durationUs: Long): String {
    val totalSeconds = (durationUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
