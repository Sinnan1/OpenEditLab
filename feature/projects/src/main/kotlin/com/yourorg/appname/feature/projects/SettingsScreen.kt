package com.yourorg.appname.feature.projects

import android.app.ActivityManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.lyrics.CpuTopology
import com.yourorg.appname.core.lyrics.DeviceTierRecommender
import com.yourorg.appname.core.lyrics.InstalledWhisperModel
import com.yourorg.appname.core.lyrics.TranscriptionThreadMode
import com.yourorg.appname.core.lyrics.WhisperModelManager
import com.yourorg.appname.core.lyrics.WhisperModelTier
import com.yourorg.appname.core.lyrics.WhisperPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val SettingsCanvas = Color(0xFF0A0A0C)
private val SettingsSurface = Color(0xFF151519)
private val SettingsBorder = Color(0xFF23232A)
private val SettingsAccent = Color(0xFF00D1FF)
private val SettingsOnAccent = Color(0xFF061318)
private val SettingsTextPrimary = Color(0xFFF4F4F7)
private val SettingsTextMuted = Color(0xFF8E8E9E)
private val SettingsDanger = Color(0xFFFF5C5C)

@Composable
fun SettingsScreen(
    modelManager: WhisperModelManager,
    preferences: WhisperPreferences,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val recommendedTier = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        DeviceTierRecommender.recommend(
            totalRamBytes = memInfo.totalMem,
            fastCoreCount = CpuTopology.recommendedThreadCount(),
            supportsV82 = CpuTopology.supportsV82OnDevice(),
        )
    }

    var installedModels by remember { mutableStateOf<List<InstalledWhisperModel>>(emptyList()) }
    var threadMode by remember { mutableStateOf(preferences.threadMode) }
    var skipSilenceGaps by remember { mutableStateOf(preferences.skipSilenceGaps) }
    var useAccurateDtw by remember { mutableStateOf(preferences.useAccurateDtw) }

    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var downloadingTier by remember { mutableStateOf<WhisperModelTier?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }

    suspend fun reloadModels() {
        installedModels = runCatching { modelManager.listInstalledModels() }.getOrDefault(emptyList())
    }

    LaunchedEffect(Unit) {
        reloadModels()
    }

    val importModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            runCatching { modelManager.importLocalModel(uri) }
                .onSuccess { file ->
                    reloadModels()
                    snackbarHostState.showSnackbar("Imported ${file.name}")
                }
                .onFailure { error ->
                    snackbarHostState.showSnackbar(error.localizedMessage ?: "Import failed")
                }
        }
    }

    fun startDownload(tier: WhisperModelTier) {
        downloadJob?.cancel()
        downloadingTier = tier
        downloadProgress = 0f
        downloadJob = coroutineScope.launch {
            try {
                modelManager.downloadModel(tier) { downloaded, total ->
                    if (total > 0L) {
                        downloadProgress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    }
                }
                reloadModels()
                snackbarHostState.showSnackbar("${tier.shortLabel} model ready")
            } catch (_: CancellationException) {
                // Cancelled by user
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(e.localizedMessage ?: "Download failed")
            } finally {
                downloadingTier = null
                downloadProgress = 0f
                downloadJob = null
            }
        }
    }

    val installedByTier = remember(installedModels) {
        installedModels.filter { it.tier != null }.associateBy { it.tier!! }
    }
    val customModels = remember(installedModels) {
        installedModels.filter { it.tier == null }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(SettingsCanvas)
            .statusBarsPadding()
            .navigationBarsPadding(),
        containerColor = SettingsCanvas,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = SettingsTextPrimary,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Settings",
                    color = SettingsTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = "Offline Speech Models",
                        color = SettingsTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "All transcription runs 100% on-device. Downloads only happen when tapped.",
                        color = SettingsTextMuted,
                        fontSize = 12.sp,
                    )
                }

                // Built-in model tier cards
                WhisperModelTier.entries.forEach { tier ->
                    item(key = tier.fileName) {
                        val installed = installedByTier[tier]
                        val isDownloading = downloadingTier == tier
                        ModelTierCard(
                            title = tier.displayName,
                            subtitle = if (installed != null) {
                                formatBytes(installed.sizeBytes)
                            } else {
                                "~${tier.approxSizeMb} MB"
                            },
                            isRecommended = tier == recommendedTier,
                            isInstalled = installed != null,
                            isActive = installed?.isActive == true,
                            isDownloading = isDownloading,
                            downloadProgress = downloadProgress,
                            downloadEnabled = downloadingTier == null,
                            onDownload = { startDownload(tier) },
                            onCancelDownload = { downloadJob?.cancel() },
                            onActivate = {
                                coroutineScope.launch {
                                    modelManager.setActiveModel(tier.fileName)
                                    reloadModels()
                                }
                            },
                            onDelete = {
                                coroutineScope.launch {
                                    modelManager.deleteModel(tier.fileName)
                                    reloadModels()
                                }
                            },
                        )
                    }
                }

                // Any custom offline-imported .bin models
                customModels.forEach { custom ->
                    item(key = custom.fileName) {
                        ModelTierCard(
                            title = custom.displayName,
                            subtitle = "Custom • ${formatBytes(custom.sizeBytes)}",
                            isRecommended = false,
                            isInstalled = true,
                            isActive = custom.isActive,
                            isDownloading = false,
                            downloadProgress = 0f,
                            downloadEnabled = false,
                            onDownload = {},
                            onCancelDownload = {},
                            onActivate = {
                                coroutineScope.launch {
                                    modelManager.setActiveModel(custom.fileName)
                                    reloadModels()
                                }
                            },
                            onDelete = {
                                coroutineScope.launch {
                                    modelManager.deleteModel(custom.fileName)
                                    reloadModels()
                                }
                            },
                        )
                    }
                }

                item {
                    OutlinedButton(
                        onClick = {
                            importModelLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        border = BorderStroke(1.dp, SettingsBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = SettingsTextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Import local .bin model (Offline)",
                            color = SettingsTextPrimary,
                            fontSize = 13.sp,
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Transcription Performance",
                        color = SettingsTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Performance settings card
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = SettingsSurface,
                        border = BorderStroke(1.dp, SettingsBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "CPU Thread Mode",
                                color = SettingsTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TranscriptionThreadMode.entries.forEach { mode ->
                                    val selected = mode == threadMode
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            threadMode = mode
                                            preferences.threadMode = mode
                                        },
                                        label = { Text(mode.label, fontSize = 12.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = SettingsCanvas,
                                            labelColor = SettingsTextMuted,
                                            selectedContainerColor = SettingsAccent.copy(alpha = 0.18f),
                                            selectedLabelColor = SettingsAccent,
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = SettingsBorder,
                                            selectedBorderColor = SettingsAccent,
                                        ),
                                    )
                                }
                            }

                            PreferenceToggleRow(
                                title = "Skip silence gaps",
                                subtitle = "Faster & reduces quiet-gap hallucinations",
                                checked = skipSilenceGaps,
                                onCheckedChange = { enabled ->
                                    skipSilenceGaps = enabled
                                    preferences.skipSilenceGaps = enabled
                                },
                            )

                            PreferenceToggleRow(
                                title = "Accurate DTW timestamps",
                                subtitle = "Slower · disables Flash Attention",
                                checked = useAccurateDtw,
                                onCheckedChange = { enabled ->
                                    useAccurateDtw = enabled
                                    preferences.useAccurateDtw = enabled
                                },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun ModelTierCard(
    title: String,
    subtitle: String,
    isRecommended: Boolean,
    isInstalled: Boolean,
    isActive: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float,
    downloadEnabled: Boolean,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SettingsSurface,
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) SettingsAccent else SettingsBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            color = SettingsTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isRecommended) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = SettingsAccent.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "Recommended",
                                    color = SettingsAccent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = SettingsTextMuted,
                        fontSize = 12.sp,
                    )
                }

                when {
                    isDownloading -> {
                        TextButton(onClick = onCancelDownload) {
                            Text("Cancel", color = SettingsDanger, fontSize = 12.sp)
                        }
                    }

                    isActive -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Active",
                            tint = SettingsAccent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Active",
                            color = SettingsAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete model",
                                tint = SettingsDanger,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    isInstalled -> {
                        TextButton(onClick = onActivate) {
                            Text("Use", color = SettingsAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete model",
                                tint = SettingsDanger,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    else -> {
                        Button(
                            onClick = onDownload,
                            enabled = downloadEnabled,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SettingsAccent,
                                contentColor = SettingsOnAccent,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Download", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (isDownloading) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        color = SettingsAccent,
                        trackColor = SettingsBorder,
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp),
                    )
                    Text(
                        text = "${(downloadProgress * 100f).roundToInt()}%",
                        color = SettingsAccent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = SettingsTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                color = SettingsTextMuted,
                fontSize = 11.sp,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SettingsOnAccent,
                checkedTrackColor = SettingsAccent,
                uncheckedThumbColor = SettingsTextMuted,
                uncheckedTrackColor = SettingsCanvas,
                uncheckedBorderColor = SettingsBorder,
            ),
        )
    }
}

private fun formatBytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.0f MB", mb)
}
