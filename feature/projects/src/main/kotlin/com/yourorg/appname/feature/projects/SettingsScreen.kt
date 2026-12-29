package com.yourorg.appname.feature.projects

import com.yourorg.appname.core.engine.PreviewProxies
import com.yourorg.appname.core.engine.PreviewQuality
import com.yourorg.appname.core.engine.PreviewSettings
import android.app.ActivityManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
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

private val SettingsCanvas = Color(0xFF090D14)
private val SettingsSurface = Color(0xFF141B26)
private val SettingsBorder = Color(0xFF283346)
private val SettingsAccent = Color(0xFF00D1FF)
private val SettingsOnAccent = Color(0xFF061318)
private val SettingsTextPrimary = Color(0xFFF4F4F7)
private val SettingsTextMuted = Color(0xFFA9B6C9)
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
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text("Speech models", color = SettingsTextPrimary, fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
                    Spacer(Modifier.height(5.dp))
                    Text("Transcription runs on this device. Download a model or import your own to work offline.",
                        color = SettingsTextMuted, fontSize = 13.sp, lineHeight = 19.sp)
                }

                // Built-in model tier cards
                WhisperModelTier.entries.forEach { tier ->
                    item(key = tier.fileName) {
                        val installed = installedByTier[tier]
                        val isDownloading = downloadingTier == tier
                        ModelTierCard(
                            title = tier.shortLabel,
                            description = tier.displayName.substringAfter("(", "").removeSuffix(")"),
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
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = SettingsTextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Import local .bin model",
                            color = SettingsTextPrimary,
                            fontSize = 13.sp,
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Transcription performance",
                        color = SettingsTextPrimary,
                        fontSize = 18.sp,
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
                            Text("CPU mode", color = SettingsTextPrimary, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold)
                            Row(Modifier.fillMaxWidth().background(SettingsCanvas, RoundedCornerShape(14.dp))
                                .padding(4.dp).selectableGroup()) {
                                TranscriptionThreadMode.entries.forEach { mode ->
                                    val selected = mode == threadMode
                                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) SettingsAccent.copy(alpha = .17f) else Color.Transparent)
                                        .selectable(selected, role = Role.RadioButton) {
                                            threadMode = mode
                                            preferences.threadMode = mode
                                        }, contentAlignment = Alignment.Center) {
                                        Text(mode.label.substringBefore(" ("), fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) SettingsAccent else SettingsTextMuted)
                                    }
                                }
                            }
                            Text(when (threadMode) {
                                TranscriptionThreadMode.AUTO -> "Automatically selects the thread count for this device."
                                TranscriptionThreadMode.COOL -> "Uses two threads to limit heat and power use."
                                TranscriptionThreadMode.FAST -> "Uses up to six threads for transcription."
                            }, color = SettingsTextMuted, fontSize = 12.sp, lineHeight = 17.sp)
                            HorizontalDivider(color = SettingsBorder)

                            PreferenceToggleRow(
                                title = "Skip silence",
                                subtitle = "Reduce false captions during quiet gaps.",
                                checked = skipSilenceGaps,
                                onCheckedChange = { enabled ->
                                    skipSilenceGaps = enabled
                                    preferences.skipSilenceGaps = enabled
                                },
                            )
                            HorizontalDivider(color = SettingsBorder)
                            PreferenceToggleRow(
                                title = "Precise word timing",
                                subtitle = "Uses slower DTW alignment and turns off Flash Attention.",
                                checked = useAccurateDtw,
                                onCheckedChange = { enabled ->
                                    useAccurateDtw = enabled
                                    preferences.useAccurateDtw = enabled
                                },
                            )
                        }
                    }
                }
                item { PreviewPreferencesCard() }
                item { Spacer(modifier = Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun PreviewPreferencesCard() {
    val context = LocalContext.current
    val preferences = remember(context) { PreviewSettings(context) }
    val proxies = remember(context) { PreviewProxies(context) }
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(preferences.quality) }
    var bytes by remember { mutableStateOf<Long?>(null) }
    var clearing by remember { mutableStateOf(false) }
    LaunchedEffect(proxies) { bytes = proxies.cacheBytes() }

    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = SettingsSurface,
        border = BorderStroke(1.dp, SettingsBorder)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Preview quality", color = SettingsTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PreviewQuality.entries.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        pair.forEach { option ->
                            val selected = quality == option
                            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (selected) SettingsAccent.copy(alpha = .15f) else SettingsCanvas)
                                .selectable(selected, role = Role.RadioButton) {
                                    preferences.quality = option
                                    quality = option
                                }.padding(6.dp), contentAlignment = Alignment.Center) {
                                Text(option.label, color = if (selected) SettingsAccent else SettingsTextMuted,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            Text(when (quality) {
                PreviewQuality.AUTO -> "Adapts to device performance, heat and battery saver."
                PreviewQuality.PERFORMANCE -> "360p preview for faster editing."
                PreviewQuality.BALANCED -> "540p preview with lightweight video copies."
                PreviewQuality.HIGH -> "720p preview using the original video."
            } + " Exports always use original media.", color = SettingsTextMuted, fontSize = 12.sp, lineHeight = 17.sp)
            HorizontalDivider(color = SettingsBorder)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Preview cache", Modifier.weight(1f), color = SettingsTextPrimary, fontWeight = FontWeight.Medium)
                TextButton(enabled = !clearing && (bytes ?: 0L) > 0L, onClick = {
                    clearing = true
                    scope.launch {
                        try { bytes = proxies.clearCache() } finally { clearing = false }
                    }
                }) { Text(if (clearing) "Clearing…" else "Clear cache") }
            }
            Text((bytes?.let { String.format(Locale.getDefault(), "%.1f MiB of 384 MiB", it / 1048576.0) }
                ?: "Checking storage…") + " · Cleared copies rebuild when needed.",
                color = SettingsTextMuted, fontSize = 12.sp, lineHeight = 17.sp)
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
    description: String = "",
) {
    var confirmDelete by remember(title) { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = SettingsSurface,
            title = { Text("Delete model?") },
            text = { Text("Remove $title ($subtitle) from this device? You’ll need to download or import it again to use it.") },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text("Delete", color = SettingsDanger)
                }
            },
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) Color(0xFF102735) else SettingsSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) SettingsAccent.copy(alpha = .65f) else SettingsBorder,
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
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(title, color = SettingsTextPrimary, fontSize = 16.sp, lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(if (description.isEmpty()) subtitle else "$description  ·  $subtitle",
                        color = SettingsTextMuted, fontSize = 12.sp, lineHeight = 17.sp)
                    if (isRecommended) {
                        Spacer(Modifier.height(5.dp))
                        Text("Recommended", color = SettingsAccent, fontSize = 11.sp, lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier
                                .background(SettingsAccent.copy(alpha = .1f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp))
                    }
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
                            contentDescription = null,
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
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete $title model",
                                tint = SettingsTextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    isInstalled -> {
                        TextButton(onClick = onActivate) {
                            Text("Use", color = SettingsAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete $title model",
                                tint = SettingsTextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    else -> {
                        Button(
                            onClick = onDownload,
                            enabled = downloadEnabled,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRecommended) SettingsAccent else SettingsBorder,
                                contentColor = if (isRecommended) SettingsOnAccent else SettingsTextPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 42.dp),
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = SettingsTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = SettingsTextMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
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
