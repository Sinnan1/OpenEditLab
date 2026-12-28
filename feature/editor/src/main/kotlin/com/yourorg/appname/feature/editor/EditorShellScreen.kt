package com.yourorg.appname.feature.editor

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
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.engine.ProjectRepository
import com.yourorg.appname.core.model.AspectRatio
import com.yourorg.appname.core.model.Project
import kotlinx.coroutines.launch
import java.util.Locale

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

private const val COMING_NEXT_STEP_MESSAGE = "Coming in next step"

@Composable
fun EditorShellScreen(
    projectId: String,
    repository: ProjectRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var project by remember(projectId) { mutableStateOf<Project?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(projectId) {
        project = repository.loadProject(projectId)
    }

    fun showComingSoon() {
        coroutineScope.launch {
            snackbarHostState.showSnackbar(COMING_NEXT_STEP_MESSAGE)
        }
    }

    fun cycleAspectRatio() {
        val current = project ?: return
        val nextRatio = current.aspectRatio.next()
        val updated = current.copy(
            aspectRatio = nextRatio,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        project = updated
        coroutineScope.launch {
            runCatching { repository.saveProject(updated) }
                .onFailure {
                    project = current
                    snackbarHostState.showSnackbar("Failed to save aspect ratio")
                }
        }
    }

    val currentRatio = project?.aspectRatio ?: AspectRatio.PORTRAIT_9_16
    val clipCount = project?.videoClips?.size ?: 0
    val totalDurationUs = project?.totalDurationUs ?: 0L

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
                onClose = onNavigateBack,
                onExportClick = ::showComingSoon,
            )

            // 2. Preview Viewport (weight 1f)
            EditorPreviewViewport(
                aspectRatio = currentRatio,
                clipCount = clipCount,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            // 3. Transport Bar (44dp)
            EditorTransportBar(
                totalDurationUs = totalDurationUs,
            )

            // 4. Timeline Shell (180dp)
            EditorTimelineShell(
                onAddClipClick = ::showComingSoon,
                onAddAudioClick = ::showComingSoon,
            )

            // 5. Bottom Tool Dock (64dp)
            EditorToolDock(
                aspectRatio = currentRatio,
                onToolClick = ::showComingSoon,
                onRatioClick = ::cycleAspectRatio,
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

        // 1080P pill badge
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

        // Export stub button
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

@Composable
private fun EditorPreviewViewport(
    aspectRatio: AspectRatio,
    clipCount: Int,
    modifier: Modifier = Modifier,
) {
    val ratioValue = aspectRatio.widthRatio.toFloat() / aspectRatio.heightRatio.toFloat()
    Box(
        modifier = modifier
            .background(EditorCanvas)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(ratioValue, matchHeightConstraintsFirst = ratioValue < 1f)
                .background(Color(0xFF0A0A0D))
                .border(1.dp, EditorBorder),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (clipCount > 0) {
                        if (clipCount == 1) "1 clip" else "$clipCount clips"
                    } else {
                        "Tap + to add clips"
                    },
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

@Composable
private fun EditorTransportBar(totalDurationUs: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(EditorCanvas)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "00:00 / ${formatDurationUs(totalDurationUs)}",
            color = EditorTextMuted,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )

        IconButton(onClick = {}, enabled = false) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play",
                tint = EditorTextDisabled,
                modifier = Modifier.size(28.dp),
            )
        }

        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {}, enabled = false) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = EditorTextDisabled,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = {}, enabled = false) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = EditorTextDisabled,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EditorTimelineShell(
    onAddClipClick: () -> Unit,
    onAddAudioClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .background(EditorTimelineBg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top time ruler placeholder
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("00:00", "00:02", "00:04", "00:06", "00:08").forEach { tick ->
                    Text(
                        text = tick,
                        color = EditorTextDisabled,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Main video track row with CapCut-style square + button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.fillMaxWidth(0.5f))
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(EditorSurface)
                        .border(1.dp, EditorBorder, RoundedCornerShape(8.dp))
                        .clickable(onClick = onAddClipClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add clip",
                        tint = EditorTextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Muted + Add audio lane below
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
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

        // Centered vertical white playhead line
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(1.5.dp)
                .fillMaxHeight()
                .background(Color.White),
        )
    }
}

@Composable
private fun EditorToolDock(
    aspectRatio: AspectRatio,
    onToolClick: () -> Unit,
    onRatioClick: () -> Unit,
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
        DockToolItem(icon = Icons.Rounded.ContentCut, label = "Edit", onClick = onToolClick)
        DockToolItem(icon = Icons.Rounded.MusicNote, label = "Audio", onClick = onToolClick)
        DockToolItem(icon = Icons.Rounded.TextFields, label = "Text", onClick = onToolClick)
        DockToolItem(icon = Icons.Rounded.AutoAwesome, label = "Effects", onClick = onToolClick)
        DockToolItem(icon = Icons.Rounded.Tune, label = "Adjust", onClick = onToolClick)
        DockToolItem(
            icon = Icons.Rounded.AspectRatio,
            label = "Ratio",
            badge = "${aspectRatio.widthRatio}:${aspectRatio.heightRatio}",
            highlighted = true,
            onClick = onRatioClick,
        )
    }
}

@Composable
private fun DockToolItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    badge: String? = null,
    highlighted: Boolean = false,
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
            tint = if (highlighted) EditorAccent else EditorTextPrimary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = badge ?: label,
            color = if (highlighted) EditorAccent else EditorTextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun AspectRatio.next(): AspectRatio = when (this) {
    AspectRatio.PORTRAIT_9_16 -> AspectRatio.LANDSCAPE_16_9
    AspectRatio.LANDSCAPE_16_9 -> AspectRatio.SQUARE_1_1
    AspectRatio.SQUARE_1_1 -> AspectRatio.PORTRAIT_9_16
}

private fun formatDurationUs(durationUs: Long): String {
    val totalSeconds = (durationUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
