package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.engine.PreviewSettings
import com.yourorg.appname.core.engine.PreviewQuality
import com.yourorg.appname.core.engine.devicePreviewBudget
import com.yourorg.appname.core.engine.PreviewProxies
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import com.yourorg.appname.core.model.*
import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.FlipToFront
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import com.yourorg.appname.core.lyrics.LyricGenerationMode
import com.yourorg.appname.core.lyrics.OfflineLyricsGenerator
import com.yourorg.appname.core.lyrics.beats.AudioBeatAnalyzer
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.VideoClip
import com.yourorg.appname.core.model.VideoTransform
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.LiveOverlayTransformHolder
import com.yourorg.appname.core.overlays.LiveTextTransformHolder
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import com.yourorg.appname.core.shaders.LiveAdjustmentHolder
import com.yourorg.appname.core.shaders.LiveEffectHolder
import com.yourorg.appname.core.shaders.LiveVideoTransformHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val EditorCanvas = Color(0xFF000000)
private val EditorDockBg = Color(0xFF171719)
private val EditorSurface = Color(0xFF242426)
private val EditorBorder = Color(0xFF373739)
private val EditorAccent = Color(0xFF00D1FF)
private val EditorOnAccent = Color(0xFF061318)
private val EditorTextPrimary = Color(0xFFF4F4F7)
private val EditorTextMuted = Color(0xFFC7C7CA)
private val EditorTextDisabled = Color(0xFF686A78)
private val EditorDanger = Color(0xFFFF5C5C)

/** Retain the active editor across rotation, but discard its history on exit. */
internal class EditorSession : ViewModel(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    override fun onCleared() = viewModelStore.clear()
}

