package com.yourorg.appname.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.lyrics.AudioTranscriptionSource
import com.yourorg.appname.core.lyrics.InstalledWhisperModel
import com.yourorg.appname.core.lyrics.LyricGenerationMode
import com.yourorg.appname.core.lyrics.WhisperModelTier
import com.yourorg.appname.core.model.LyricCue
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val LyricsDrawerBg = CapCutSheetColors.Background
private val LyricsSurface = CapCutSheetColors.Surface
private val LyricsBorder = CapCutSheetColors.Border
private val LyricsAccent = CapCutSheetColors.Accent
private val LyricsOnAccent = CapCutSheetColors.OnAccent
private val LyricsTextPrimary = CapCutSheetColors.TextPrimary
private val LyricsTextMuted = CapCutSheetColors.TextMuted
private val LyricsDanger = CapCutSheetColors.Danger

private data class LanguageOption(val code: String, val label: String)

private val LANGUAGE_OPTIONS = listOf(
    LanguageOption("auto", "Auto"),
    LanguageOption("en", "English"),
    LanguageOption("ur", "Urdu"),
    LanguageOption("hi", "Hindi"),
    LanguageOption("ar", "Arabic"),
    LanguageOption("es", "Spanish"),
)

@Composable
fun LyricsDrawer(
    modelReadyName: String?,
    installedModels: List<InstalledWhisperModel>,
    recommendedModelTier: WhisperModelTier,
    downloadingTier: WhisperModelTier?,
    selectedLanguageCode: String,
    selectedGenerationMode: LyricGenerationMode = LyricGenerationMode.TRANSCRIBE_ORIGINAL,
    selectedAudioSource: AudioTranscriptionSource,
    musicModeEnabled: Boolean,
    hasAudioClips: Boolean,
    useDtwTiming: Boolean,
    generationState: LyricGenerationState,
    lyricCues: List<LyricCue>,
    streamingCues: List<LyricCue>,
    onSelectLanguage: (String) -> Unit,
    onSelectGenerationMode: (LyricGenerationMode) -> Unit = {},
    onSelectAudioSource: (AudioTranscriptionSource) -> Unit,
    onToggleMusicMode: () -> Unit,
    onToggleUseDtw: () -> Unit,
    onSelectActiveModel: (String) -> Unit,
    onDownloadTier: (WhisperModelTier) -> Unit,
    onImportLocalModel: () -> Unit,
    onGenerateLyrics: () -> Unit,
    onTranslateExisting: () -> Unit = {},
    onCancel: () -> Unit,
    onSeekToCue: (Long) -> Unit,
    onEditCue: (cueId: String, newText: String) -> Unit,
    onEditCueTranslation: (cueId: String, newTranslation: String?) -> Unit = { _, _ -> },
    onDeleteCue: (cueId: String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var cueToEdit by remember { mutableStateOf<LyricCue?>(null) }
    var showModelMenu by remember { mutableStateOf(false) }
    var showTimingHelp by remember { mutableStateOf(false) }
    val feedback = LocalHapticFeedback.current
    if (showTimingHelp) {
        AlertDialog(
            onDismissRequest = { showTimingHelp = false },
            title = { Text("Caption timing") },
            text = {
                Text(
                    "Fast mode uses Flash Attention to process audio efficiently.\n\n" +
                        "Precise timing (DTW) matches each word to the audio more closely. " +
                        "It takes longer and uses more memory.\n\n" +
                        "Swipe the language row to find the DTW switch.",
                )
            },
            confirmButton = { TextButton(onClick = { showTimingHelp = false }) { Text("Got it") } },
        )
    }


    val isBusy = generationState is LyricGenerationState.DownloadingModel ||
        generationState is LyricGenerationState.ExtractingAudio ||
        generationState is LyricGenerationState.LoadingModel ||
        generationState is LyricGenerationState.Transcribing ||
        generationState is LyricGenerationState.Translating

    CapCutToolSheet(
        title = "Auto-Lyrics",
        onDone = onDismiss,
        modifier = modifier,
        leadingAction = {
            TextButton(
                onClick = onClearAll,
                enabled = lyricCues.isNotEmpty() && !isBusy,
            ) {
                Text(
                    text = "Clear",
                    color = if (lyricCues.isNotEmpty() && !isBusy) LyricsTextPrimary else LyricsTextMuted.copy(alpha = 0.4f),
                    fontSize = 13.sp,
                )
            }
        },
    ) {
        // Active progress banner (downloading / extracting / loading / transcribing / translating)
        if (isBusy) {
            var elapsedSeconds by remember(generationState::class) { mutableIntStateOf(0) }
            LaunchedEffect(
                generationState is LyricGenerationState.Transcribing ||
                    generationState is LyricGenerationState.Translating,
            ) {
                if (generationState is LyricGenerationState.Transcribing ||
                    generationState is LyricGenerationState.Translating
                ) {
                    while (true) {
                        delay(1_000L)
                        elapsedSeconds++
                    }
                }
            }

            val (stageLabel, progress) = when (generationState) {
                is LyricGenerationState.DownloadingModel ->
                    if (downloadingTier != null) {
                        "Downloading Whisper ${downloadingTier.shortLabel}..." to generationState.progress
                    } else {
                        "Importing Whisper model..." to generationState.progress
                    }

                is LyricGenerationState.ExtractingAudio ->
                    "Extracting & mixing audio..." to (generationState.progress * 0.2f)

                LyricGenerationState.LoadingModel ->
                    "Loading Whisper model..." to 0.2f

                is LyricGenerationState.Transcribing -> {
                    val pct = (20f + generationState.progress * 80f).roundToInt()
                    val label = if (generationState.progress <= 0.001f && elapsedSeconds > 0) {
                        "Transcribing lyrics... (${elapsedSeconds}s)"
                    } else {
                        "Transcribing lyrics... $pct%"
                    }
                    label to (0.2f + generationState.progress * 0.8f)
                }

                is LyricGenerationState.Translating -> {
                    val pct = (20f + generationState.progress * 80f).roundToInt()
                    val label = if (generationState.progress <= 0.001f && elapsedSeconds > 0) {
                        "Translating to English... (${elapsedSeconds}s)"
                    } else {
                        "Translating to English... $pct%"
                    }
                    label to (0.2f + generationState.progress * 0.8f)
                }

                LyricGenerationState.Idle,
                is LyricGenerationState.Error,
                -> "" to 0f
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stageLabel, color = LyricsTextPrimary, fontSize = 13.sp)
                    Text(
                        text = "${(progress * 100f).roundToInt()}%",
                        color = LyricsAccent,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = LyricsAccent,
                    trackColor = LyricsBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                )
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Cancel", color = LyricsTextPrimary)
                }
                if (streamingCues.isNotEmpty()) {
                    val streamListState = rememberLazyListState()
                    LaunchedEffect(streamingCues.size) {
                        streamListState.animateScrollToItem((streamingCues.size - 1).coerceAtLeast(0))
                    }
                    LazyColumn(
                        state = streamListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(streamingCues, key = { it.id }) { cue ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(LyricsSurface)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = formatLyricTimestamp(cue.startUs),
                                    color = LyricsAccent,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.width(38.dp),
                                )
                                Text(
                                    text = cue.text,
                                    color = LyricsTextPrimary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
            return@CapCutToolSheet
        }

        if (generationState is LyricGenerationState.Error) {
            Text(
                text = generationState.message,
                color = LyricsDanger,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        val activeModel = installedModels.firstOrNull { it.isActive }
            ?: installedModels.firstOrNull { it.fileName == modelReadyName }
            ?: installedModels.firstOrNull()

        if (modelReadyName == null && installedModels.isEmpty()) {
            // Model setup card: device-recommended tier highlighted + Tiny/Base/Small + Offline Import
            val orderedTiers = remember(recommendedModelTier) {
                listOf(recommendedModelTier) + WhisperModelTier.entries.filter { it != recommendedModelTier }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Download a model once to create captions offline",
                    color = LyricsTextMuted,
                    fontSize = 12.sp,
                )

                orderedTiers.forEach { tier ->
                    val isRecommended = tier == recommendedModelTier
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = LyricsSurface,
                        border = BorderStroke(
                            width = if (isRecommended) 1.5.dp else 1.dp,
                            color = if (isRecommended) LyricsAccent else LyricsBorder,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${tier.shortLabel} (${tier.approxSizeMb} MB)",
                                        color = LyricsTextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (isRecommended) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = LyricsAccent.copy(alpha = 0.16f),
                                        ) {
                                            Text(
                                                text = "Recommended",
                                                color = LyricsAccent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = tier.displayName,
                                    color = LyricsTextMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            Button(
                                onClick = { onDownloadTier(tier) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isRecommended) LyricsAccent else LyricsBorder,
                                    contentColor = if (isRecommended) LyricsOnAccent else LyricsTextPrimary,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Get", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onImportLocalModel,
                    border = BorderStroke(1.dp, LyricsBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = LyricsTextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Import .bin (Offline)", color = LyricsTextPrimary, fontSize = 12.sp)
                }
            }
        } else {
            // Compact active-model selector pill + quick switch menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box {
                    val pillLabel = if (activeModel != null) {
                        val name = activeModel.tier?.shortLabel ?: activeModel.displayName
                        "$name · ${formatModelSizeMb(activeModel.sizeBytes)}"
                    } else {
                        modelReadyName.orEmpty()
                    }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = installedModels.isNotEmpty()) {
                                showModelMenu = true
                            },
                        shape = RoundedCornerShape(8.dp),
                        color = LyricsSurface,
                        border = BorderStroke(1.dp, LyricsBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = pillLabel,
                                color = LyricsTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (installedModels.size > 1) {
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Switch model",
                                    tint = LyricsTextMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = showModelMenu,
                        onDismissRequest = { showModelMenu = false },
                        containerColor = LyricsSurface,
                    ) {
                        installedModels.forEach { model ->
                            val itemLabel = buildString {
                                append(model.tier?.shortLabel ?: model.displayName)
                                append(" · ")
                                append(formatModelSizeMb(model.sizeBytes))
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = itemLabel,
                                        color = if (model.isActive) LyricsAccent else LyricsTextPrimary,
                                        fontWeight = if (model.isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        fontSize = 13.sp,
                                    )
                                },
                                trailingIcon = if (model.isActive) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Active",
                                            tint = LyricsAccent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    showModelMenu = false
                                    onSelectActiveModel(model.fileName)
                                },
                            )
                        }
                    }
                }

                Text(
                    text = if (useDtwTiming) "Precise timing  ⓘ" else "Fast timing  ⓘ",
                    modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Explain caption timing") {
                        showTimingHelp = true
                    }.padding(vertical = 8.dp),
                    color = LyricsAccent,
                    fontSize = 11.sp,
                )
            }

            // Language chips
            val languages = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollHints(languages, LyricsDrawerBg, outside = true)
                    .horizontalScroll(languages),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LANGUAGE_OPTIONS.forEach { option ->
                    val selected = option.code == selectedLanguageCode
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (!selected) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectLanguage(option.code)
                        },
                        label = { Text(option.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = LyricsSurface,
                            labelColor = LyricsTextMuted,
                            selectedContainerColor = LyricsAccent.copy(alpha = 0.18f),
                            selectedLabelColor = LyricsAccent,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = LyricsBorder,
                            selectedBorderColor = LyricsAccent,
                        ),
                    )
                }
                FilterChip(
                    selected = musicModeEnabled,
                    onClick = onToggleMusicMode,
                    label = { Text("Singing / Music", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = LyricsSurface,
                        labelColor = LyricsTextMuted,
                        selectedContainerColor = LyricsAccent.copy(alpha = 0.18f),
                        selectedLabelColor = LyricsAccent,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = musicModeEnabled,
                        borderColor = LyricsBorder,
                        selectedBorderColor = LyricsAccent,
                    ),
                )
                if (hasAudioClips) {
                    AudioTranscriptionSource.entries.forEach { source ->
                        val selected = source == selectedAudioSource
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectAudioSource(source) },
                            label = { Text(source.shortLabel, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = LyricsSurface,
                                labelColor = LyricsTextMuted,
                                selectedContainerColor = LyricsAccent.copy(alpha = 0.18f),
                                selectedLabelColor = LyricsAccent,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = LyricsBorder,
                                selectedBorderColor = LyricsAccent,
                            ),
                        )
                    }
                }
                FilterChip(
                    selected = useDtwTiming,
                    onClick = onToggleUseDtw,
                    label = { Text("Precise timing (DTW)", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = LyricsSurface,
                        labelColor = LyricsTextMuted,
                        selectedContainerColor = LyricsAccent.copy(alpha = 0.18f),
                        selectedLabelColor = LyricsAccent,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = useDtwTiming,
                        borderColor = LyricsBorder,
                        selectedBorderColor = LyricsAccent,
                    ),
                )
            }

            // 3-way generation mode pills: Original | To English | Bilingual (Orig + EN)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(LyricsSurface)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    LyricGenerationMode.TRANSCRIBE_ORIGINAL to "Original",
                    LyricGenerationMode.TRANSLATE_TO_ENGLISH to "To English",
                    LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH to "Bilingual",
                ).forEach { (mode, label) ->
                    val selected = mode == selectedGenerationMode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) LyricsAccent.copy(alpha = 0.22f) else Color.Transparent)
                            .semantics { this.selected = selected }
                            .clickable(role = Role.RadioButton) {
                                if (!selected) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectGenerationMode(mode)
                            }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (selected) LyricsAccent else LyricsTextMuted,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            // Generate CTA + quick Translate to EN button when cues already exist
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onGenerateLyrics,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LyricsAccent,
                        contentColor = LyricsOnAccent,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    val ctaLabel = when (selectedGenerationMode) {
                        LyricGenerationMode.TRANSCRIBE_ORIGINAL -> "Generate Lyrics"
                        LyricGenerationMode.TRANSLATE_TO_ENGLISH -> "Generate English"
                        LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH -> "Generate both"
                    }
                    Text(ctaLabel, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                if (lyricCues.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onTranslateExisting,
                        border = BorderStroke(1.dp, LyricsAccent.copy(alpha = 0.65f)),
                        modifier = Modifier.height(38.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = null,
                            tint = LyricsAccent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Translate EN", color = LyricsAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (lyricCues.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (selectedGenerationMode) {
                            LyricGenerationMode.TRANSCRIBE_ORIGINAL -> "Choose the spoken language or let Auto detect it."
                            LyricGenerationMode.TRANSLATE_TO_ENGLISH -> "Translate speech into English captions."
                            LyricGenerationMode.BILINGUAL_ORIGINAL_AND_ENGLISH -> "Show the original with English underneath."
                        },
                        color = LyricsTextMuted,
                        fontSize = 11.sp,
                    )
                }
            } else {
                val hasTranslations = remember(lyricCues) { lyricCues.any { !it.translatedText.isNullOrBlank() } }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(lyricCues, key = { it.id }) { cue ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(LyricsSurface)
                                .clickable { onSeekToCue(cue.startUs) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatLyricTimestamp(cue.startUs),
                                color = LyricsAccent,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(42.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cue.text,
                                    color = LyricsTextPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val translation = cue.translatedText
                                if (!translation.isNullOrBlank()) {
                                    Text(
                                        text = translation,
                                        color = LyricsAccent.copy(alpha = 0.85f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else if (hasTranslations) {
                                    Text("Add English with the pencil", color = LyricsTextMuted, fontSize = 11.sp)
                                }
                            }
                            IconButton(
                                onClick = { cueToEdit = cue },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit cue",
                                    tint = LyricsTextMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                onClick = { onDeleteCue(cue.id) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete cue",
                                    tint = LyricsDanger,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    cueToEdit?.let { cue ->
        var text by remember(cue.id) { mutableStateOf(cue.text) }
        var translation by remember(cue.id) { mutableStateOf(cue.translatedText.orEmpty()) }
        AlertDialog(
            onDismissRequest = { cueToEdit = null },
            containerColor = LyricsSurface,
            title = {
                Text("Edit Lyric Line", color = LyricsTextPrimary, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Original", fontSize = 11.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LyricsAccent,
                            unfocusedBorderColor = LyricsBorder,
                            focusedTextColor = LyricsTextPrimary,
                            unfocusedTextColor = LyricsTextPrimary,
                            cursorColor = LyricsAccent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = translation,
                        onValueChange = { translation = it },
                        label = { Text("English Translation (optional)", fontSize = 11.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LyricsAccent,
                            unfocusedBorderColor = LyricsBorder,
                            focusedTextColor = LyricsAccent,
                            unfocusedTextColor = LyricsTextPrimary,
                            cursorColor = LyricsAccent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditCue(cue.id, text)
                        onEditCueTranslation(cue.id, translation.trim().ifEmpty { null })
                        cueToEdit = null
                    },
                    enabled = text.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LyricsAccent,
                        contentColor = LyricsOnAccent,
                    ),
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { cueToEdit = null }) {
                    Text("Cancel", color = LyricsTextMuted)
                }
            },
        )
    }
}

private fun formatModelSizeMb(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.0f MB", mb)
}

private fun formatLyricTimestamp(timeUs: Long): String {
    val totalSeconds = (timeUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
