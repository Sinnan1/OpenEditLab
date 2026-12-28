package com.yourorg.appname.feature.editor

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import com.yourorg.appname.core.engine.CompositionCompiler
import com.yourorg.appname.core.engine.MediaMetadataReader
import com.yourorg.appname.core.engine.MediaUriHelper
import com.yourorg.appname.core.engine.PreviewController
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.VideoClip
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private val EditorCanvas = Color(0xFF000000)
private val EditorTimelineBg = Color(0xFF101013)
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

@OptIn(UnstableApi::class)
@Composable
fun EditorShellScreen(
    projectId: String,
    repository: ProjectRepository,
    metadataReader: MediaMetadataReader,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel: EditorViewModel = viewModel(
        key = projectId,
        factory = EditorViewModel.factory(projectId, repository, metadataReader),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val compositionCompiler = remember { CompositionCompiler() }
    val previewController = remember(context) { PreviewController(context) }
    val isPlaying by previewController.isPlaying.collectAsStateWithLifecycle()
    val currentPositionUs by previewController.currentPositionUs.collectAsStateWithLifecycle()
    val playbackError by previewController.playbackError.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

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

    val project = uiState.project
    val currentRatio = project?.aspectRatio ?: AspectRatio.PORTRAIT_9_16
    val totalDurationUs = project?.totalDurationUs ?: 0L
    val hasClips = project?.videoClips?.isNotEmpty() == true

    // Recompile Media3 Composition whenever clips or canvas ratio change
    LaunchedEffect(project?.videoClips, project?.aspectRatio) {
        val currentProject = project ?: return@LaunchedEffect
        runCatching {
            val composition = compositionCompiler.compile(currentProject)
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

    DisposableEffect(previewController) {
        onDispose {
            previewController.release()
        }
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
                onClose = {
                    previewController.pause()
                    viewModel.flushSave()
                    onNavigateBack()
                },
                onExportClick = { viewModel.showSnackbar(COMING_NEXT_STEP_MESSAGE) },
            )

            // 2. Preview Viewport (weight 1f)
            EditorPreviewViewport(
                aspectRatio = currentRatio,
                hasClips = hasClips,
                previewController = previewController,
                onEmptyTap = ::launchVideoPicker,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            // 3. Transport Bar (44dp)
            EditorTransportBar(
                currentPositionUs = currentPositionUs,
                totalDurationUs = totalDurationUs,
                isPlaying = isPlaying,
                hasClips = hasClips,
                canUndo = uiState.canUndo,
                canRedo = uiState.canRedo,
                onTogglePlayPause = previewController::togglePlayPause,
                onUndo = viewModel::onUndo,
                onRedo = viewModel::onRedo,
            )

            // 4. Temporary Clip Track & Scrub Slider (180dp)
            EditorTimelineSection(
                clips = project?.videoClips.orEmpty(),
                selectedClipId = uiState.selectedClipId,
                currentPositionUs = currentPositionUs,
                totalDurationUs = totalDurationUs,
                isImporting = uiState.isImporting,
                onSeekToUs = previewController::seekToUs,
                onClipClick = { clipId ->
                    val next = if (uiState.selectedClipId == clipId) null else clipId
                    viewModel.onSelectClip(next)
                },
                onAddClipClick = ::launchVideoPicker,
                onAddAudioClick = { viewModel.showSnackbar(COMING_NEXT_STEP_MESSAGE) },
            )

            // 5. Context-Aware CapCut Bottom Tool Dock (64dp)
            EditorToolDock(
                hasSelectedClip = uiState.selectedClipId != null,
                aspectRatio = currentRatio,
                onBackClick = { viewModel.onSelectClip(null) },
                onEditClick = { viewModel.onSelectClipAtPosition(currentPositionUs) },
                onSplitClick = { viewModel.onSplitAtPosition(currentPositionUs) },
                onDeleteClick = viewModel::onDeleteSelectedClip,
                onRatioClick = viewModel::onCycleAspectRatio,
                onStubClick = { viewModel.showSnackbar(COMING_NEXT_STEP_MESSAGE) },
            )
        }
    }
}

@Composable
private fun EditorTopBar(
    title: String,
    onClose: () -> Unit,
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
            shape = RoundedCornerShape(6.dp),
            color = EditorSurface,
            border = BorderStroke(1.dp, EditorBorder),
        ) {
            Text(
                text = "1080P",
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
            color = EditorAccent.copy(alpha = 0.55f),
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
private fun EditorTimelineSection(
    clips: List<VideoClip>,
    selectedClipId: String?,
    currentPositionUs: Long,
    totalDurationUs: Long,
    isImporting: Boolean,
    onSeekToUs: (Long) -> Unit,
    onClipClick: (String) -> Unit,
    onAddClipClick: () -> Unit,
    onAddAudioClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .background(EditorTimelineBg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Scrub slider synced with currentPositionUs / totalDurationUs
        Slider(
            value = if (totalDurationUs > 0L) {
                (currentPositionUs.toFloat() / totalDurationUs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            },
            onValueChange = { fraction ->
                if (totalDurationUs > 0L) {
                    onSeekToUs((fraction * totalDurationUs).toLong())
                }
            },
            enabled = totalDurationUs > 0L,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = EditorAccent,
                inactiveTrackColor = EditorBorder,
                disabledThumbColor = EditorTextDisabled,
                disabledActiveTrackColor = EditorBorder,
                disabledInactiveTrackColor = EditorBorder,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        )

        // Main video clip pills row + CapCut square + button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            clips.forEach { clip ->
                val isSelected = clip.id == selectedClipId
                val durationSeconds = clip.trimmedDurationUs / 1_000_000f
                val pillWidth = (durationSeconds * 26f).coerceIn(64f, 220f).dp

                Box(
                    modifier = Modifier
                        .width(pillWidth)
                        .height(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) Color(0xFF1F2B33) else EditorSurface)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) EditorAccent else EditorBorder,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable { onClipClick(clip.id) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (clip.hasAudio) "Video" else "Muted",
                            color = if (isSelected) EditorAccent else EditorTextMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        Text(
                            text = formatDurationUs(clip.trimmedDurationUs),
                            color = EditorTextPrimary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Square + button to pick video clips
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(EditorSurface)
                    .border(1.dp, EditorBorder, RoundedCornerShape(8.dp))
                    .clickable(enabled = !isImporting, onClick = onAddClipClick),
                contentAlignment = Alignment.Center,
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        color = EditorAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add video clips",
                        tint = EditorTextPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        // Muted + Add audio lane stub
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(EditorSurface.copy(alpha = 0.55f))
                .border(1.dp, EditorBorder.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .clickable(onClick = onAddAudioClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = EditorTextMuted,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "+ Add audio",
                color = EditorTextMuted,
                fontSize = 12.sp,
            )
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
                onClick = onStubClick,
            )
            DockToolItem(
                icon = Icons.Rounded.AutoAwesome,
                label = "Effects",
                onClick = onStubClick,
            )
        } else {
            DockToolItem(icon = Icons.Rounded.ContentCut, label = "Edit", onClick = onEditClick)
            DockToolItem(icon = Icons.Rounded.MusicNote, label = "Audio", onClick = onStubClick)
            DockToolItem(icon = Icons.Rounded.TextFields, label = "Text", onClick = onStubClick)
            DockToolItem(icon = Icons.Rounded.AutoAwesome, label = "Effects", onClick = onStubClick)
            DockToolItem(icon = Icons.Rounded.Tune, label = "Adjust", onClick = onStubClick)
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