@OptIn(UnstableApi::class)
@Composable
fun EditorShellScreen(
    projectId: String,
    repository: ProjectRepository,
    metadataReader: MediaMetadataReader,
    lyricsGenerator: OfflineLyricsGenerator? = null,
    overlayBitmapCache: OverlayBitmapCache? = null,
    fontRegistry: FontRegistry? = null,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resolvedFontRegistry = fontRegistry ?: remember(context) { FontRegistry(context) }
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
    val audioBeatAnalyzer = remember(context) { AudioBeatAnalyzer(context) }
    val session: EditorSession = viewModel()
    val viewModel: EditorViewModel = viewModel(
        viewModelStoreOwner = session,
        key = projectId,
        factory = EditorViewModel.factory(
            projectId = projectId,
            projectRepository = repository,
            metadataReader = metadataReader,
            lyricsGenerator = lyricsGenerator,
            audioBeatAnalyzer = audioBeatAnalyzer,
            fontRegistry = resolvedFontRegistry,
            recommendedModelTier = recommendedModelTier,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val compositionCompiler = remember { CompositionCompiler() }
    val previewController = remember(context) { PreviewController(context) }
    val thumbnailExtractor: ThumbnailExtractor = remember(context) {
        AndroidThumbnailExtractor(context)
    }
    val resolvedOverlayCache = overlayBitmapCache ?: remember(context) {
        OverlayBitmapCache(context)
    }
    val exportManager = remember(context) { ExportManager(context) }
    val liveAdjustmentHolders = remember(projectId) { mutableMapOf<String, LiveAdjustmentHolder>() }
    val liveVideoTransformHolders = remember(projectId) { mutableMapOf<String, LiveVideoTransformHolder>() }
    val liveEffectHolders = remember(projectId) {
        mutableMapOf<Pair<String, String>, LiveEffectHolder>()
    }
    val liveOverlayTransformHolder = remember(projectId) { LiveOverlayTransformHolder() }
    val liveTextTransformHolder = remember(projectId) { LiveTextTransformHolder() }
    var curveDraft by remember(projectId) { mutableStateOf<CurveDraft?>(null) }
    var cutDraft by remember(projectId) { mutableStateOf<CutDraft?>(null) }
    fun finishCut(save: Boolean) {
        val draft = cutDraft ?: return
        previewController.pause()
        if (save) viewModel.applyTransition(draft)
        cutDraft = null
        previewController.seekToUs(draft.centerUs)
    }
    val project = remember(uiState.project, curveDraft, cutDraft) {
        uiState.project?.let { cutDraft?.applyTo(it) ?: curveDraft?.applyTo(it) ?: it }
    }
    fun finishCurve(save: Boolean) {
        val draft = curveDraft ?: return
        if (save) viewModel.applyCurve(draft)
        curveDraft = null
        previewController.seekToUs(draft.returnUs)
    }
    val latestImageOverlays = rememberUpdatedState(project?.imageOverlays.orEmpty())
    val latestTextOverlays = rememberUpdatedState(project?.textOverlays.orEmpty())
    val latestLyricCues = rememberUpdatedState(
        if (uiState.streamingLyricCues.isNotEmpty()) {
            uiState.streamingLyricCues
        } else {
            uiState.project?.lyricCues.orEmpty()
        },
    )
    var liveLyricStyleOverride by remember(projectId) { mutableStateOf<LyricStyleConfig?>(null) }
    val latestLyricStyle = rememberUpdatedState(
        liveLyricStyleOverride ?: uiState.project?.lyricStyle ?: LyricStyleConfig(),
    )

    val isPlaying by previewController.isPlaying.collectAsStateWithLifecycle()
    val playbackPosition = previewController.currentPositionUs.collectAsStateWithLifecycle()
    val playbackError by previewController.playbackError.collectAsStateWithLifecycle()
    val exportState by exportManager.state.collectAsStateWithLifecycle()

    var scrubPositionUs by remember { mutableStateOf<Long?>(null) }
    var showAdjustDrawer by remember { mutableStateOf(false) }
    var showEffectsDrawer by remember { mutableStateOf(false) }
    var showLyricsDrawer by remember { mutableStateOf(false) }
    var showLyricStyleDrawer by remember { mutableStateOf(false) }
    var showTextEditorDrawer by remember { mutableStateOf(false) }
    var textEntryTab by remember { mutableStateOf(TextEditorTab.TEXT) }
    var isFullscreenPreview by remember { mutableStateOf(false) }
    var showVolumeDrawer by remember { mutableStateOf(false) }
    var showAudioOffsetDrawer by remember { mutableStateOf(false) }
    var showBeatsDrawer by remember { mutableStateOf(false) }
    var showOpacityDrawer by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var liveOverlayPreview by remember { mutableStateOf<ImageOverlay?>(null) }
    // Read the clock only where it is displayed, or at the moment an edit is applied.
    val displayedPositionUs by remember(playbackPosition) {
        derivedStateOf { scrubPositionUs ?: playbackPosition.value }
    }
    val transportSeconds by remember(playbackPosition) {
        derivedStateOf { displayedPositionUs / 1_000_000L }
    }
    var studio by remember { mutableStateOf<StudioTab?>(null) }
    fun finishStudio(commit: Boolean) {
        if (studio == null) return
        if (commit) liveOverlayPreview?.let { viewModel.onMotionEdit(displayedPositionUs, image = it) }
        studio = null
        liveOverlayPreview = null
        liveOverlayTransformHolder.setOverride(null)
        previewController.refreshCurrentFrame()
    }
    var liveTextPreview by remember { mutableStateOf<TextOverlay?>(null) }
    var pendingText by remember(projectId) { mutableStateOf<TextOverlay?>(null) }
    val latestPending = rememberUpdatedState(pendingText)
    fun finishText() {
        if (!showTextEditorDrawer) return
        val edited = liveTextPreview
        if (edited != null && edited.text.isNotBlank()) {
            if (pendingText != null) viewModel.insertText(edited)
            else viewModel.onMotionEdit(displayedPositionUs, text = edited)
        }
        showTextEditorDrawer = false
        pendingText = null
        liveTextPreview = null
        liveTextTransformHolder.setOverride(null)
        previewController.refreshCurrentFrameThrottled()
    }
    var liveVideoTransformPreview by remember { mutableStateOf<Pair<String, VideoTransform>?>(null) }
    var pendingFontTargetTextId by remember { mutableStateOf<String?>(null) }
    var pendingFontTargetLyrics by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    fun exitEditor() {
        if (showTextEditorDrawer) { finishText(); return }
        if (cutDraft != null) { finishCut(false); return }
        if (leaving) return
        leaving = true
        previewController.pause()
        coroutineScope.launch {
            if (viewModel.saveBeforeExit()) {
                session.viewModelStore.clear()
                onNavigateBack()
            } else {
                leaving = false
            }
        }
    }
    BackHandler(onBack = ::exitEditor)
    BackHandler(enabled = showTextEditorDrawer) { finishText() }
    BackHandler(enabled = studio != null) { finishStudio(false) }
    BackHandler(enabled = curveDraft != null) { finishCurve(false) }
    BackHandler(enabled = cutDraft != null) { finishCut(false) }
    BackHandler(enabled = isFullscreenPreview) { isFullscreenPreview = false }

    val pickFontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImportCustomFont(
                uri = uri,
                applyToTextOverlayId = pendingFontTargetTextId,
                applyToLyrics = pendingFontTargetLyrics,
            )
        }
        pendingFontTargetTextId = null
        pendingFontTargetLyrics = false
    }

    val pickModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImportModelUri(uri)
        }
    }

    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val audioId = UUID.randomUUID().toString()
            val imported = MediaUriHelper.importAudioUri(
                context = context,
                projectId = projectId,
                audioId = audioId,
                sourceUri = uri,
            )
            if (imported != null) {
                viewModel.onImportAudioUri(
                    uriString = imported.first.toString(),
                    displayName = imported.second,
                    insertPositionUs = displayedPositionUs,
                )
            } else {
                viewModel.showSnackbar("Could not import selected audio file")
            }
        }
    }

    val pickImageOverlayLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val overlayId = UUID.randomUUID().toString()
            val isVideo = context.contentResolver.getType(uri)?.startsWith("video/") == true
            val imported = MediaUriHelper.importImageOverlayUri(
                context = context,
                projectId = projectId,
                overlayId = overlayId,
                sourceUri = uri,
                isVideo = isVideo,
            )
            if (imported != null) {
                if (isVideo) {
                    viewModel.onImportVideoOverlayUri(imported.first.toString(), imported.second, displayedPositionUs)
                    return@launch
                }
                val decoded = resolvedOverlayCache.preload(imported.first.toString())
                if (decoded == null) {
                    viewModel.showSnackbar("Could not decode selected image overlay")
                    return@launch
                }
                viewModel.onImportImageOverlayUri(
                    uriString = imported.first.toString(),
                    displayName = imported.second,
                    insertPositionUs = displayedPositionUs,
                )
            } else {
                viewModel.showSnackbar("Could not import selected overlay")
            }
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

    fun launchAudioPicker() {
        pickAudioLauncher.launch(arrayOf("audio/*"))
    }

    fun launchImageOverlayPicker() {
        pickImageOverlayLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
    }

    fun closeAllDrawers() {
        finishStudio(false)
        showAdjustDrawer = false
        showEffectsDrawer = false
        showLyricsDrawer = false
        showLyricStyleDrawer = false
        showTextEditorDrawer = false
        showVolumeDrawer = false
        showAudioOffsetDrawer = false
        showBeatsDrawer = false
        showOpacityDrawer = false
    }

    fun launchFontPicker(targetTextId: String? = null, targetLyrics: Boolean = false) {
        pendingFontTargetTextId = targetTextId
        pendingFontTargetLyrics = targetLyrics
        pickFontLauncher.launch(
            arrayOf(
                "font/ttf",
                "font/otf",
                "application/x-font-ttf",
                "application/x-font-opentype",
                "application/octet-stream",
            ),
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
        closeAllDrawers()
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
        closeAllDrawers()
        showEffectsDrawer = true
    }

    fun openLyricsDrawer() {
        closeAllDrawers()
        showLyricsDrawer = true
    }

    fun openLyricStyleDrawer() {
        closeAllDrawers()
        showLyricStyleDrawer = true
    }

    fun openAddTextAndEdit() {
        val currentProject = uiState.project ?: return
        if (currentProject.videoClips.isEmpty()) {
            viewModel.showSnackbar("Tap + to add clips first")
            return
        }
        previewController.pause()
        val draft = viewModel.newTextDraft(displayedPositionUs) ?: return
        closeAllDrawers()
        viewModel.onClearSelection()
        if (displayedPositionUs > draft.startUs) previewController.seekToUs(draft.startUs)
        pendingText = draft
        textEntryTab = TextEditorTab.TEXT
        showTextEditorDrawer = true
    }

    fun openTextEditorForSelected(tab: TextEditorTab) {
        if (showTextEditorDrawer) return
        closeAllDrawers()
        previewController.pause()
        uiState.project?.textOverlays?.firstOrNull { it.id == uiState.selectedTextOverlayId }?.let {
            if (displayedPositionUs !in it.startUs until it.endUs) previewController.seekToUs(it.startUs)
        }
        textEntryTab = tab
        showTextEditorDrawer = true
    }

    fun openVolumeDrawer() {
        closeAllDrawers()
        showVolumeDrawer = true
    }

    fun openAudioOffsetDrawer() {
        closeAllDrawers()
        showAudioOffsetDrawer = true
    }

    fun openBeatsDrawer() {
        closeAllDrawers()
        showBeatsDrawer = true
    }


    fun openOpacityDrawer() {
        closeAllDrawers()
        previewController.pause()
        uiState.project?.imageOverlays?.firstOrNull { it.id == uiState.selectedImageOverlayId }?.let {
            if (displayedPositionUs !in it.startUs until it.endUs) previewController.seekToUs(it.startUs)
        }
        showOpacityDrawer = true
    }

    fun openExportAndStart() {
        finishText()
        finishCut(true)
        finishCurve(true)
        finishStudio(true)
        val currentProject = viewModel.uiState.value.project ?: return
        if (currentProject.videoClips.isEmpty()) {
            viewModel.showSnackbar("Add at least one clip to export")
            return
        }
        previewController.pause()
        viewModel.flushSave()
        closeAllDrawers()
        showExportSheet = true
        coroutineScope.launch {
            // Free Whisper's cached native RAM (~60–190 MB) before Media3 hardware encoding.
            lyricsGenerator?.releaseCachedModel()
            exportManager.startExport(
                project = currentProject,
                preset = uiState.exportPreset,
                compiler = compositionCompiler,
                overlayBitmapCache = resolvedOverlayCache,
                fontRegistry = resolvedFontRegistry,
            )
        }
    }

    val currentRatio = project?.aspectRatio ?: AspectRatio.PORTRAIT_9_16
    val totalDurationUs = project?.totalDurationUs ?: 0L
    val hasClips = project?.videoClips?.isNotEmpty() == true
    val rawClip = remember(project?.videoClips, uiState.selectedClipId) {
        project?.videoClips?.firstOrNull { it.id == uiState.selectedClipId }
    }
    val clipStart = rawClip?.let { TimelineOperations.clipStartPositionUs(checkNotNull(project), it.id) } ?: 0L
    val selectedClip = rawClip?.let { if (it.keys.isEmpty()) it else it.copy(transform = it.transformAt(displayedPositionUs - clipStart)) }
    val selectedAudioClip = remember(project?.audioClips, uiState.selectedAudioClipId) {
        project?.audioClips?.firstOrNull { it.id == uiState.selectedAudioClipId }
    }
    val selectedImageOverlay = remember(project?.imageOverlays, uiState.selectedImageOverlayId) {
        project?.imageOverlays?.firstOrNull { it.id == uiState.selectedImageOverlayId }
    }?.atTime(displayedPositionUs)
    fun openStudio() {
        val layer = selectedImageOverlay ?: return
        closeAllDrawers()
        previewController.pause()
        if (displayedPositionUs !in layer.startUs until layer.endUs)
            previewController.seekToUs(layer.startUs)
        studio = StudioTab.Mask
    }
    val selectedTextOverlay = pendingText ?: remember(project?.textOverlays, uiState.selectedTextOverlayId) {
        project?.textOverlays?.firstOrNull { it.id == uiState.selectedTextOverlayId }
    }?.atTime(displayedPositionUs)
    val motion = selectedImageOverlay?.motion() ?: selectedTextOverlay?.motion() ?: selectedClip?.motion(clipStart)
    fun applyClipPose(clip: VideoClip, pose: VideoTransform) {
        previewController.pause()
        val time = if (displayedPositionUs in clipStart until clipStart + clip.trimmedDurationUs)
            displayedPositionUs else clipStart.also { previewController.seekToUs(it) }
        viewModel.onMotionEdit(time, video = clip.copy(transform = pose))
    }

    // Close contextual drawers cleanly when selection disappears or changes type
    LaunchedEffect(uiState.selection, selectedClip?.id, selectedAudioClip?.id, selectedImageOverlay?.id, selectedTextOverlay?.id) {
        if (selectedClip == null) {
            showAdjustDrawer = false
            showEffectsDrawer = false
        }
        if (selectedClip == null && selectedAudioClip == null) {
            showVolumeDrawer = false
        }
        if (selectedAudioClip == null) {
            showAudioOffsetDrawer = false
            showBeatsDrawer = false
        }
        if (selectedImageOverlay == null) {
            showOpacityDrawer = false
            finishStudio(false)
            liveOverlayPreview = null
            liveOverlayTransformHolder.setOverride(null)
        }
        if (selectedTextOverlay == null) {
            showTextEditorDrawer = false
            liveTextPreview = null
            liveTextTransformHolder.setOverride(null)
        }
    }

    // Preload any existing image overlays on project load/change
    LaunchedEffect(project?.imageOverlays) {
        project?.imageOverlays?.forEach { overlay ->
            if (overlay.video == null) resolvedOverlayCache.preload(overlay.sourceUri)
        }
    }

    // Sync live GPU holders whenever project clips change (load, commit, undo, redo)
    LaunchedEffect(project?.videoClips) {
        val clips = project?.videoClips ?: return@LaunchedEffect
        val validClipIds = clips.mapTo(HashSet()) { it.id }
        liveAdjustmentHolders.keys.retainAll(validClipIds)
        liveVideoTransformHolders.keys.retainAll(validClipIds)

        val validEffectKeys = HashSet<Pair<String, String>>()
        clips.forEach { clip ->
            liveAdjustmentHolders.getOrPut(clip.id) {
                LiveAdjustmentHolder(clip.adjustments)
            }.update(clip.adjustments)
            liveVideoTransformHolders.getOrPut(clip.id) {
                LiveVideoTransformHolder(clip.transform)
            }.bind(clip)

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

    // Recompile Media3 Composition only when structural video/audio/ratio changes.
    // In preview, OverlayEffect is always attached with live providers, so adding/editing
    // overlays, text, lyrics, streaming cues, sliders, or video transforms never rebuilds the player.
    val proxies = remember(context) { PreviewProxies(context) }
    var previewFiles by remember(projectId) { mutableStateOf(emptyMap<String, String>()) }
    var proxyFailed by remember(projectId) { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(true) }
    val sources = remember(project?.videoClips, project?.imageOverlays) {
        val layers = project?.imageOverlays.orEmpty().mapNotNull { layer ->
            val video = layer.video ?: return@mapNotNull null
            VideoClip(layer.id, layer.sourceUri, video.durationUs, width = video.width,
                height = video.height, hasAudio = false)
        }
        (project?.videoClips.orEmpty() + layers).distinctBy { it.sourceUri }
    }
    val quality = remember(projectId) { PreviewSettings(context).quality }
    var budget by remember(quality) { mutableStateOf(devicePreviewBudget(context, quality, false)) }
    var previewEdge by remember(quality) { mutableStateOf(budget.edge) }
    LaunchedEffect(foreground, quality) {
        while (foreground) {
            budget = devicePreviewBudget(context, quality, previewController.slowSeeks)
            kotlinx.coroutines.delay(5000L)
        }
    }
    LaunchedEffect(budget.edge, foreground, showExportSheet) {
        if (!foreground || showExportSheet || previewEdge == budget.edge) return@LaunchedEffect
        do {
            snapshotFlow { !isPlaying && scrubPositionUs == null }.first { it }
            kotlinx.coroutines.delay(1200L)
        } while (isPlaying || scrubPositionUs != null)
        previewEdge = budget.edge
    }
    val scrubFrames = remember(project, previewFiles, budget.cacheMb) { ScrubCache(budget.cacheMb, project) }
    val canBridge = budget.allowBackgroundWork && foreground && !showExportSheet && uiState.streamingLyricCues.isEmpty() &&
        cutDraft == null && !showTextEditorDrawer && !showAdjustDrawer && !showEffectsDrawer && liveVideoTransformPreview == null
    val latestPreviewFiles = rememberUpdatedState(previewFiles)
    LaunchedEffect(sources.map { it.sourceUri }, showExportSheet, foreground, proxyFailed, budget.allowBackgroundWork) {
        if (!foreground || showExportSheet || proxyFailed || !budget.allowBackgroundWork ||
            quality == PreviewQuality.HIGH) return@LaunchedEffect
        val ready = previewFiles.filterKeys { uri -> sources.any { it.sourceUri == uri } }.toMutableMap()
        for (clip in sources) {
            if (clip.sourceUri in ready) continue
            val uri = proxies.prepare(clip, ready.values) ?: continue
            ready[clip.sourceUri] = uri
            // Activate the main source without waiting for every picture-in-picture file.
            do {
                snapshotFlow { !isPlaying && scrubPositionUs == null }.first { it }
                kotlinx.coroutines.delay(450)
            } while (isPlaying || scrubPositionUs != null)
            previewFiles = ready.toMap()
        }
        if (ready != previewFiles) previewFiles = ready.toMap()
    }
    val compositionBuildKey = remember(
        previewFiles,
        project?.aspectRatio,
        project?.videoClips,
        project?.audioClips,
    ) {
        project?.let { p -> CompositionBuildKey.fromProject(p.previewCopy(previewFiles)) }
    }
    var lastAppliedBuildKey by remember(previewController) {
        mutableStateOf<CompositionBuildKey?>(null)
    }

    var appliedEdge by remember(previewController) { mutableStateOf(0) }
    LaunchedEffect(compositionBuildKey, previewEdge) {
        val currentProject = project ?: return@LaunchedEffect
        val key = compositionBuildKey ?: return@LaunchedEffect
        if (key == lastAppliedBuildKey && appliedEdge == previewEdge) return@LaunchedEffect

        currentProject.videoClips.forEach { clip ->
            liveAdjustmentHolders.getOrPut(clip.id) {
                LiveAdjustmentHolder(clip.adjustments)
            }.update(clip.adjustments)
            liveVideoTransformHolders.getOrPut(clip.id) {
                LiveVideoTransformHolder(clip.transform)
            }.bind(clip)
            clip.effects.forEach { node ->
                liveEffectHolders.getOrPut(clip.id to node.effectId) {
                    LiveEffectHolder(node.intensity)
                }.update(node.intensity)
            }
        }
        runCatching {
            val composition = compositionCompiler.compile(
                project = currentProject.previewCopy(previewFiles),
                targetShortEdgePx = previewEdge,
                liveAdjustmentLookup = { clipId ->
                    liveAdjustmentHolders[clipId]?.provider()
                },
                liveEffectLookup = { clipId, effectId ->
                    liveEffectHolders[clipId to effectId]?.provider()
                },
                liveVideoTransformLookup = { clipId ->
                    liveVideoTransformHolders[clipId]
                },
                overlayBitmapCache = resolvedOverlayCache,
                fontRegistry = resolvedFontRegistry,
                liveImageOverlaysProvider = {
                    liveOverlayTransformHolder.applyTo(latestImageOverlays.value).previewLayers(latestPreviewFiles.value)
                },
                liveTextOverlaysProvider = {
                    val layers = latestTextOverlays.value
                    val pending = latestPending.value
                    liveTextTransformHolder.applyTo(if (pending == null) layers else layers + pending)
                },

                liveLyricCuesProvider = { latestLyricCues.value },
                liveLyricStyleProvider = { latestLyricStyle.value },
            )
            // Read live StateFlow value (not potentially stale Compose snapshot) so rebuilds
            // preserve the exact playhead position instead of resetting to 00:00.
            val liveSeekUs = previewController.currentPositionUs.value
            previewController.setComposition(
                composition = composition,
                seekPositionUs = liveSeekUs,
                totalDurationUs = currentProject.totalDurationUs,
            )
            appliedEdge = previewEdge
            lastAppliedBuildKey = key
        }.onFailure { error ->
            viewModel.showSnackbar(
                error.localizedMessage ?: "Failed to prepare video preview",
            )
        }
    }

    // Only replay once the composition carrying this draft has been installed.
    LaunchedEffect(cutDraft, lastAppliedBuildKey) {
        val cut = cutDraft ?: return@LaunchedEffect
        if (lastAppliedBuildKey != compositionBuildKey || compositionBuildKey == null) return@LaunchedEffect
        val pad = cut.durationUs / 2 + 450_000L
        val end = minOf(totalDurationUs, cut.centerUs + pad)
        previewController.seekToUs((cut.centerUs - pad).coerceAtLeast(0L))
        previewController.play()
        kotlinx.coroutines.withTimeoutOrNull(6_000L) {
            previewController.currentPositionUs.first { it >= end }
        }
        previewController.pause()
    }

    // Repaint the paused frame whenever non-structural edits (text, font, style, lyrics,
    // adjustments, effect intensity, overlay transform, undo/redo) commit without rebuilding Composition.
    LaunchedEffect(
        project?.videoClips,
        project?.imageOverlays,
        project?.textOverlays,
        project?.lyricCues,
        project?.lyricStyle,
        uiState.streamingLyricCues,
    ) {
        if (!isPlaying && compositionBuildKey != null && lastAppliedBuildKey == compositionBuildKey) {
            previewController.refreshCurrentFrame()
        }
    }

    // Consume one-shot auto-seek after Auto-Lyrics completes (when playhead was outside all cues)
    LaunchedEffect(uiState.pendingSeekUs) {
        val targetUs = uiState.pendingSeekUs ?: return@LaunchedEffect
        val livePos = previewController.currentPositionUs.value
        previewController.seekToUs(targetUs)
        if (abs(livePos - targetUs) < 50_000L) {
            previewController.refreshCurrentFrame()
        }
        viewModel.onConsumePendingSeek()
    }

    DisposableEffect(previewController, thumbnailExtractor, exportManager, lyricsGenerator) {
        onDispose {
            previewController.release()
            thumbnailExtractor.release()
            exportManager.release()
            if (lyricsGenerator != null) {
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    lyricsGenerator.releaseCachedModel()
                }
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        foreground = true
        viewModel.refreshModelStatus()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        foreground = false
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
        if (previewFiles.isNotEmpty()) {
            proxyFailed = true
            previewFiles = emptyMap()
            return@LaunchedEffect
        }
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
                saveStatus = uiState.saveStatus,
                exportPreset = uiState.exportPreset,
                hasClips = hasClips,
                isFullscreen = isFullscreenPreview,
                onClose = {
                    when {
                        isFullscreenPreview -> isFullscreenPreview = false
                        curveDraft != null -> finishCurve(false)
                        studio != null -> finishStudio(false)
                        else -> exitEditor()
                    }
                },
                onToggleResolution = viewModel::onToggleExportPreset,
                onExportClick = ::openExportAndStart,
            )

            val activeOverlayForTransform = (liveOverlayPreview ?: selectedImageOverlay)?.let {
                val base = liveOverlayPreview?.takeIf { it.id == selectedImageOverlay?.id }
                    ?: selectedImageOverlay
                if (base != null && displayedPositionUs in base.startUs until base.endUs) {
                    base
                } else {
                    null
                }
            }
            val activeTextForTransform = (liveTextPreview ?: selectedTextOverlay)?.let {
                val base = liveTextPreview?.takeIf { it.id == selectedTextOverlay?.id }
                    ?: selectedTextOverlay
                if (base != null && displayedPositionUs in base.startUs until base.endUs) {
                    base
                } else {
                    null
                }
            }
            val activeOverlayAspectRatio by produceState(
                initialValue = 1f,
                key1 = activeOverlayForTransform?.sourceUri,
            ) {
                activeOverlayForTransform?.video?.let {
                    value = it.width.toFloat() / it.height.coerceAtLeast(1)
                    return@produceState
                }
                val uri = activeOverlayForTransform?.sourceUri ?: return@produceState
                val bmp = resolvedOverlayCache.preload(uri)
                if (bmp != null && bmp.height > 0) {
                    value = bmp.width.toFloat() / bmp.height.toFloat()
                }
            }

            val activeVideoClipForTransform = selectedClip?.takeIf {
                displayedPositionUs in clipStart until clipStart + it.trimmedDurationUs
            }

            // 2. Preview Viewport (weight 1f) — SURFACE_TYPE_SURFACE_VIEW required by CompositionPlayer
            // Lyrics & styled text are now rendered by Media3 OverlayEffect directly on the GPU surface.
            EditorPreviewViewport(
                scrubBridge = {
                    if (project != null && canBridge) {
                        ProxyPreview(project, previewFiles, scrubFrames, resolvedOverlayCache, resolvedFontRegistry,
                            previewController.player, { playbackPosition.value }, { scrubPositionUs }, isPlaying)
                    }
                },
                motionControls = {
                    if (motion != null && studio == null && curveDraft == null && !showTextEditorDrawer && !showOpacityDrawer &&
                        !showAdjustDrawer && !showEffectsDrawer && !showVolumeDrawer && !isFullscreenPreview) {
                        KeyframeControls(motion, displayedPositionUs, Modifier.align(Alignment.BottomEnd),
                            editCurve = { index ->
                                previewController.pause()
                                val draft = CurveDraft(uiState.selection, motion, index, displayedPositionUs)
                                curveDraft = draft
                                previewController.seekToUs(draft.first + (draft.last-draft.first)/2)
                            },
                            seek = { previewController.pause(); previewController.seekToUs(it) },
                            toggle = {
                                previewController.pause()
                                viewModel.onMotionEdit(displayedPositionUs, toggle = true, image = selectedImageOverlay,
                                    text = selectedTextOverlay, video = selectedClip)
                            })
                    }
                },
                aspectRatio = currentRatio,
                hasClips = hasClips,
                previewController = previewController,
                selectedActiveOverlay = activeOverlayForTransform.takeIf { curveDraft == null },
                studio = studio,
                selectedOverlayAspectRatio = activeOverlayAspectRatio,
                selectedActiveText = activeTextForTransform?.takeIf { curveDraft == null && it.text.isNotBlank() },
                textFonts = resolvedFontRegistry,
                snapText = uiState.isSnapEnabled,
                selectedActiveVideoClip = activeVideoClipForTransform.takeIf { curveDraft == null },
                liveVideoTransform = liveVideoTransformPreview
                    ?.takeIf { it.first == activeVideoClipForTransform?.id }
                    ?.second,
                onTapFocusVideo = {
                    if (curveDraft == null && !showTextEditorDrawer) viewModel.onSelectClipAtPosition(displayedPositionUs)
                },
                onVideoTransformChange = { clipId, updated ->
                    if (isPlaying) previewController.pause()
                    liveVideoTransformPreview = clipId to updated
                    liveVideoTransformHolders
                        .getOrPut(clipId) { LiveVideoTransformHolder(updated) }
                        .update(updated)
                    previewController.refreshCurrentFrameThrottled()
                },
                onVideoTransformCommit = { clipId, updated ->
                    liveVideoTransformPreview = null
                    selectedClip?.takeIf { it.id == clipId }?.let {
                        viewModel.onMotionEdit(displayedPositionUs, video = it.copy(transform = updated))
                        viewModel.uiState.value.project?.videoClips?.firstOrNull { item -> item.id == clipId }
                            ?.let { item -> liveVideoTransformHolders[clipId]?.bind(item) }
                    }
                    previewController.refreshCurrentFrame()
                },
                onOverlayTransformChange = { updated ->
                    if (isPlaying) previewController.pause()
                    liveOverlayPreview = updated
                    liveOverlayTransformHolder.setOverride(updated.copy(keys = emptyList()))
                    previewController.refreshCurrentFrameThrottled()
                },
                onOverlayTransformCommit = { updated ->
                    liveOverlayPreview = null
                    liveOverlayTransformHolder.setOverride(null)
                    viewModel.onMotionEdit(displayedPositionUs, image = updated)
                    previewController.refreshCurrentFrame()
                },
                onTextTransformChange = { updated ->
                    if (isPlaying) previewController.pause()
                    liveTextPreview = updated
                    liveTextTransformHolder.setOverride(updated.copy(keys = emptyList()))
                    previewController.refreshCurrentFrameThrottled(if (budget.allowBackgroundWork) 32L else 48L)
                },
                onTextTransformCommit = { updated ->
                    if (showTextEditorDrawer) {
                        liveTextPreview = updated
                    } else {
                        liveTextPreview = null
                        liveTextTransformHolder.setOverride(null)
                        viewModel.onMotionEdit(displayedPositionUs, text = updated)
                        previewController.refreshCurrentFrameThrottled()
                    }
                },
                onTextDoubleTap = { openTextEditorForSelected(TextEditorTab.TEXT) },
                onEmptyTap = ::launchVideoPicker,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds(),
            )

            if (isFullscreenPreview && totalDurationUs > 0L) {
                ToolSlider(
                    value = (displayedPositionUs.toDouble() / totalDurationUs).toFloat().coerceIn(0f, 1f),
                    onValueChange = { fraction ->
                        if (isPlaying) previewController.pause()
                        previewController.seekToUs((fraction.toDouble() * totalDurationUs).toLong())
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        .semantics { contentDescription = "Preview position" },
                )
            }

            // 3. Mid Transport Row (44dp)
            EditorTransportBar(
                currentPositionUs = transportSeconds * 1_000_000L,
                totalDurationUs = totalDurationUs,
                isPlaying = isPlaying,
                hasClips = hasClips,
                canUndo = !showTextEditorDrawer && cutDraft == null && curveDraft == null && (if (studio != null) liveOverlayPreview != null else uiState.canUndo),
                canRedo = !showTextEditorDrawer && cutDraft == null && curveDraft == null && studio == null && uiState.canRedo,
                isFullscreen = isFullscreenPreview,
                onTogglePlayPause = {
                    finishText()
                    finishCurve(true)
                    if (studio != null) finishStudio(true)
                    previewController.togglePlayPause()
                },
                onUndo = { if (studio != null) finishStudio(false) else viewModel.onUndo() },
                onRedo = { if (studio == null) viewModel.onRedo() },
                onToggleFullscreen = { finishCurve(true); isFullscreenPreview = !isFullscreenPreview },
            )

            // 4 & 5. Collapsible in Fullscreen preview; otherwise active CapCutToolSheet OR Timeline + Tool Dock
            if (!isFullscreenPreview) when {
                cutDraft != null -> TransitionSheet(checkNotNull(cutDraft),
                    change = { cutDraft = it }, done = { finishCut(true) })
                curveDraft != null -> CurveEditor(checkNotNull(curveDraft), displayedPositionUs,
                    change = { curveDraft = curveDraft?.copy(curve = it) },
                    seek = previewController::seekToUs,
                    done = { finishCurve(true) })
                studio != null && selectedImageOverlay != null -> {
                    val layer = liveOverlayPreview ?: selectedImageOverlay
                    OverlayStudio(layer, checkNotNull(studio), displayedPositionUs, resolvedOverlayCache,
                        select = { studio = it },
                        update = { fx ->
                            val updated = layer.copy(style = fx)
                            liveOverlayPreview = updated
                            liveOverlayTransformHolder.setOverride(updated.copy(keys = emptyList()))
                            previewController.refreshCurrentFrameThrottled()
                        },
                        done = { finishStudio(true) })
                }
                showAdjustDrawer && selectedClip != null -> {
                    AdjustDrawer(
                        currentParams = selectedClip.adjustments,
                        onLiveChange = { updated ->
                            liveAdjustmentHolders
                                .getOrPut(selectedClip.id) { LiveAdjustmentHolder(updated) }
                                .update(updated)
                            previewController.refreshCurrentFrameThrottled()
                        },
                        onCommit = { updated ->
                            viewModel.onUpdateClipAdjustments(selectedClip.id, updated)
                            previewController.refreshCurrentFrame()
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
                            previewController.refreshCurrentFrame()
                        },
                        onLiveIntensityChange = { effectId, intensity ->
                            liveEffectHolders
                                .getOrPut(selectedClip.id to effectId) {
                                    LiveEffectHolder(intensity)
                                }
                                .update(intensity)
                            previewController.refreshCurrentFrameThrottled()
                        },
                        onCommitIntensity = { effectId, intensity ->
                            viewModel.onUpdateEffectIntensity(selectedClip.id, effectId, intensity)
                            previewController.refreshCurrentFrame()
                        },
                        onRemoveEffect = { effectId ->
                            viewModel.onRemoveEffect(selectedClip.id, effectId)
                            previewController.refreshCurrentFrame()
                        },
                        onClearAll = {
                            viewModel.onClearClipEffects(selectedClip.id)
                            previewController.refreshCurrentFrame()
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
                        selectedGenerationMode = uiState.selectedLyricGenerationMode,
                        selectedAudioSource = uiState.selectedAudioSource,
                        musicModeEnabled = uiState.musicModeEnabled,
                        hasAudioClips = project?.audioClips?.isNotEmpty() == true,
                        useDtwTiming = uiState.useDtwTiming,
                        generationState = uiState.lyricGenerationState,
                        lyricCues = project?.lyricCues.orEmpty(),
                        streamingCues = uiState.streamingLyricCues,
                        onSelectLanguage = viewModel::onSelectLanguage,
                        onSelectGenerationMode = viewModel::onSelectLyricGenerationMode,
                        onSelectAudioSource = viewModel::onSelectAudioSource,
                        onToggleMusicMode = viewModel::onToggleMusicMode,
                        onToggleUseDtw = viewModel::onToggleUseDtwTiming,
                        onSelectActiveModel = viewModel::onSelectActiveModel,
                        onDownloadTier = viewModel::onDownloadModel,
                        onImportLocalModel = {
                            pickModelLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        onGenerateLyrics = {
                            viewModel.onGenerateAutoLyrics(
                                currentPlayheadUs = displayedPositionUs,
                                isPlaying = isPlaying,
                            )
                        },
                        onTranslateExisting = {
                            viewModel.onTranslateExistingLyrics(
                                currentPlayheadUs = displayedPositionUs,
                                isPlaying = isPlaying,
                            )
                        },
                        onCancel = viewModel::onCancelAutoLyrics,
                        onSeekToCue = { startUs -> previewController.seekToUs(startUs) },
                        onEditCue = viewModel::onUpdateLyricCue,
                        onEditCueTranslation = viewModel::onUpdateLyricCueTranslation,
                        onDeleteCue = viewModel::onDeleteLyricCue,
                        onClearAll = viewModel::onClearLyrics,
                        onDismiss = { showLyricsDrawer = false },
                    )
                }

                showTextEditorDrawer && selectedTextOverlay != null -> {
                    TextEditorDrawer(
                        initialTab = textEntryTab,
                        overlay = liveTextPreview?.takeIf { it.id == selectedTextOverlay.id } ?: selectedTextOverlay,
                        availableFonts = uiState.availableFonts,
                        fontRegistry = resolvedFontRegistry,
                        onLiveChange = { updated ->
                            liveTextPreview = updated
                            liveTextTransformHolder.setOverride(updated.copy(keys = emptyList()))
                            previewController.refreshCurrentFrameThrottled(if (budget.allowBackgroundWork) 32L else 48L)
                        },
                        onCommit = { updated -> liveTextPreview = updated },
                        onImportFontClick = {
                            val target = selectedTextOverlay.id
                            finishText()
                            launchFontPicker(targetTextId = target)
                        },
                        onDelete = {
                            showTextEditorDrawer = false
                            liveTextPreview = null
                            liveTextTransformHolder.setOverride(null)
                            if (pendingText == null) viewModel.onDeleteTextOverlay(selectedTextOverlay.id)
                            pendingText = null
                            previewController.refreshCurrentFrame()
                        },
                        onDismiss = ::finishText,
                    )
                }

                showLyricStyleDrawer -> {
                    LyricStyleDrawer(
                        currentStyle = liveLyricStyleOverride ?: project?.lyricStyle ?: LyricStyleConfig(),
                        availableFonts = uiState.availableFonts,
                        hasTranslatedCues = project?.lyricCues?.any { !it.translatedText.isNullOrBlank() } == true,
                        fontRegistry = resolvedFontRegistry,
                        onLiveChange = { style ->
                            liveLyricStyleOverride = style
                            previewController.refreshCurrentFrameThrottled()
                        },
                        onCommit = { style ->
                            liveLyricStyleOverride = null
                            viewModel.onUpdateLyricStyle(style)
                            previewController.refreshCurrentFrame()
                        },
                        onImportFontClick = {
                            launchFontPicker(targetLyrics = true)
                        },
                        onDismiss = {
                            liveLyricStyleOverride = null
                            showLyricStyleDrawer = false
                            previewController.refreshCurrentFrame()
                        },
                    )
                }

                showVolumeDrawer && selectedClip != null -> {
                    LayerValueDrawer(
                        title = "Clip Volume",
                        initialValue = selectedClip.volume,
                        minValue = 0f,
                        maxValue = 2f,
                        defaultValue = 1f,
                        showMuteToggle = true,
                        onCommit = { vol ->
                            viewModel.onUpdateVideoClipVolume(selectedClip.id, vol)
                        },
                        onDismiss = { showVolumeDrawer = false },
                    )
                }

                showVolumeDrawer && selectedAudioClip != null -> {
                    LayerValueDrawer(
                        title = "Audio Volume",
                        initialValue = selectedAudioClip.volume,
                        minValue = 0f,
                        maxValue = 2f,
                        defaultValue = 1f,
                        showMuteToggle = true,
                        onCommit = { vol ->
                            viewModel.onUpdateAudioClipVolume(selectedAudioClip.id, vol)
                        },
                        onDismiss = { showVolumeDrawer = false },
                    )
                }

                showAudioOffsetDrawer && selectedAudioClip != null -> {
                    AudioStartOffsetDrawer(
                        audioClip = selectedAudioClip,
                        totalVideoDurationUs = totalDurationUs,
                        onCommit = { newTrimStartUs ->
                            viewModel.onSlipAudioClipSource(selectedAudioClip.id, newTrimStartUs)
                        },
                        onDismiss = { showAudioOffsetDrawer = false },
                    )
                }

                showBeatsDrawer && selectedAudioClip != null -> {
                    BeatsDrawer(
                        audioClip = selectedAudioClip,
                        playheadTimelineUs = displayedPositionUs,
                        isDetecting = uiState.isDetectingBeats,
                        onAutoGenerate = { density ->
                            viewModel.onAutoGenerateBeats(selectedAudioClip.id, density)
                        },
                        onToggleBeatAtPlayhead = {
                            viewModel.onToggleBeatAtPlayhead(selectedAudioClip.id, displayedPositionUs)
                        },
                        onClearAll = {
                            viewModel.onClearBeats(selectedAudioClip.id)
                        },
                        onDismiss = { showBeatsDrawer = false },
                    )
                }

                showOpacityDrawer && selectedImageOverlay != null -> {
                    LayerValueDrawer(
                        title = "Overlay Opacity",
                        initialValue = selectedImageOverlay.opacity,
                        minValue = 0f,
                        maxValue = 1f,
                        defaultValue = 1f,
                        showMuteToggle = false,
                        onLiveChange = { opacity ->
                            val updated = selectedImageOverlay.copy(opacity = opacity)
                            liveOverlayPreview = updated
                            liveOverlayTransformHolder.setOverride(updated.copy(keys = emptyList()))
                            previewController.refreshCurrentFrameThrottled()
                        },
                        onCommit = { opacity ->
                            liveOverlayPreview = null
                            liveOverlayTransformHolder.setOverride(null)
                            viewModel.onMotionEdit(displayedPositionUs, image = selectedImageOverlay.copy(opacity = opacity))
                            previewController.refreshCurrentFrame()
                        },
                        onDismiss = { showOpacityDrawer = false },
                    )
                }

                else -> {
                    val allVideoClips = project?.videoClips.orEmpty()
                    val isVideoMuted = allVideoClips.isNotEmpty() && allVideoClips.all { it.volume <= 0.001f }

                    FilmstripTimeline(
                        onCut = { cutDraft = it },
                        onOpenStudio = ::openStudio,
                        clips = allVideoClips,
                        audioClips = project?.audioClips.orEmpty(),
                        imageOverlays = project?.imageOverlays.orEmpty(),
                        textOverlays = project?.textOverlays.orEmpty(),
                        lyricCues = project?.lyricCues.orEmpty(),
                        selection = uiState.selection,
                        playbackPosition = playbackPosition,
                        totalDurationUs = totalDurationUs,
                        isPlaying = isPlaying,
                        isImporting = uiState.isImporting,
                        isSnapEnabled = uiState.isSnapEnabled,
                        isTrackLinkEnabled = uiState.isTrackLinkEnabled,
                        isVideoMuted = isVideoMuted,
                        thumbnailExtractor = thumbnailExtractor,
                        onToggleSnap = viewModel::onToggleSnap,
                        onToggleTrackLink = viewModel::onToggleTrackLink,
                        onToggleMuteVideo = {
                            val targetVol = if (isVideoMuted) 1f else 0f
                            allVideoClips.forEach { clip ->
                                viewModel.onUpdateVideoClipVolume(clip.id, targetVol)
                            }
                        },
                        onPausePlayback = previewController::pause,
                        onSeekToUs = previewController::seekToUs,
                        onPreviewScrub = { timeUs ->
                            if (!canBridge || scrubFrames.get(timeUs) == null) previewController.previewScrub(timeUs)
                        },
                        onSettleScrub = previewController::settleScrub,
                        onEndScrubbing = previewController::endScrubbing,
                        onScrubPositionChanged = { scrubPositionUs = it },
                        onSelectClip = viewModel::onSelectClip,
                        onSelectAudioClip = viewModel::onSelectAudioClip,
                        onSelectImageOverlay = viewModel::onSelectImageOverlay,
                        onSelectTextOverlay = viewModel::onSelectTextOverlay,
                        onLyricCueClick = { cue ->
                            previewController.seekToUs(cue.startUs)
                            openLyricsDrawer()
                        },
                        onClearSelection = viewModel::onClearSelection,
                        onTrimClip = viewModel::onTrimClip,
                        onMoveAudioClip = viewModel::onMoveAudioClip,
                        onReorderVideo = viewModel::onReorderVideo,
                        onAudioFades = viewModel::onAudioFades,
                        onTrimAudioClip = viewModel::onTrimAudioClip,
                        onMoveImageOverlay = viewModel::onMoveImageOverlay,
                        onTrimImageOverlay = viewModel::onTrimImageOverlay,
                        onMoveTextOverlay = viewModel::onMoveTextOverlay,
                        onTrimTextOverlay = viewModel::onTrimTextOverlay,
                        onAddClipClick = ::launchVideoPicker,
                        onAddAudioClick = ::launchAudioPicker,
                    )

                    val overlayCount = project?.imageOverlays?.size ?: 0
                    val overlayIndex = selectedImageOverlay?.let { sel ->
                        project?.imageOverlays
                            ?.sortedWith(compareBy<ImageOverlay> { it.zIndex }.thenBy { it.id })
                            ?.indexOfFirst { it.id == sel.id }
                    } ?: -1

                    EditorToolDock(
                        selection = uiState.selection,
                        toolbarMode = uiState.bottomToolbarMode,
                        aspectRatio = currentRatio,
                        selectedVideoHasTransform = selectedClip?.transform?.isIdentity == false,
                        selectedVideoFillLabel = run {
                            val clip = selectedClip
                            if (clip != null && !clip.transform.isIdentity && clip.transform.scale > 1.05f) {
                                "Fit"
                            } else {
                                "Fill"
                            }
                        },
                        onBackClick = {
                            if (uiState.selection != TimelineSelection.None) {
                                viewModel.onClearSelection()
                            } else {
                                viewModel.onSetBottomToolbarMode(BottomToolbarMode.ROOT)
                            }
                        },
                        onEditClick = { viewModel.onSelectClipAtPosition(displayedPositionUs) },
                        onEditTextClick = ::openTextEditorForSelected,
                        onSplitClick = {
                            val currentProject = project
                            val splitUs = if (uiState.isSnapEnabled && currentProject != null) {
                                val beats = TimelineGeometry.resolveTimelineBeatMarkersUs(
                                    audioClips = currentProject.audioClips,
                                    maxTimelineDurationUs = totalDurationUs,
                                )
                                TimelineGeometry.snapToNearestBeatUs(
                                    targetUs = displayedPositionUs,
                                    beatMarkersUs = beats,
                                    snapThresholdUs = TimelineGeometry.DEFAULT_BEAT_SNAP_THRESHOLD_US,
                                ) ?: displayedPositionUs
                            } else {
                                displayedPositionUs
                            }
                            viewModel.onSplitAtPosition(splitUs)
                        },
                        onDeleteClick = {
                            when (val sel = uiState.selection) {
                                is TimelineSelection.VideoClipSelection -> viewModel.onDeleteSelectedClip()
                                is TimelineSelection.AudioClipSelection -> viewModel.onDeleteAudioClip(sel.clipId)
                                is TimelineSelection.ImageOverlaySelection -> viewModel.onDeleteImageOverlay(sel.overlayId)
                                is TimelineSelection.TextOverlaySelection -> viewModel.onDeleteTextOverlay(sel.overlayId)
                                TimelineSelection.None -> Unit
                            }
                        },
                        onVolumeClick = ::openVolumeDrawer,
                        onVideoFillFitClick = {
                            val clip = selectedClip ?: return@EditorToolDock
                            val next = if (!clip.transform.isIdentity && clip.transform.scale > 1.05f) {
                                VideoTransform()
                            } else {
                                val (cw, ch) = CompositionCompiler.outputDimensions(
                                    currentRatio,
                                    CompositionCompiler.DEFAULT_PREVIEW_SHORT_EDGE_PX,
                                )
                                val rotated = (clip.rotationDegrees % 180) != 0
                                val effW = if (rotated) clip.height else clip.width
                                val effH = if (rotated) clip.width else clip.height
                                val fillScale = TimelineOperations.computeFillScale(effW, effH, cw, ch)
                                VideoTransform(scale = fillScale)
                            }
                            applyClipPose(clip, next)
                            previewController.refreshCurrentFrame()
                        },
                        onVideoResetTransformClick = {
                            val clip = selectedClip ?: return@EditorToolDock
                            applyClipPose(clip, VideoTransform())
                            previewController.refreshCurrentFrame()
                        },
                        onSongPartClick = ::openAudioOffsetDrawer,
                        onBeatsClick = ::openBeatsDrawer,
                        onOpacityClick = ::openOpacityDrawer,
                        onStudio = ::openStudio,
                        onAudioMenuClick = { viewModel.onSetBottomToolbarMode(BottomToolbarMode.AUDIO_MENU) },
                        onSoundsDeviceClick = ::launchAudioPicker,
                        onOverlayClick = ::launchImageOverlayPicker,
                        overlayIndex = overlayIndex,
                        overlayCount = overlayCount,
                        onLayerStep = { forward ->
                            selectedImageOverlay?.let { viewModel.onReorderImageOverlay(it.id, forward) }
                        },
                        onAdjustClick = ::openAdjustDrawer,
                        onEffectsClick = ::openEffectsDrawer,
                        onTextMenuClick = { viewModel.onSetBottomToolbarMode(BottomToolbarMode.TEXT_MENU) },
                        onAddTextClick = ::openAddTextAndEdit,
                        onAutoLyricsClick = ::openLyricsDrawer,
                        onTranslateLyricsClick = {
                            viewModel.onSelectLyricGenerationMode(
                                LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH,
                            )
                            openLyricsDrawer()
                        },
                        onLyricStyleClick = ::openLyricStyleDrawer,
                        onRatioClick = viewModel::onCycleAspectRatio,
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
                coroutineScope.launch {
                    lyricsGenerator?.releaseCachedModel()
                    exportManager.startExport(
                        project = currentProject,
                        preset = uiState.exportPreset,
                        compiler = compositionCompiler,
                        overlayBitmapCache = resolvedOverlayCache,
                        fontRegistry = resolvedFontRegistry,
                    )
                }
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
    saveStatus: SaveStatus,
    exportPreset: ExportPreset,
    hasClips: Boolean,
    isFullscreen: Boolean,
    onClose: () -> Unit,
    onToggleResolution: () -> Unit,
    onExportClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(EditorCanvas)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = if (isFullscreen) "Return to timeline" else "Save draft and go back",
                tint = EditorTextPrimary,
            )
        }

        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                color = EditorTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (saveStatus != SaveStatus.IDLE) {
                Text(
                    text = saveStatus.label,
                    color = when (saveStatus) {
                        SaveStatus.FAILED -> EditorDanger
                        SaveStatus.SAVING -> EditorAccent
                        else -> EditorTextMuted
                    },
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }

        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClickLabel = "Change resolution", onClick = onToggleResolution),
            shape = RoundedCornerShape(6.dp),
            color = EditorSurface,
        ) {
            Text(
                text = exportPreset.label,
                color = EditorTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onExportClick),
            shape = RoundedCornerShape(6.dp),
            color = Color.Transparent,
        ) {
            Row(
                modifier = Modifier
                    .background(EditorAccent.copy(alpha = if (hasClips) 1f else 0.45f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Upload,
                    contentDescription = null,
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
    scrubBridge: @Composable () -> Unit,
    motionControls: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
    aspectRatio: AspectRatio,
    hasClips: Boolean,
    previewController: PreviewController,
    selectedActiveOverlay: ImageOverlay?,
    studio: StudioTab?,
    selectedOverlayAspectRatio: Float,
    selectedActiveText: TextOverlay?,
    textFonts: FontRegistry,
    snapText: Boolean,
    selectedActiveVideoClip: VideoClip?,
    liveVideoTransform: VideoTransform?,
    onTapFocusVideo: () -> Unit,
    onVideoTransformChange: (clipId: String, VideoTransform) -> Unit,
    onVideoTransformCommit: (clipId: String, VideoTransform) -> Unit,
    onOverlayTransformChange: (ImageOverlay) -> Unit,
    onOverlayTransformCommit: (ImageOverlay) -> Unit,
    onTextTransformChange: (TextOverlay) -> Unit,
    onTextTransformCommit: (TextOverlay) -> Unit,
    onTextDoubleTap: () -> Unit,
    onEmptyTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ratioValue = aspectRatio.widthRatio.toFloat() / aspectRatio.heightRatio.toFloat()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .background(EditorCanvas)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .aspectRatio(ratioValue, matchHeightConstraintsFirst = ratioValue < 1f)
                .background(Color(0xFF0A0A0D))
                .then(
                    if (!hasClips) Modifier.clickable(
                        onClickLabel = "Choose videos", role = Role.Button, onClick = onEmptyTap,
                    ) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (hasClips) {
                // A paused SurfaceView can retain the previous drawer's buffer size.
                LaunchedEffect(constraints.maxWidth, constraints.maxHeight) {
                    withFrameNanos { }
                    previewController.refreshCurrentFrameThrottled()
                    // SurfaceHolder can publish its new buffer after Compose's layout frame.
                    // A subsequent resize cancels this trailing refresh.
                    kotlinx.coroutines.delay(120)
                    previewController.refreshCurrentFrame()
                }
                // Keying PlayerSurface by aspectRatio forces clean SurfaceHolder recreation when
                // cycling 16:9 / 1:1 / 9:16 so framing never gets stuck in a corner while paused.
                key(aspectRatio) {
                    PlayerSurface(
                        player = previewController.player,
                        surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                scrubBridge()

                val canvasWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val canvasHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

                if (selectedActiveOverlay != null) {
                    val latestOverlay by rememberUpdatedState(selectedActiveOverlay)
                    val latestOnChange by rememberUpdatedState(onOverlayTransformChange)
                    val latestOnCommit by rememberUpdatedState(onOverlayTransformCommit)

                    val boxWidthPx = canvasWidthPx * selectedActiveOverlay.scale.coerceIn(
                        TimelineOperations.MIN_OVERLAY_SCALE,
                        TimelineOperations.MAX_OVERLAY_SCALE,
                    )
                    val boxHeightPx = boxWidthPx / selectedOverlayAspectRatio.coerceAtLeast(0.1f)
                    val centerXPx = selectedActiveOverlay.xNorm * canvasWidthPx
                    val centerYPx = selectedActiveOverlay.yNorm * canvasHeightPx

                    val boxWidthDp = with(density) { boxWidthPx.toDp() }
                    val boxHeightDp = with(density) { boxHeightPx.toDp() }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedActiveOverlay.id, studio, selectedOverlayAspectRatio) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var current = latestOverlay
                                    var mutated = false
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.any { it.pressed }
                                        if (pressed) {
                                            val pan = event.calculatePan()
                                            val zoom = event.calculateZoom()
                                            val rotation = event.calculateRotation()
                                            if (pan.x != 0f || pan.y != 0f || zoom != 1f || rotation != 0f) {
                                                mutated = true
                                                if (studio != null) {
                                                    if (studio == StudioTab.Mask && current.style.mask != com.yourorg.appname.core.model.MaskShape.NONE) {
                                                        val fx = current.style.drag(pan.x, pan.y, boxWidthPx, boxHeightPx, current.rotationDegrees)
                                                        current = current.copy(style = fx.copy(
                                                            size = (fx.size * zoom).coerceIn(.05f, 2f),
                                                            angle = (fx.angle + rotation + 540f) % 360f - 180f,
                                                        ))
                                                        latestOnChange(current)
                                                    }
                                                } else {
                                                    current = current.copy(
                                                        xNorm = (current.xNorm + pan.x / canvasWidthPx).coerceIn(0f, 1f),
                                                        yNorm = (current.yNorm + pan.y / canvasHeightPx).coerceIn(0f, 1f),
                                                        scale = (current.scale * zoom).coerceIn(
                                                            TimelineOperations.MIN_OVERLAY_SCALE,
                                                            TimelineOperations.MAX_OVERLAY_SCALE,
                                                        ),
                                                        rotationDegrees = current.rotationDegrees + rotation,
                                                    )
                                                    latestOnChange(current)
                                                }
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } while (pressed)
                                    if (mutated && studio == null) {
                                        latestOnCommit(current)
                                    }
                                }
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (centerXPx - boxWidthPx / 2f).roundToInt(),
                                        y = (centerYPx - boxHeightPx / 2f).roundToInt(),
                                    )
                                }
                                .size(width = boxWidthDp, height = boxHeightDp)
                                .graphicsLayer {
                                    rotationZ = selectedActiveOverlay.rotationDegrees
                                }
                                .border(
                                    width = 1.5.dp,
                                    color = EditorAccent,
                                    shape = RoundedCornerShape(4.dp),
                                ),
                        ) {
                            val fx = selectedActiveOverlay.style
                            if (studio == StudioTab.Mask && fx.mask != com.yourorg.appname.core.model.MaskShape.NONE) {
                                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                    val point = androidx.compose.ui.geometry.Offset(size.width * fx.cx, size.height * fx.cy)
                                    drawCircle(Color.Black, 9.dp.toPx(), point)
                                    drawCircle(EditorAccent, 7.dp.toPx(), point)
                                    drawCircle(Color.White, 3.dp.toPx(), point)
                                }
                            }
                        }
                    }
                } else if (selectedActiveText != null) {
                    val latestText by rememberUpdatedState(selectedActiveText)
                    val latestOnTextChange by rememberUpdatedState(onTextTransformChange)
                    val latestOnTextCommit by rememberUpdatedState(onTextTransformCommit)
                    val latestOnDoubleTap by rememberUpdatedState(onTextDoubleTap)

                    var guideX by remember { mutableStateOf(false) }
                    var guideY by remember { mutableStateOf(false) }
                    val bounds = remember(selectedActiveText.copy(xNorm = 0f, yNorm = 0f, scale = 1f, rotationDegrees = 0f), textFonts) {
                        textBounds(selectedActiveText, textFonts)
                    }
                    val factor = canvasWidthPx / 720f * selectedActiveText.scale
                    val boxWidthPx = (bounds.width * factor).coerceAtLeast(1f)
                    val boxHeightPx = (bounds.height * factor).coerceAtLeast(1f)
                    val radians = Math.toRadians(selectedActiveText.rotationDegrees.toDouble())
                    val centerXPx = selectedActiveText.xNorm * canvasWidthPx + bounds.offset * factor * kotlin.math.cos(radians).toFloat()
                    val centerYPx = selectedActiveText.yNorm * canvasHeightPx + bounds.offset * factor * kotlin.math.sin(radians).toFloat()
                    val boxWidthDp = with(density) { boxWidthPx.toDp() }
                    val boxHeightDp = with(density) { boxHeightPx.toDp() }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedActiveText.id) {
                                detectTapGestures(onDoubleTap = { latestOnDoubleTap() })
                            }
                            .pointerInput(selectedActiveText.id, canvasWidthPx, canvasHeightPx, snapText) {
                                val radius = if (snapText) 6.dp.toPx() else 0f
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var current = latestText
                                    var rawX = current.xNorm
                                    var rawY = current.yNorm
                                    var rawAngle = current.rotationDegrees
                                    var mutated = false
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.any { it.pressed }
                                        if (pressed) {
                                            val pan = event.calculatePan()
                                            val zoom = event.calculateZoom()
                                            val rotation = event.calculateRotation()
                                            if (pan.x != 0f || pan.y != 0f || zoom != 1f || rotation != 0f) {
                                                mutated = true
                                                rawX = (rawX + pan.x / canvasWidthPx).coerceIn(0f, 1f)
                                                rawY = (rawY + pan.y / canvasHeightPx).coerceIn(0f, 1f)
                                                rawAngle = TimelineOperations.normalizeRotationDegrees(rawAngle + rotation)
                                                val x = snapTextAxis(rawX, radius / canvasWidthPx, guideX)
                                                val y = snapTextAxis(rawY, radius / canvasHeightPx, guideY)
                                                if (snapText && ((!guideX && x == .5f && current.xNorm != .5f) ||
                                                        (!guideY && y == .5f && current.yNorm != .5f))) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                guideX = snapText && x == .5f
                                                guideY = snapText && y == .5f
                                                val nearest = (rawAngle / 45f).roundToInt() * 45f
                                                current = current.copy(
                                                    xNorm = x,
                                                    yNorm = y,
                                                    scale = (current.scale * zoom).coerceIn(
                                                        TimelineOperations.MIN_OVERLAY_SCALE,
                                                        TimelineOperations.MAX_OVERLAY_SCALE,
                                                    ),
                                                    rotationDegrees = if (snapText && rotation != 0f && abs(rawAngle - nearest) <= 3f)
                                                        nearest else if (rotation == 0f) current.rotationDegrees else rawAngle,
                                                )
                                                latestOnTextChange(current)
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } while (pressed)
                                    guideX = false
                                    guideY = false
                                    if (mutated) {
                                        latestOnTextCommit(current)
                                    }
                                }
                            },
                    ) {
                        if (guideX) Box(Modifier.align(Alignment.Center).width(1.dp).fillMaxHeight().background(EditorAccent))
                        if (guideY) Box(Modifier.align(Alignment.Center).height(1.dp).fillMaxWidth().background(EditorAccent))
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (centerXPx - boxWidthPx / 2f).roundToInt(),
                                        y = (centerYPx - boxHeightPx / 2f).roundToInt(),
                                    )
                                }
                                .size(width = boxWidthDp, height = boxHeightDp)
                                .graphicsLayer {
                                    rotationZ = selectedActiveText.rotationDegrees
                                }
                                .border(
                                    width = 1.5.dp,
                                    color = EditorAccent,
                                    shape = RoundedCornerShape(6.dp),
                                ),
                        )
                    }
                } else {
                    // Tap-to-focus video + direct 1-finger pan / 2-finger pinch-to-zoom & twist
                    val latestClip by rememberUpdatedState(selectedActiveVideoClip)
                    val latestOnTapFocus by rememberUpdatedState(onTapFocusVideo)
                    val latestOnVideoChange by rememberUpdatedState(onVideoTransformChange)
                    val latestOnVideoCommit by rememberUpdatedState(onVideoTransformCommit)

                    var isGesturing by remember { mutableStateOf(false) }
                    var snappedCenterX by remember { mutableStateOf(false) }
                    var snappedCenterY by remember { mutableStateOf(false) }
                    var lastSnapAngle by remember { mutableStateOf<Float?>(null) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedActiveVideoClip?.id) {
                                detectTapGestures(onTap = { latestOnTapFocus() })
                            }
                            .then(
                                if (selectedActiveVideoClip != null) {
                                    Modifier.pointerInput(selectedActiveVideoClip.id) {
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false)
                                            val clipSnapshot = latestClip ?: return@awaitEachGesture
                                            var current = clipSnapshot.transform
                                            var rawRot = current.rotationDegrees
                                            var rawX = current.offsetXNorm
                                            var rawY = current.offsetYNorm
                                            var mutated = false
                                            var prevSnapX = abs(rawX) < 0.02f
                                            var prevSnapY = abs(rawY) < 0.02f
                                            var prevSnapRot = findCardinalSnapAngle(rawRot)
                                            try {
                                                do {
                                                    val event = awaitPointerEvent()
                                                    val pressed = event.changes.any { it.pressed }
                                                    if (pressed) {
                                                        val pan = event.calculatePan()
                                                        val zoom = event.calculateZoom()
                                                        val rotation = event.calculateRotation()
                                                        if (pan.x != 0f || pan.y != 0f || zoom != 1f || rotation != 0f) {
                                                            mutated = true
                                                            isGesturing = true
                                                            rawX = (rawX + pan.x / canvasWidthPx).coerceIn(
                                                                TimelineOperations.MIN_VIDEO_OFFSET_NORM,
                                                                TimelineOperations.MAX_VIDEO_OFFSET_NORM,
                                                            )
                                                            rawY = (rawY + pan.y / canvasHeightPx).coerceIn(
                                                                TimelineOperations.MIN_VIDEO_OFFSET_NORM,
                                                                TimelineOperations.MAX_VIDEO_OFFSET_NORM,
                                                            )
                                                            rawRot = TimelineOperations.normalizeRotationDegrees(rawRot + rotation)

                                                            val snapX = abs(rawX) < 0.02f
                                                            val snapY = abs(rawY) < 0.02f
                                                            val snapRot = findCardinalSnapAngle(rawRot)
                                                            if ((snapX && !prevSnapX) || (snapY && !prevSnapY) || (snapRot != null && snapRot != prevSnapRot)) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                            prevSnapX = snapX
                                                            prevSnapY = snapY
                                                            prevSnapRot = snapRot
                                                            snappedCenterX = snapX
                                                            snappedCenterY = snapY
                                                            lastSnapAngle = snapRot

                                                            val nextScale = (current.scale * zoom).coerceIn(
                                                                TimelineOperations.MIN_VIDEO_SCALE,
                                                                TimelineOperations.MAX_VIDEO_SCALE,
                                                            )
                                                            current = VideoTransform(
                                                                scale = nextScale,
                                                                offsetXNorm = if (snapX) 0f else rawX,
                                                                offsetYNorm = if (snapY) 0f else rawY,
                                                                rotationDegrees = snapRot ?: rawRot,
                                                            )
                                                            latestOnVideoChange(clipSnapshot.id, current)
                                                            event.changes.forEach { it.consume() }
                                                        }
                                                    }
                                                } while (pressed)
                                            } finally {
                                                isGesturing = false
                                                snappedCenterX = false
                                                snappedCenterY = false
                                                lastSnapAngle = null
                                            }
                                            if (mutated) {
                                                latestOnVideoCommit(clipSnapshot.id, current)
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        if (selectedActiveVideoClip != null) {
                            // Subtle cyan focus frame around the preview canvas
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(1.5.dp, EditorAccent.copy(alpha = 0.85f)),
                            )

                            // Subtle center crosshair guides when snapped during pan
                            if (isGesturing && snappedCenterX) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(EditorAccent.copy(alpha = 0.7f)),
                                )
                            }
                            if (isGesturing && snappedCenterY) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .height(1.dp)
                                        .fillMaxWidth()
                                        .background(EditorAccent.copy(alpha = 0.7f)),
                                )
                            }

                            // Floating live readout pill while gesturing (e.g. "145% · 0°")
                            if (isGesturing) {
                                val activeT = liveVideoTransform ?: selectedActiveVideoClip.transform
                                val pct = (activeT.scale * 100f).roundToInt()
                                val deg = activeT.rotationDegrees.roundToInt()
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.Black.copy(alpha = 0.72f),
                                    border = BorderStroke(1.dp, EditorAccent.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 10.dp),
                                ) {
                                    Text(
                                        text = "$pct% \u00b7 $deg\u00b0",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = EditorAccent,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap here to add video",
                        color = EditorTextPrimary,
                        fontSize = 13.sp,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${aspectRatio.widthRatio}:${aspectRatio.heightRatio}",
                        color = EditorTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        motionControls()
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
    isFullscreen: Boolean,
    onTogglePlayPause: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(EditorCanvas)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = remember(currentPositionUs / 1_000_000L, totalDurationUs / 1_000_000L) {
                androidx.compose.ui.text.buildAnnotatedString {
                    append(formatDurationUs(currentPositionUs))
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = EditorTextMuted))
                    append(" / " + formatDurationUs(totalDurationUs))
                    pop()
                }
            },
            color = if (isPlaying) EditorAccent else EditorTextPrimary,
            maxLines = 1,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )

        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.9f else 1f, tween(100), label = "Play press")
        val playTint by animateColorAsState(
            when {
                !hasClips -> EditorTextDisabled
                isPlaying -> EditorAccent
                else -> EditorTextPrimary
            }, tween(150), label = "Playback state",
        )
        IconButton(onClick = onTogglePlayPause, enabled = hasClips, interactionSource = interaction) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = playTint,
                modifier = Modifier.size(42.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .padding(6.dp),
            )
        }

        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val haptic = LocalHapticFeedback.current
            val undoTint by animateColorAsState(
                if (canUndo) EditorAccent else EditorTextDisabled, tween(140), label = "Undo availability",
            )
            val redoTint by animateColorAsState(
                if (canRedo) EditorAccent else EditorTextDisabled, tween(140), label = "Redo availability",
            )
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUndo()
                },
                enabled = canUndo,
                modifier = Modifier.size(36.dp, 44.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = undoTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRedo()
                },
                enabled = canRedo,
                modifier = Modifier.size(36.dp, 44.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = redoTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onToggleFullscreen, enabled = hasClips, modifier = Modifier.size(36.dp, 44.dp)) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = if (isFullscreen) "Exit fullscreen" else "Fullscreen preview",
                    tint = if (isFullscreen) EditorAccent else if (hasClips) EditorTextPrimary else EditorTextDisabled,
                    modifier = Modifier.size(32.dp)
                        .padding(5.dp),
                )
            }
        }
    }
}

