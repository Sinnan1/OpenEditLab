package com.yourorg.appname.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.yourorg.appname.core.engine.ThumbnailExtractor
import com.yourorg.appname.core.model.VideoClip
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private val TimelineBg = Color(0xFF101013)
private val TimelineSurface = Color(0xFF1A1A20)
private val TimelineTilePlaceholder = Color(0xFF1D1D24)
private val TimelineBorder = Color(0xFF282832)
private val TimelineAccent = Color(0xFF00D1FF)
private val TimelineTextMuted = Color(0xFF8A8A98)
private val TimelineRulerTick = Color(0xFF4A4A55)
private val TimelineRulerLabel = Color(0xFF7A7A88)
private val TimelineHandleColor = Color.White
private val TimelineHandleGrip = Color(0xFF18181D)

private val RULER_HEIGHT = 24.dp
private val VIDEO_TRACK_HEIGHT = 56.dp
private val AUDIO_LANE_HEIGHT = 34.dp
private val TRIM_HANDLE_VISUAL_WIDTH = 16.dp
private val TRIM_HANDLE_TOUCH_WIDTH = 28.dp
private val TILE_WIDTH_DP = 44.dp
private val THUMBNAIL_TARGET_HEIGHT_PX = 120
private const val SCRUB_SEEK_THROTTLE_MS = 50L

private data class ActiveTrimState(
    val clipId: String,
    val edge: TrimEdge,
    val previewStartUs: Long,
    val previewEndUs: Long,
)

