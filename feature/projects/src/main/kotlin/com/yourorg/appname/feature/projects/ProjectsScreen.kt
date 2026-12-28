package com.yourorg.appname.feature.projects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yourorg.appname.core.engine.ProjectSummary
import com.yourorg.appname.core.model.AspectRatio
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ProjectsCanvas = Color(0xFF0A0A0C)
private val ProjectsSurface = Color(0xFF151519)
private val ProjectsBorder = Color(0xFF23232A)
private val ProjectsAccent = Color(0xFF00D1FF)
private val ProjectsOnAccent = Color(0xFF061318)
private val ProjectsTextPrimary = Color(0xFFF4F4F7)
private val ProjectsTextMuted = Color(0xFF8E8E9E)
private val ProjectsDanger = Color(0xFFFF5C5C)

@Composable
fun ProjectsScreen(
    viewModel: ProjectsViewModel,
    onOpenProject: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearError()
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(ProjectsCanvas)
            .statusBarsPadding()
            .navigationBarsPadding(),
        containerColor = ProjectsCanvas,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            // Top bar: clean app title + Settings gear
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "APP_NAME",
                    color = ProjectsTextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp,
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = ProjectsTextPrimary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Hero CTA card (CapCut signature)
            NewProjectHeroCard(onClick = viewModel::showCreateDialog)

            Spacer(modifier = Modifier.height(24.dp))

            // Projects section header
            Text(
                text = "Projects (${uiState.projects.size})",
                color = ProjectsTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (!uiState.isLoading && uiState.projects.isEmpty()) {
                ProjectsEmptyState(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(
                        items = uiState.projects,
                        key = { it.id },
                    ) { project ->
                        ProjectRow(
                            project = project,
                            onClick = { onOpenProject(project.id) },
                            onRename = { viewModel.requestRename(project) },
                            onDelete = { viewModel.requestDelete(project) },
                        )
                    }
                }
            }
        }
    }

    if (uiState.showCreateDialog) {
        CreateProjectDialog(
            onDismiss = viewModel::dismissCreateDialog,
            onCreate = { name, ratio ->
                viewModel.createProject(name, ratio, onOpenProject)
            },
        )
    }

    uiState.projectToRename?.let { project ->
        RenameProjectDialog(
            initialName = project.name,
            onDismiss = viewModel::dismissRenameDialog,
            onConfirm = { newName ->
                viewModel.renameProject(project.id, newName)
            },
        )
    }

    uiState.projectToDelete?.let { project ->
        DeleteProjectDialog(
            projectName = project.name,
            onDismiss = viewModel::dismissDeleteDialog,
            onConfirm = {
                viewModel.deleteProject(project.id)
            },
        )
    }
}

@Composable
private fun NewProjectHeroCard(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = ProjectsAccent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(ProjectsOnAccent, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = ProjectsAccent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "New project",
                color = ProjectsOnAccent,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ProjectRow(
    project: ProjectSummary,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = ProjectsSurface,
        border = BorderStroke(1.dp, ProjectsBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left 56dp dark thumbnail placeholder with aspect ratio badge
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0E0E12))
                    .border(1.dp, ProjectsBorder, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.MovieCreation,
                        contentDescription = null,
                        tint = ProjectsTextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = project.aspectRatio.label(),
                        color = ProjectsAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Middle column: title, date, duration + clip count
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    color = ProjectsTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = formatDate(project.updatedAtEpochMs),
                    color = ProjectsTextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(2.dp))
                val clipLabel = if (project.clipCount == 1) "1 clip" else "${project.clipCount} clips"
                Text(
                    text = "${formatDurationUs(project.totalDurationUs)}  •  $clipLabel",
                    color = ProjectsTextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }

            // Right overflow menu button
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Project options",
                        tint = ProjectsTextMuted,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = ProjectsSurface,
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename", color = ProjectsTextPrimary) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = ProjectsTextPrimary,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = ProjectsDanger) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = ProjectsDanger,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectsEmptyState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Rounded.VideoLibrary,
                contentDescription = null,
                tint = ProjectsTextMuted.copy(alpha = 0.6f),
                modifier = Modifier.size(40.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Tap New project to start editing offline",
                color = ProjectsTextMuted,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (String, AspectRatio) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var selectedRatio by remember { mutableStateOf(AspectRatio.PORTRAIT_9_16) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ProjectsSurface,
        title = {
            Text(
                text = "New project",
                color = ProjectsTextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Project name (optional)") },
                    placeholder = { Text(ProjectsViewModel.DEFAULT_PROJECT_NAME) },
                    colors = dialogTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Aspect ratio",
                    color = ProjectsTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AspectRatio.entries.forEach { ratio ->
                        val selected = ratio == selectedRatio
                        FilterChip(
                            selected = selected,
                            onClick = { selectedRatio = ratio },
                            label = { Text(ratio.label(), fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ProjectsCanvas,
                                labelColor = ProjectsTextMuted,
                                selectedContainerColor = ProjectsAccent.copy(alpha = 0.18f),
                                selectedLabelColor = ProjectsAccent,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = ProjectsBorder,
                                selectedBorderColor = ProjectsAccent,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, selectedRatio) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ProjectsAccent,
                    contentColor = ProjectsOnAccent,
                ),
            ) {
                Text("Create", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ProjectsTextMuted)
            }
        },
    )
}

@Composable
private fun RenameProjectDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ProjectsSurface,
        title = {
            Text(
                text = "Rename project",
                color = ProjectsTextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Project name") },
                colors = dialogTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ProjectsAccent,
                    contentColor = ProjectsOnAccent,
                ),
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ProjectsTextMuted)
            }
        },
    )
}

@Composable
private fun DeleteProjectDialog(
    projectName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ProjectsSurface,
        title = {
            Text(
                text = "Delete project?",
                color = ProjectsTextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Text(
                text = "\"$projectName\" will be permanently removed from this device.",
                color = ProjectsTextMuted,
                fontSize = 14.sp,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ProjectsDanger,
                    contentColor = Color.White,
                ),
            ) {
                Text("Delete", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = ProjectsTextMuted)
            }
        },
    )
}

@Composable
private fun dialogTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ProjectsAccent,
    unfocusedBorderColor = ProjectsBorder,
    focusedLabelColor = ProjectsAccent,
    unfocusedLabelColor = ProjectsTextMuted,
    focusedTextColor = ProjectsTextPrimary,
    unfocusedTextColor = ProjectsTextPrimary,
    cursorColor = ProjectsAccent,
)

private fun AspectRatio.label(): String = "${widthRatio}:${heightRatio}"

private fun formatDate(epochMs: Long): String {
    val formatter = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    return formatter.format(Date(epochMs))
}

private fun formatDurationUs(durationUs: Long): String {
    val totalSeconds = (durationUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