@Composable
private fun EditorToolDock(
    selection: TimelineSelection,
    toolbarMode: BottomToolbarMode,
    aspectRatio: AspectRatio,
    selectedVideoHasTransform: Boolean,
    selectedVideoFillLabel: String,
    onBackClick: () -> Unit,
    onEditClick: () -> Unit,
    onEditTextClick: (TextEditorTab) -> Unit,
    onSplitClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onVolumeClick: () -> Unit,
    onVideoFillFitClick: () -> Unit,
    onVideoResetTransformClick: () -> Unit,
    onSongPartClick: () -> Unit,
    onBeatsClick: () -> Unit,
    onOpacityClick: () -> Unit,
    onStudio: () -> Unit,
    onAudioMenuClick: () -> Unit,
    onSoundsDeviceClick: () -> Unit,
    onOverlayClick: () -> Unit,
    overlayIndex: Int,
    overlayCount: Int,
    onLayerStep: (Boolean) -> Unit,
    onAdjustClick: () -> Unit,
    onEffectsClick: () -> Unit,
    onTextMenuClick: () -> Unit,
    onAddTextClick: () -> Unit,
    onAutoLyricsClick: () -> Unit,
    onTranslateLyricsClick: () -> Unit,
    onLyricStyleClick: () -> Unit,
    onRatioClick: () -> Unit,
) {
    // Keep the first tool visible when switching layers, without resetting on ordinary edits.
    val scroll = androidx.compose.runtime.key(selection::class, toolbarMode) { rememberScrollState() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(EditorDockBg)
            .drawWithContent {
                drawContent()
                drawLine(EditorBorder, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
            }
            .scrollHints(scroll, EditorDockBg)
            .horizontalScroll(scroll)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (selection) {
            is TimelineSelection.VideoClipSelection -> {
                DockToolItem(
                    icon = Icons.Rounded.ChevronLeft,
                    label = "Back",
                    onClick = onBackClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.ContentCut,
                    label = "Split",
                    onClick = onSplitClick,
                )
                DockToolItem(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    label = "Volume",
                    onClick = onVolumeClick,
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
                DockToolItem(
                    icon = Icons.Rounded.FitScreen,
                    label = selectedVideoFillLabel,
                    onClick = onVideoFillFitClick,
                )
                if (selectedVideoHasTransform) {
                    DockToolItem(
                        icon = Icons.Rounded.Refresh,
                        label = "Reset",
                        onClick = onVideoResetTransformClick,
                    )
                }
                DockToolItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = EditorDanger,
                    onClick = onDeleteClick,
                )
            }

            is TimelineSelection.AudioClipSelection -> {
                DockToolItem(
                    icon = Icons.Rounded.ChevronLeft,
                    label = "Back",
                    onClick = onBackClick,
                )
                DockToolItem(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    label = "Volume",
                    onClick = onVolumeClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.GraphicEq,
                    label = "Beats",
                    onClick = onBeatsClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.ContentCut,
                    label = "Song Part",
                    onClick = onSongPartClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = EditorDanger,
                    onClick = onDeleteClick,
                )
            }

            is TimelineSelection.ImageOverlaySelection -> {
                DockToolItem(
                    icon = Icons.Rounded.ChevronLeft,
                    label = "Back",
                    onClick = onBackClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.Opacity,
                    label = "Opacity",
                    onClick = onOpacityClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = EditorDanger,
                    onClick = onDeleteClick,
                )
                DockToolItem(Icons.Rounded.Add, "Add layer", onOverlayClick)
                if (overlayCount > 1) {
                    DockToolItem(Icons.Rounded.ArrowUpward, "Forward", { onLayerStep(true) },
                        enabled = overlayIndex in 0 until (overlayCount - 1))
                    DockToolItem(Icons.Rounded.ArrowDownward, "Backward", { onLayerStep(false) },
                        enabled = overlayIndex > 0)
                }
                DockToolItem(Icons.Rounded.Tune, "Studio", onStudio)
            }

            is TimelineSelection.TextOverlaySelection -> {
                DockToolItem(
                    icon = Icons.Rounded.ChevronLeft,
                    label = "Back",
                    onClick = onBackClick,
                )
                DockToolItem(
                    icon = Icons.Rounded.Style,
                    label = "Style",
                    onClick = { onEditTextClick(TextEditorTab.STYLE) },
                )
                DockToolItem(
                    icon = Icons.Rounded.AutoAwesome,
                    label = "Animate",
                    onClick = { onEditTextClick(TextEditorTab.ANIMATE) },
                )
                DockToolItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = EditorDanger,
                    onClick = onDeleteClick,
                )
            }

            TimelineSelection.None -> when (toolbarMode) {
                BottomToolbarMode.AUDIO_MENU -> {
                    DockToolItem(
                        icon = Icons.Rounded.ChevronLeft,
                        label = "Back",
                        onClick = onBackClick,
                    )
                    DockToolItem(
                        icon = Icons.Rounded.MusicNote,
                        label = "Sounds",
                        onClick = onSoundsDeviceClick,
                    )
                }

                BottomToolbarMode.TEXT_MENU -> {
                    DockToolItem(
                        icon = Icons.Rounded.ChevronLeft,
                        label = "Back",
                        onClick = onBackClick,
                    )
                    DockToolItem(
                        icon = Icons.Rounded.TextFields,
                        label = "Add Text",
                        onClick = onAddTextClick,
                    )
                    DockToolItem(
                        icon = Icons.Rounded.Subtitles,
                        label = "Auto Lyrics",
                        onClick = onAutoLyricsClick,
                    )
                    DockToolItem(
                        icon = Icons.Rounded.Translate,
                        label = "Translate",
                        onClick = onTranslateLyricsClick,
                    )
                    DockToolItem(
                        icon = Icons.Rounded.Style,
                        label = "Lyric Style",
                        onClick = onLyricStyleClick,
                    )
                }

                BottomToolbarMode.ROOT -> {
                    DockToolItem(icon = Icons.Rounded.ContentCut, label = "Edit", onClick = onEditClick)
                    DockToolItem(Icons.Rounded.MusicNote, "Audio", onAudioMenuClick)
                    DockToolItem(Icons.Rounded.TextFields, "Text", onTextMenuClick)
                    DockToolItem(Icons.Rounded.Image, "Overlay", onOverlayClick)
                    DockToolItem(icon = Icons.Rounded.AutoAwesome, label = "Effects", onClick = onEffectsClick)
                    DockToolItem(
                        icon = Icons.Rounded.AspectRatio,
                        label = "${aspectRatio.widthRatio}:${aspectRatio.heightRatio}",
                        onClick = onRatioClick,
                    )
                    DockToolItem(icon = Icons.Rounded.Tune, label = "Adjust", onClick = onAdjustClick)
                }
            }
        }
    }
}