@Composable
fun FilmstripTimeline(
    clips: List<VideoClip>,
    selectedClipId: String?,
    currentPositionUs: Long,
    totalDurationUs: Long,
    isPlaying: Boolean,
    isImporting: Boolean,
    thumbnailExtractor: ThumbnailExtractor,
    onPausePlayback: () -> Unit,
    onSeekToUs: (Long) -> Unit,
    onScrubPositionChanged: (Long?) -> Unit,
    onSelectClip: (String?) -> Unit,
    onTrimClip: (clipId: String, newTrimStartUs: Long, newTrimEndUs: Long) -> Unit,
    onAddClipClick: () -> Unit,
    onAddAudioClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val densityValue = density.density
    val minPxPerSec = remember(densityValue) { TimelineGeometry.minPxPerSec(densityValue) }
    val maxPxPerSec = remember(densityValue) { TimelineGeometry.maxPxPerSec(densityValue) }
    val minLabelSpacingPx = remember(density) {
        with(density) { TimelineGeometry.DEFAULT_MIN_LABEL_SPACING_DP.dp.toPx() }
    }
    val scrollState = rememberScrollState()

    var pxPerSec by remember(densityValue) {
        mutableFloatStateOf(TimelineGeometry.defaultPxPerSec(densityValue))
    }
    var isPinching by remember { mutableStateOf(false) }
    var pendingZoomAnchorUs by remember { mutableStateOf<Long?>(null) }
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var wasScrollingByUser by remember { mutableStateOf(false) }
    var lastSeekDispatchMs by remember { mutableLongStateOf(0L) }
    var activeTrim by remember { mutableStateOf<ActiveTrimState?>(null) }

    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestTotalDurationUs by rememberUpdatedState(totalDurationUs)
    val latestPxPerSec by rememberUpdatedState(pxPerSec)
    val latestOnPause by rememberUpdatedState(onPausePlayback)
    val latestOnSeek by rememberUpdatedState(onSeekToUs)
    val latestOnScrubPosition by rememberUpdatedState(onScrubPositionChanged)

    // Apply transient trim preview to clip list while dragging a handle
    val displayClips = remember(clips, activeTrim) {
        val trim = activeTrim ?: return@remember clips
        clips.map { clip ->
            if (clip.id == trim.clipId) {
                clip.copy(trimStartUs = trim.previewStartUs, trimEndUs = trim.previewEndUs)
            } else {
                clip
            }
        }
    }
    val clipLayouts = remember(displayClips, pxPerSec) {
        TimelineGeometry.computeClipLayouts(displayClips, pxPerSec)
    }
    val effectiveTotalDurationUs = remember(displayClips) {
        displayClips.sumOf { it.trimmedDurationUs }
    }

    // 0. Re-anchor scroll position after pinch-to-zoom remeasures timeline width
    LaunchedEffect(pxPerSec, pendingZoomAnchorUs) {
        val anchorUs = pendingZoomAnchorUs ?: return@LaunchedEffect
        val targetPx = TimelineGeometry.timeUsToPx(anchorUs, pxPerSec).roundToInt()
        isProgrammaticScroll = true
        try {
            scrollState.scrollTo(targetPx)
        } finally {
            isProgrammaticScroll = false
        }
    }

    // 1. Playback -> scroll sync (programmatic, does not trigger user-scrub feedback loop)
    LaunchedEffect(currentPositionUs, pxPerSec, isPlaying, activeTrim, isPinching) {
        if (!isPlaying || activeTrim != null || isPinching || scrollState.isScrollInProgress) return@LaunchedEffect
        val targetPx = TimelineGeometry.timeUsToPx(currentPositionUs, pxPerSec).roundToInt()
        if (targetPx != scrollState.value) {
            isProgrammaticScroll = true
            try {
                scrollState.scrollTo(targetPx)
            } finally {
                isProgrammaticScroll = false
            }
        }
    }

    // 2. Scroll -> playback pause + throttled seek + final exact seek on settle
    LaunchedEffect(scrollState.isScrollInProgress, scrollState.value, pxPerSec, activeTrim, isPinching) {
        if (isProgrammaticScroll || activeTrim != null || isPinching || pendingZoomAnchorUs != null) {
            return@LaunchedEffect
        }

        if (scrollState.isScrollInProgress) {
            wasScrollingByUser = true
            if (latestIsPlaying) {
                latestOnPause()
            }
            val scrubUs = TimelineGeometry.pxToTimeUs(scrollState.value.toFloat(), latestPxPerSec)
                .coerceIn(0L, latestTotalDurationUs.coerceAtLeast(0L))
            latestOnScrubPosition(scrubUs)

            val now = System.currentTimeMillis()
            if (now - lastSeekDispatchMs >= SCRUB_SEEK_THROTTLE_MS) {
                lastSeekDispatchMs = now
                latestOnSeek(scrubUs)
            }
        } else if (wasScrollingByUser) {
            wasScrollingByUser = false
            val finalUs = TimelineGeometry.pxToTimeUs(scrollState.value.toFloat(), latestPxPerSec)
                .coerceIn(0L, latestTotalDurationUs.coerceAtLeast(0L))
            latestOnSeek(finalUs)
            latestOnScrubPosition(null)
        }
    }

    // Keep scroll offset valid when total duration shrinks (e.g. after delete/trim)
    LaunchedEffect(effectiveTotalDurationUs, pxPerSec) {
        if (activeTrim != null || scrollState.isScrollInProgress) return@LaunchedEffect
        val maxPx = TimelineGeometry.timeUsToPx(effectiveTotalDurationUs, pxPerSec).roundToInt()
        if (scrollState.value > maxPx) {
            isProgrammaticScroll = true
            try {
                scrollState.scrollTo(maxPx)
            } finally {
                isProgrammaticScroll = false
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .background(TimelineBg)
            // Intercept 2-finger pinch in Initial pass before horizontalScroll consumes touches
            .pointerInput(minPxPerSec, maxPxPerSec) {
                awaitEachGesture {
                    try {
                        do {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                if (!isPinching) {
                                    isPinching = true
                                    if (latestIsPlaying) {
                                        latestOnPause()
                                    }
                                    pendingZoomAnchorUs = TimelineGeometry.pxToTimeUs(
                                        scrollState.value.toFloat(),
                                        latestPxPerSec,
                                    )
                                }
                                val zoom = event.calculateZoom()
                                if (!zoom.isNaN() && zoom > 0f && zoom != 1f) {
                                    val newScale = (latestPxPerSec * zoom).coerceIn(
                                        minPxPerSec,
                                        maxPxPerSec,
                                    )
                                    if (newScale != latestPxPerSec) {
                                        pxPerSec = newScale
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            } else if (isPinching) {
                                // Keep consuming until the last finger lifts so no stray scroll/tap fires
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        if (isPinching) {
                            isPinching = false
                            pendingZoomAnchorUs = null
                        }
                    }
                }
            },
    ) {
        val viewportWidthDp = maxWidth
        val halfViewportDp = viewportWidthDp / 2f
        val contentDurationWidthPx = max(
            TimelineGeometry.timeUsToPx(effectiveTotalDurationUs, pxPerSec),
            1f,
        )
        val contentDurationWidthDp = with(density) { contentDurationWidthPx.toDp() }
        val trackRowWidthDp = contentDurationWidthDp + 64.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(
                    state = scrollState,
                    enabled = activeTrim == null && !isPinching,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onSelectClip(null) },
                ),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = halfViewportDp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(modifier = Modifier.height(2.dp))

                // Top time ruler (24dp)
                TimelineRuler(
                    totalDurationUs = max(effectiveTotalDurationUs, 4_000_000L),
                    pxPerSec = pxPerSec,
                    minLabelSpacingPx = minLabelSpacingPx,
                    modifier = Modifier
                        .width(maxOf(trackRowWidthDp, halfViewportDp))
                        .height(RULER_HEIGHT),
                )

                // Main video filmstrip track (56dp)
                Row(
                    modifier = Modifier.height(VIDEO_TRACK_HEIGHT),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(contentDurationWidthDp)
                            .height(VIDEO_TRACK_HEIGHT),
                    ) {
                        clipLayouts.forEach { layout ->
                            val isSelected = layout.clip.id == selectedClipId
                            val originalClip = clips.firstOrNull { it.id == layout.clip.id } ?: layout.clip
                            val leftDp = with(density) { layout.leftPx.toDp() }
                            val widthDp = with(density) { layout.widthPx.coerceAtLeast(24f).toDp() }

                            FilmstripClipItem(
                                clip = layout.clip,
                                originalClip = originalClip,
                                isSelected = isSelected,
                                pxPerSec = pxPerSec,
                                thumbnailExtractor = thumbnailExtractor,
                                clipWidthDp = widthDp,
                                onClick = {
                                    val next = if (isSelected) null else layout.clip.id
                                    onSelectClip(next)
                                },
                                onTrimDragStart = {
                                    if (latestIsPlaying) latestOnPause()
                                },
                                onTrimDrag = { edge, preview ->
                                    activeTrim = ActiveTrimState(
                                        clipId = originalClip.id,
                                        edge = edge,
                                        previewStartUs = preview.trimStartUs,
                                        previewEndUs = preview.trimEndUs,
                                    )
                                    val cutOffsetUs = if (edge == TrimEdge.LEFT) {
                                        layout.startUs
                                    } else {
                                        layout.startUs + (preview.trimEndUs - preview.trimStartUs)
                                    }
                                    latestOnScrubPosition(cutOffsetUs)
                                    val now = System.currentTimeMillis()
                                    if (now - lastSeekDispatchMs >= SCRUB_SEEK_THROTTLE_MS) {
                                        lastSeekDispatchMs = now
                                        latestOnSeek(cutOffsetUs)
                                    }
                                },
                                onTrimDragEnd = {
                                    val committed = activeTrim
                                    activeTrim = null
                                    latestOnScrubPosition(null)
                                    if (committed != null) {
                                        onTrimClip(
                                            committed.clipId,
                                            committed.previewStartUs,
                                            committed.previewEndUs,
                                        )
                                    }
                                },
                                onTrimDragCancel = {
                                    activeTrim = null
                                    latestOnScrubPosition(null)
                                },
                                modifier = Modifier
                                    .offset(x = leftDp)
                                    .width(widthDp)
                                    .height(VIDEO_TRACK_HEIGHT)
                                    .zIndex(if (isSelected) 2f else 0f),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(if (clips.isEmpty()) 0.dp else 10.dp))

                    // CapCut-style square + button right after last clip
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(TimelineSurface)
                            .border(1.dp, TimelineBorder, RoundedCornerShape(8.dp))
                            .clickable(enabled = !isImporting, onClick = onAddClipClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isImporting) {
                            CircularProgressIndicator(
                                color = TimelineAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add video clips",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                // Muted + Add audio lane directly beneath video track
                Row(
                    modifier = Modifier
                        .width(maxOf(trackRowWidthDp, 180.dp))
                        .height(AUDIO_LANE_HEIGHT)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TimelineSurface.copy(alpha = 0.55f))
                        .border(1.dp, TimelineBorder.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onAddAudioClick)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = TimelineTextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "+ Add audio",
                        color = TimelineTextMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // Fixed center white playhead (2dp wide) spanning ruler and tracks
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxHeight()
                .zIndex(10f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 8.dp, height = 4.dp)
                    .background(Color.White, RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp)),
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .background(Color.White),
            )
        }
    }
}

@Composable
private fun TimelineRuler(
    totalDurationUs: Long,
    pxPerSec: Float,
    minLabelSpacingPx: Float,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(
            color = TimelineRulerLabel,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }

    Canvas(modifier = modifier) {
        val majorStepUs = TimelineGeometry.computeRulerStepUs(
            pxPerSec = pxPerSec,
            minLabelSpacingPx = minLabelSpacingPx,
        )
        val minorStepUs = majorStepUs / 2L
        val maxUs = totalDurationUs + majorStepUs
        val baselineY = size.height

        var tickUs = 0L
        while (tickUs <= maxUs) {
            val x = TimelineGeometry.timeUsToPx(tickUs, pxPerSec)
            if (x > size.width + 40f) break

            val isMajor = tickUs % majorStepUs == 0L
            val tickHeight = if (isMajor) 10.dp.toPx() else 5.dp.toPx()
            drawLine(
                color = TimelineRulerTick,
                start = Offset(x, baselineY - tickHeight),
                end = Offset(x, baselineY),
                strokeWidth = if (isMajor) 1.5f else 1f,
            )

            if (isMajor) {
                val labelText = formatRulerTimeUs(tickUs)
                val measured = textMeasurer.measure(labelText, labelStyle)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        x = (x + 3.dp.toPx()).coerceAtLeast(0f),
                        y = (baselineY - tickHeight - measured.size.height + 2.dp.toPx()).coerceAtLeast(0f),
                    ),
                )
            }
            tickUs += minorStepUs
        }
    }
}

@Composable
private fun FilmstripClipItem(
    clip: VideoClip,
    originalClip: VideoClip,
    isSelected: Boolean,
    pxPerSec: Float,
    thumbnailExtractor: ThumbnailExtractor,
    clipWidthDp: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onTrimDragStart: () -> Unit,
    onTrimDrag: (TrimEdge, TrimPreview) -> Unit,
    onTrimDragEnd: () -> Unit,
    onTrimDragCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileCount = max(1, ceil(clipWidthDp / TILE_WIDTH_DP).toInt())
    val clipShape = RoundedCornerShape(8.dp)

    Box(modifier = modifier) {
        // Filmstrip tiles + duration badge
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(clipShape)
                .background(TimelineTilePlaceholder)
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) TimelineAccent else TimelineBorder,
                    shape = clipShape,
                )
                .clickable(onClick = onClick),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                for (index in 0 until tileCount) {
                    val fraction = if (tileCount == 1) 0f else index.toFloat() / tileCount.toFloat()
                    val sourceTimeUs = clip.trimStartUs + (clip.trimmedDurationUs * fraction).toLong()
                    FilmstripTile(
                        sourceUri = clip.sourceUri,
                        timestampUs = sourceTimeUs,
                        thumbnailExtractor = thumbnailExtractor,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }

            // Bottom-left compact duration badge (inset past left trim handle when selected)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(
                        start = if (isSelected) 20.dp else 6.dp,
                        bottom = 4.dp,
                        end = 4.dp,
                        top = 4.dp,
                    )
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = formatClipSeconds(clip.trimmedDurationUs),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                )
            }

            // Tiny sparkle badge in top-right when clip has shader effects applied
            if (clip.effects.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            end = if (isSelected) 20.dp else 4.dp,
                            top = 4.dp,
                        )
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Effects applied",
                        tint = TimelineAccent,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
        }

        // Left & right drag-to-trim handles (visible when selected)
        if (isSelected) {
            TrimHandle(
                edge = TrimEdge.LEFT,
                originalClip = originalClip,
                pxPerSec = pxPerSec,
                onDragStart = onTrimDragStart,
                onDrag = onTrimDrag,
                onDragEnd = onTrimDragEnd,
                onDragCancel = onTrimDragCancel,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset((-TRIM_HANDLE_VISUAL_WIDTH.roundToPx() / 2), 0) },
            )
            TrimHandle(
                edge = TrimEdge.RIGHT,
                originalClip = originalClip,
                pxPerSec = pxPerSec,
                onDragStart = onTrimDragStart,
                onDrag = onTrimDrag,
                onDragEnd = onTrimDragEnd,
                onDragCancel = onTrimDragCancel,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset { IntOffset((TRIM_HANDLE_VISUAL_WIDTH.roundToPx() / 2), 0) },
            )
        }
    }
}

