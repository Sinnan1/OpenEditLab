package com.yourorg.appname.feature.editor

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.engine.ExportPreset
import com.yourorg.appname.core.engine.ExportState
import java.util.Locale

private val ExportSheetBg = Color(0xFF101722)
private val ExportAccent = Color(0xFF00D1FF)
private val ExportOnAccent = Color(0xFF061318)
private val ExportTextPrimary = Color(0xFFF4F4F7)
private val ExportTextMuted = Color(0xFFB1C1D6)
private val ExportDanger = Color(0xFFFF5C5C)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    exportState: ExportState,
    preset: ExportPreset,
    totalDurationUs: Long,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = {
            if (exportState is ExportState.Exporting) {
                onCancelExport()
            }
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = ExportSheetBg,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (exportState) {
                ExportState.Idle -> {
                    Text(
                        text = "Export Video",
                        color = ExportTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${preset.label}  •  ${formatExportDurationUs(totalDurationUs)}",
                        color = ExportTextMuted,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = onStartExport,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ExportAccent,
                            contentColor = ExportOnAccent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Start Export", fontWeight = FontWeight.Bold)
                    }
                }

                is ExportState.Exporting -> {
                    Text(
                        text = "Exporting video",
                        color = ExportTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Keep OpenEdit Lab open until the video is saved.",
                        color = ExportTextMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = "${exportState.progressPercent}%",
                        color = ExportAccent,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { (exportState.progressPercent / 100f).coerceIn(0f, 1f) },
                        color = ExportAccent,
                        trackColor = Color(0xFF2A3B52),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    ExportDetails(preset, totalDurationUs, null)
                    Spacer(Modifier.height(20.dp))
                    OutlinedButton(
                        onClick = {
                            onCancelExport()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancel", color = ExportTextPrimary)
                    }
                }

                is ExportState.Success -> {
                    val media = rememberExportMedia(exportState.contentUri)
                    Box(contentAlignment = Alignment.BottomEnd) {
                        media?.cover?.let {
                            Image(it.asImageBitmap(), null, Modifier.size(100.dp, 76.dp)
                                .clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                        }
                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xff6ce9c3),
                            modifier = Modifier.size(if (media?.cover == null) 44.dp else 30.dp)
                                .background(ExportSheetBg, RoundedCornerShape(50)))
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Saved to Movies",
                        color = ExportTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = exportState.displayName,
                        color = ExportTextMuted,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    ExportDetails(preset, totalDurationUs, media?.fileSize)
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val shareUri = runCatching { Uri.parse(exportState.contentUri) }.getOrNull()
                                if (shareUri != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Share video"),
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                tint = ExportTextPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share", color = ExportTextPrimary)
                        }
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ExportAccent,
                                contentColor = ExportOnAccent,
                            ),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("Done", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                is ExportState.Error -> {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = ExportDanger,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Export failed",
                        color = ExportTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = exportState.message,
                        color = ExportTextMuted,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Close", color = ExportTextPrimary)
                        }
                        Button(
                            onClick = onStartExport,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ExportAccent,
                                contentColor = ExportOnAccent,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Retry", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

private data class ExportMedia(val cover: Bitmap?, val fileSize: String?)

@Composable
private fun rememberExportMedia(source: String): ExportMedia? {
    val context = LocalContext.current
    val result by produceState<ExportMedia?>(null, source) {
        value = withContext(Dispatchers.IO) {
            val uri = Uri.parse(source)
            val bytes = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull()
            val cover = if (android.os.Build.VERSION.SDK_INT >= 27) runCatching {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(context, uri)
                    reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480)
                } finally { reader.release() }
            }.getOrNull() else null
            ExportMedia(cover, bytes?.takeIf { it > 0 }?.let {
                android.text.format.Formatter.formatShortFileSize(context, it)
            })
        }
    }
    return result
}

@Composable
private fun ExportDetails(preset: ExportPreset, duration: Long, fileSize: String?) {
    Text(listOfNotNull("MP4", preset.label, formatExportDurationUs(duration), fileSize).joinToString("  ·  "),
        color = ExportTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        modifier = Modifier.background(Color(0xff1c2839), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 9.dp))
}

private fun formatExportDurationUs(durationUs: Long): String {
    val totalSeconds = (durationUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