@Composable
private fun DockToolItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = EditorTextPrimary,
    enabled: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .9f else 1f, tween(110), label = "Tool press")
    Column(
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight()
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else EditorTextDisabled,
            modifier = Modifier.size(22.dp).graphicsLayer { scaleX = scale; scaleY = scale },
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = if (!enabled) EditorTextDisabled else if (tint == EditorTextPrimary) EditorTextMuted else tint,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** Draw over the scroll viewport so edge hints never consume taps or change tool positions. */
internal fun Modifier.scrollHints(
    scroll: ScrollState,
    surface: Color,
    outside: Boolean = false,
) = drawWithContent {
    drawContent()
    val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
    fun edge(right: Boolean) {
        val width = 19.dp.toPx()
        val x = if (right) size.width else 0f
        val direction = if (right) -1f else 1f
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(surface, surface.copy(alpha = 0f)), startX = x, endX = x + direction * width,
            ),
            topLeft = Offset(if (right) x - width else x, 0f),
            size = Size(width, size.height),
        )
        val inset = if (outside) -9.dp.toPx() else 4.dp.toPx()
        val tip = Offset(x + direction * inset, center.y)
        for (sign in listOf(-1f, 1f)) {
            drawLine(
                EditorAccent, tip, tip + Offset(direction * 4.dp.toPx(), sign * 5.dp.toPx()),
                strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round,
            )
        }
    }
    if (scroll.canScrollBackward) edge(rtl)
    if (scroll.canScrollForward) edge(!rtl)
}


private fun findCardinalSnapAngle(degrees: Float): Float? {
    val cardinals = floatArrayOf(0f, 90f, -90f, 180f, -180f)
    for (c in cardinals) {
        if (abs(degrees - c) <= 3f) {
            return if (c == -180f) 180f else c
        }
    }
    return null
}

private fun formatDurationUs(durationUs: Long): String {
    val totalSeconds = (durationUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