@Composable
private fun TrimHandle(
    edge: TrimEdge,
    originalClip: VideoClip,
    pxPerSec: Float,
    onDragStart: () -> Unit,
    onDrag: (TrimEdge, TrimPreview) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestClip by rememberUpdatedState(originalClip)
    val latestPxPerSec by rememberUpdatedState(pxPerSec)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDrag by rememberUpdatedState(onDrag)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    val shape = if (edge == TrimEdge.LEFT) {
        RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
    } else {
        RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    }

    Box(
        modifier = modifier
            .width(TRIM_HANDLE_TOUCH_WIDTH)
            .fillMaxHeight()
            .pointerInput(originalClip.id, edge) {
                var startClipSnapshot: VideoClip = latestClip
                var accumulatedPx = 0f

                detectHorizontalDragGestures(
                    onDragStart = {
                        startClipSnapshot = latestClip
                        accumulatedPx = 0f
                        latestOnDragStart()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumulatedPx += dragAmount
                        val deltaUs = signedPxToDeltaUs(accumulatedPx, latestPxPerSec)
                        val preview = TimelineGeometry.computeTrimPreview(
                            clip = startClipSnapshot,
                            edge = edge,
                            deltaUs = deltaUs,
                        )
                        latestOnDrag(edge, preview)
                    },
                    onDragEnd = { latestOnDragEnd() },
                    onDragCancel = { latestOnDragCancel() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(TRIM_HANDLE_VISUAL_WIDTH)
                .fillMaxHeight()
                .background(TimelineHandleColor, shape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .background(TimelineHandleGrip, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun FilmstripTile(
    sourceUri: String,
    timestampUs: Long,
    thumbnailExtractor: ThumbnailExtractor,
    modifier: Modifier = Modifier,
) {
    val bucketUs = ThumbnailExtractor.quantizeTimestampUs(timestampUs)
    var bitmap by remember(sourceUri, bucketUs) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(sourceUri, bucketUs) {
        bitmap = thumbnailExtractor.getThumbnail(
            sourceUri = sourceUri,
            timestampUs = bucketUs,
            targetHeightPx = THUMBNAIL_TARGET_HEIGHT_PX,
        )
    }

    Box(modifier = modifier.background(TimelineTilePlaceholder)) {
        val loaded = bitmap
        if (loaded != null && !loaded.isRecycled) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun signedPxToDeltaUs(deltaPx: Float, pxPerSec: Float): Long {
    val safePxPerSec = pxPerSec.coerceAtLeast(1f)
    return ((deltaPx / safePxPerSec) * 1_000_000f).toLong()
}

private fun formatRulerTimeUs(timeUs: Long): String {
    val totalSeconds = (timeUs / 1_000_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private fun formatClipSeconds(durationUs: Long): String {
    val seconds = (durationUs / 1_000_000f).coerceAtLeast(0f)
    return String.format(Locale.US, "%.1fs", seconds)
}
