package com.yourorg.appname.feature.editor

import com.yourorg.appname.core.model.CutStyle
import com.yourorg.appname.core.model.*
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.yourorg.appname.core.engine.ThumbnailExtractor
import com.yourorg.appname.core.model.AudioClip
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.Project
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.VideoClip
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private val TimelineBg = Color(0xFF111113)
private val TimelineSurface = Color(0xFF242426)
private val TimelineTilePlaceholder = Color(0xFF1D1D24)
private val TimelineBorder = Color(0xFF373739)
private val TimelineAccent = Color(0xFF00D1FF)
private val TimelineTextMuted = Color(0xFFB7B7BB)
private val TimelineRulerTick = Color(0xFF68686D)
private val TimelineRulerLabel = Color(0xFFBABABE)
private val TimelineHandleColor = Color.White
private val TimelineHandleGrip = Color(0xFF18181D)
private val OverlayPillBg = Color(0xFF392F65)
private val OverlayPillBorder = Color(0xFFA994FF)
private val TextPillBg = Color(0xFF593718)
private val TextPillBorder = Color(0xFFFFB35D)
private val LyricPillBg = Color(0xFF103E54)
private val LyricPillBorder = Color(0xFF54CCFF)
private val AudioPillBg = Color(0xFF103C36)
private val AudioPillBorder = Color(0xFF49DCB2)
private val BeatDotYellow = Color(0xFFFFD43B)
private val BeatDotHalo = Color(0xCC0A0A0C)

private val RailToggleBg = Color(0xE614141A)

private val RULER_HEIGHT = 24.dp
private val VIDEO_TRACK_HEIGHT = 52.dp
private val LAYER_LANE_HEIGHT = 32.dp
private val LYRIC_LANE_HEIGHT = 26.dp
private val TRIM_HANDLE_VISUAL_WIDTH = 16.dp
private val LAYER_HANDLE_VISUAL_WIDTH = 12.dp
private val TRIM_HANDLE_TOUCH_WIDTH = 36.dp
private val TILE_WIDTH_DP = 44.dp
private val THUMBNAIL_TARGET_HEIGHT_PX = 120
private const val SCRUB_SEEK_THROTTLE_MS = 50L

private data class ActiveTrimState(
    val clipId: String,
    val edge: TrimEdge,
    val previewStartUs: Long,
    val previewEndUs: Long,
)

private enum class LayerKind { AUDIO, OVERLAY, TEXT }
private enum class LayerDragMode { MOVE, TRIM_LEFT, TRIM_RIGHT }

private data class ActiveLayerDragState(
    val kind: LayerKind,
    val id: String,
    val mode: LayerDragMode,
    val previewTimelineStartUs: Long,
    val previewTrimStartUs: Long,
    val previewTrimEndUs: Long,
)

private data class VideoMove(val from: Int, val to: Int, val dx: Float)

@Composable
fun FilmstripTimeline(
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
    clips: List<VideoClip>,
    audioClips: List<AudioClip> = emptyList(),
    imageOverlays: List<ImageOverlay> = emptyList(),
    textOverlays: List<TextOverlay> = emptyList(),
    lyricCues: List<LyricCue> = emptyList(),
    selection: TimelineSelection = TimelineSelection.None,
    playbackPosition: androidx.compose.runtime.State<Long>,
    totalDurationUs: Long,
    isPlaying: Boolean,
    isImporting: Boolean,
    isSnapEnabled: Boolean = true,
    isTrackLinkEnabled: Boolean = false,
    isVideoMuted: Boolean = false,
    thumbnailExtractor: ThumbnailExtractor,
    onToggleSnap: () -> Unit = {},
    onToggleTrackLink: () -> Unit = {},
    onToggleMuteVideo: () -> Unit = {},
    onPausePlayback: () -> Unit,
    onSeekToUs: (Long) -> Unit,
    onPreviewScrub: (Long) -> Unit,
    onEndScrubbing: () -> Unit,
    onSettleScrub: (Long) -> Unit,
    onScrubPositionChanged: (Long?) -> Unit,
    onSelectClip: (String?) -> Unit,
    onSelectAudioClip: (String?) -> Unit = {},
    onSelectImageOverlay: (String?) -> Unit = {},
    onSelectTextOverlay: (String?) -> Unit = {},
    onLyricCueClick: (LyricCue) -> Unit = {},
    onClearSelection: () -> Unit = { onSelectClip(null) },
    onTrimClip: (clipId: String, newTrimStartUs: Long, newTrimEndUs: Long) -> Unit,
    onMoveAudioClip: (clipId: String, newTimelineStartUs: Long) -> Unit = { _, _ -> },
    onCut: (CutDraft) -> Unit,
    onReorderVideo: (String, Int) -> Unit,
    onAudioFades: (String, Long, Long) -> Unit,
    onTrimAudioClip: (clipId: String, newTrimStartUs: Long, newTrimEndUs: Long) -> Unit = { _, _, _ -> },
    onMoveImageOverlay: (overlayId: String, newStartUs: Long) -> Unit = { _, _ -> },
    onTrimImageOverlay: (overlayId: String, newStartUs: Long, newEndUs: Long) -> Unit = { _, _, _ -> },
    onMoveTextOverlay: (overlayId: String, newStartUs: Long) -> Unit = { _, _ -> },
    onTrimTextOverlay: (overlayId: String, newStartUs: Long, newEndUs: Long) -> Unit = { _, _, _ -> },
    onAddClipClick: () -> Unit,
    onAddAudioClick: () -> Unit,
    onOpenStudio: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val selectedClipId = (selection as? TimelineSelection.VideoClipSelection)?.clipId
    val selectedAudioClipId = (selection as? TimelineSelection.AudioClipSelection)?.clipId
    val selectedImageOverlayId = (selection as? TimelineSelection.ImageOverlaySelection)?.overlayId
    val selectedTextOverlayId = (selection as? TimelineSelection.TextOverlaySelection)?.overlayId

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val densityValue = density.density
    val minPxPerSec = remember(densityValue) { TimelineGeometry.minPxPerSec(densityValue) }
    val maxPxPerSec = remember(densityValue) { TimelineGeometry.maxPxPerSec(densityValue) }
    val minLabelSpacingPx = remember(density) {
        with(density) { TimelineGeometry.DEFAULT_MIN_LABEL_SPACING_DP.dp.toPx() }
    }

    val verticalScrollState = rememberScrollState()

    var pxPerSec by remember(densityValue) {
        mutableFloatStateOf(TimelineGeometry.defaultPxPerSec(densityValue))
    }
    var isPinching by remember { mutableStateOf(false) }
    var pendingZoomAnchorUs by remember { mutableStateOf<Long?>(null) }
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var wasScrollingByUser by remember { mutableStateOf(false) }
    var lastSeekDispatchMs by remember { mutableLongStateOf(0L) }
    var activeTrim by remember { mutableStateOf<ActiveTrimState?>(null) }
    var activeLayerDrag by remember { mutableStateOf<ActiveLayerDragState?>(null) }
    var activeSnapAnchor by remember { mutableStateOf<SnapAnchor?>(null) }

    val snappedBeatUs = activeSnapAnchor?.takeIf { it.kind == SnapAnchorKind.BEAT_MARKER }?.timestampUs

    val dragController = remember { TimelineDrag() }
    var moving by remember { mutableStateOf<VideoMove?>(null) }
    var fading by remember { mutableStateOf<FadePreview?>(null) }
    val isInteractingWithItem = dragController.active || activeTrim != null || activeLayerDrag != null
    // One pulse per gesture, independent of frame rate and the existing snap feedback.
    LaunchedEffect(isInteractingWithItem) {
        if (isInteractingWithItem) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestIsSnapEnabled by rememberUpdatedState(isSnapEnabled)
    val latestTotalDurationUs by rememberUpdatedState(totalDurationUs)
    val latestCurrentPositionUs by playbackPosition
    val latestPxPerSec by rememberUpdatedState(pxPerSec)
    val latestOnPause by rememberUpdatedState(onPausePlayback)
    val latestOnSeek by rememberUpdatedState(onSeekToUs)
    val latestOnPreview by rememberUpdatedState(onPreviewScrub)
    val latestOnSettle by rememberUpdatedState(onSettleScrub)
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
    val timelineBoundUs = remember(effectiveTotalDurationUs) {
        TimelineGeometry.computeTimelineBoundUs(effectiveTotalDurationUs)
    }
    val snapProjectSnapshot = remember(clips, audioClips, imageOverlays, textOverlays, lyricCues) {
        Project(
            id = "snap",
            name = "snap",
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
            videoClips = clips,
            audioClips = audioClips,
            imageOverlays = imageOverlays,
            textOverlays = textOverlays,
            lyricCues = lyricCues,
        )
    }
    val dragTargets by rememberUpdatedState(remember(snapProjectSnapshot) {
        TimelineSnapEngine.DragTargets(snapProjectSnapshot)
    })
    val snapThresholdUs = remember(pxPerSec, densityValue) {
        TimelineSnapEngine.computeZoomAwareSnapThresholdUs(pxPerSec, densityValue)
    }
    val latestSnapThresholdUs by rememberUpdatedState(snapThresholdUs)
    val scrubAnchors by rememberUpdatedState(remember(snapProjectSnapshot) {
        TimelineSnapEngine.collectSnapAnchors(
            project = snapProjectSnapshot, playheadUs = 0L, excludePlayhead = true, excludeLayerId = null,
        )
    })

    fun applySnapResult(result: SnapResult): Long {
        val nextAnchor = result.anchor
        if (nextAnchor != null && nextAnchor.timestampUs != activeSnapAnchor?.timestampUs) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        activeSnapAnchor = nextAnchor
        return result.snappedUs
    }

    fun snapSingleEdge(
        rawUs: Long,
        excludePlayhead: Boolean = false,
        excludeLayerId: String? = null,
    ): Long {
        if (!latestIsSnapEnabled) {
            activeSnapAnchor = null
            return rawUs
        }
        val anchors = if (excludePlayhead && excludeLayerId == null) scrubAnchors else
            dragTargets.get(excludeLayerId, if (excludePlayhead) null else latestCurrentPositionUs)
        return applySnapResult(TimelineSnapEngine.snapSingleEdge(
            rawUs, anchors, latestSnapThresholdUs,
            held = if (excludePlayhead) null else activeSnapAnchor,
        ))
    }

    fun snapSpanMove(
        rawStartUs: Long,
        durationUs: Long,
        excludeLayerId: String,
    ): Long {
        if (!latestIsSnapEnabled) {
            activeSnapAnchor = null
            return rawStartUs.coerceAtLeast(0L)
        }
        val anchors = dragTargets.get(excludeLayerId, latestCurrentPositionUs)
        return applySnapResult(
            TimelineSnapEngine.snapSpanMove(rawStartUs, durationUs, anchors, latestSnapThresholdUs, activeSnapAnchor),
        )
    }

    // Group audio clips by laneIndex for multi-lane rendering
    val audioLanes = remember(audioClips) {
        if (audioClips.isEmpty()) {
            emptyList()
        } else {
            audioClips.groupBy { it.laneIndex.coerceAtLeast(0) }
                .toSortedMap()
                .values
                .toList()
        }
    }
    val sortedImageOverlays = remember(imageOverlays) {
        imageOverlays.sortedWith(compareByDescending<ImageOverlay> { it.zIndex }.thenBy { it.id })
    }
    val sortedTextOverlays = remember(textOverlays) {
        textOverlays.sortedWith(compareByDescending<TextOverlay> { it.zIndex }.thenBy { it.id })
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

    // Keep paused keyframe jumps and playback aligned with the fixed playhead.
    LaunchedEffect(playbackPosition, pxPerSec, isInteractingWithItem, isPinching, scrollState.maxValue) {
        if (isInteractingWithItem || isPinching) return@LaunchedEffect
        snapshotFlow { playbackPosition.value }.collect { position ->
            if (wasScrollingByUser || scrollState.isScrollInProgress) return@collect
            val targetPx = TimelineGeometry.timeUsToPx(position, pxPerSec).roundToInt()
            if (targetPx != scrollState.value) {
                isProgrammaticScroll = true
                try {
                    scrollState.scrollTo(targetPx)
                } finally {
                    isProgrammaticScroll = false
                }
            }
        }
    }

    val latestEndScrubbing by rememberUpdatedState(onEndScrubbing)
    androidx.compose.runtime.DisposableEffect(scrollState) {
        onDispose {
            latestEndScrubbing()
            if (wasScrollingByUser) latestOnScrubPosition(null)
        }
    }

    // Follow drag and fling in one collector without recomposing the lanes for every pixel.
    LaunchedEffect(scrollState, densityValue, isInteractingWithItem, isPinching, pendingZoomAnchorUs) {
        if (isInteractingWithItem || isPinching || pendingZoomAnchorUs != null) {
            if (wasScrollingByUser) {
                latestEndScrubbing()
                wasScrollingByUser = false
                latestOnScrubPosition(null)
                activeSnapAnchor = null
            }
            return@LaunchedEffect
        }
        var previousPx = scrollState.value
        var previousMs = 0L
        var lastPreviewUs: Long? = null
        var idlePreview: Job? = null
        snapshotFlow {
            if (scrollState.isScrollInProgress && !isProgrammaticScroll) scrollState.value else null
        }.collect { pixel ->
            if (pixel == null && !wasScrollingByUser) return@collect
            idlePreview?.cancel()
            val duration = latestTotalDurationUs.coerceAtLeast(0L)
            val rawUs = TimelineGeometry.pxToTimeUs((pixel ?: scrollState.value).toFloat(), latestPxPerSec)
                .coerceIn(0L, duration)
            if (pixel == null) {
                wasScrollingByUser = false
                // Always resolve the final frame, even if the last preview was throttled.
                val finalUs = snapSingleEdge(rawUs, excludePlayhead = true).coerceIn(0L, duration)
                latestOnSettle(finalUs)
                latestOnScrubPosition(null)
                activeSnapAnchor = null
                lastPreviewUs = null
                return@collect
            }

            val now = android.os.SystemClock.uptimeMillis()
            val speed = if (!wasScrollingByUser) {
                wasScrollingByUser = true
                if (latestIsPlaying) latestOnPause()
                0f
            } else {
                kotlin.math.abs(pixel - previousPx) * 1000f / densityValue / (now - previousMs).coerceAtLeast(1L)
            }
            previousPx = pixel
            previousMs = now
            val precise = speed <= TimelineSnapEngine.MAX_SCRUB_SNAP_VELOCITY_DP_PER_SEC
            val scrubUs = if (precise) {
                snapSingleEdge(rawUs, excludePlayhead = true).coerceIn(0L, duration)
            } else {
                activeSnapAnchor = null
                rawUs
            }
            latestOnScrubPosition(scrubUs)
            if (TimelineGeometry.shouldPreviewScrub(lastPreviewUs, scrubUs, now - lastSeekDispatchMs, precise)) {
                lastSeekDispatchMs = now
                lastPreviewUs = scrubUs
                latestOnPreview(scrubUs)
            }
            // A stationary finger keeps the scroll gesture open. Flush the last skipped sample.
            idlePreview = launch {
                delay(150)
                latestOnSettle(scrubUs)
                lastPreviewUs = scrubUs
            }
        }
    }

    // Keep scroll offset valid when total duration shrinks (e.g. after delete/trim)
    LaunchedEffect(effectiveTotalDurationUs, pxPerSec) {
        if (isInteractingWithItem || scrollState.isScrollInProgress) return@LaunchedEffect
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
            .height(210.dp)
            .background(TimelineBg)
            // Intercept 2-finger pinch in Initial pass before horizontalScroll, clip drags, or trim handles consume touches
            .pointerInput(minPxPerSec, maxPxPerSec) {
                awaitEachGesture {
                    try {
                        do {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount == 1) {
                                dragController.x = event.changes.first { it.pressed }.position.x
                                if (!isPinching) dragController.blocked = false
                            }
                            if (pressedCount >= 2) {
                                if (!isPinching) {
                                    isPinching = true
                                    dragController.blocked = true
                                    moving = null
                                    fading = null
                                    // Abort any active 1-finger trim/move immediately without committing
                                    if (activeTrim != null || activeLayerDrag != null) {
                                        activeTrim = null
                                        activeLayerDrag = null
                                        activeSnapAnchor = null
                                        latestOnScrubPosition(null)
                                    }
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
        val viewportPx = with(density) { viewportWidthDp.roundToPx() }
        val window by remember(scrollState, viewportPx) {
            derivedStateOf { TimelineGeometry.renderWindow(scrollState.value, viewportPx) }
        }
        val contentDurationWidthPx = max(
            TimelineGeometry.timeUsToPx(timelineBoundUs, pxPerSec),
            1f,
        )
        val contentDurationWidthDp = with(density) { contentDurationWidthPx.toDp() }
        val trackRowWidthDp = contentDurationWidthDp + 64.dp

        androidx.compose.runtime.SideEffect {
            dragController.settleViewport = {
                val time = TimelineGeometry.pxToTimeUs(scrollState.value.toFloat(), latestPxPerSec)
                latestOnSeek(time.coerceIn(0L, latestTotalDurationUs))
            }
        }
        LaunchedEffect(dragController.active, viewportPx, totalDurationUs, pxPerSec) {
            if (dragController.active) {
                dragController.follow(scrollState, viewportPx, densityValue,
                    TimelineGeometry.timeUsToPx(totalDurationUs, pxPerSec).roundToInt())
            }
        }
        CompositionLocalProvider(LocalTimelineDrag provides dragController) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(
                    state = scrollState,
                    enabled = !isInteractingWithItem && !isPinching,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClearSelection,
                ),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = halfViewportDp)
                    .fillMaxHeight(),
            ) {
                Spacer(modifier = Modifier.height(2.dp))

                // Top time ruler (24dp) — stays pinned above vertically scrolling layer lanes
                TimelineRuler(
                    window = window,
                    totalDurationUs = if (timelineBoundUs > 0L) timelineBoundUs else 4_000_000L,
                    pxPerSec = pxPerSec,
                    minLabelSpacingPx = minLabelSpacingPx,
                    modifier = Modifier
                        .width(maxOf(trackRowWidthDp, halfViewportDp))
                        .height(RULER_HEIGHT),
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Vertically scrollable lanes area so stacked overlays/audio never clip
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(
                            state = verticalScrollState,
                            enabled = !isInteractingWithItem && !isPinching,
                        )
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                            clipLayouts.forEachIndexed { index, layout ->
                                val lift = moving?.takeIf { it.from == index }
                                val reorder = if (clips.size < 2) Modifier else Modifier.timelineDrag(
                                    key = layout.clip.id, longPress = true,
                                    start = {
                                        if (latestIsPlaying) latestOnPause()
                                        moving = VideoMove(index, index, 0f)
                                    },
                                    change = { dx ->
                                        val target = reorderTarget(clipLayouts, index, dx)
                                        if (target != moving?.to) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        moving = VideoMove(index, target, dx)
                                    },
                                    end = {
                                        val drop = moving
                                        moving = null
                                        if (drop != null && drop.to != index) onReorderVideo(layout.clip.id, drop.to)
                                    },
                                    cancel = { moving = null },
                                )
                                val isSelected = layout.clip.id == selectedClipId
                                val originalClip = clips[index]
                                val shift = moving?.let {
                                    reorderShift(index, it.from, it.to, clipLayouts[it.from].widthPx)
                                } ?: 0f
                                val displayLeft = layout.leftPx + (lift?.dx ?: shift)
                                val widthDp = with(density) { layout.widthPx.coerceAtLeast(24f).toDp() }

                                FilmstripClipItem(
                                    window = window,
                                    leftPx = displayLeft,
                                    playhead = if (isSelected && layout.clip.keys.isNotEmpty()) latestCurrentPositionUs - layout.startUs else 0L,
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
                                        if (isPinching) return@FilmstripClipItem
                                        val rawCutUs = if (edge == TrimEdge.LEFT) {
                                            layout.startUs + (preview.trimStartUs - originalClip.trimStartUs)
                                        } else {
                                            layout.startUs + (preview.trimEndUs - preview.trimStartUs)
                                        }
                                        val snappedCut = snapSingleEdge(
                                            rawUs = rawCutUs,
                                            excludeLayerId = originalClip.id,
                                            excludePlayhead = true,
                                        )
                                        val adjustedPreview = if (snappedCut != rawCutUs) {
                                            val snapDeltaUs = snappedCut - rawCutUs
                                            TimelineGeometry.computeTrimPreview(
                                                clip = originalClip,
                                                edge = edge,
                                                deltaUs = if (edge == TrimEdge.LEFT) {
                                                    (preview.trimStartUs - originalClip.trimStartUs) + snapDeltaUs
                                                } else {
                                                    (preview.trimEndUs - originalClip.trimEndUs) + snapDeltaUs
                                                },
                                            )
                                        } else {
                                            preview
                                        }
                                        activeTrim = ActiveTrimState(
                                            clipId = originalClip.id,
                                            edge = edge,
                                            previewStartUs = adjustedPreview.trimStartUs,
                                            previewEndUs = adjustedPreview.trimEndUs,
                                        )
                                        val cutOffsetUs = if (edge == TrimEdge.LEFT) {
                                            layout.startUs
                                        } else {
                                            layout.startUs + (adjustedPreview.trimEndUs - adjustedPreview.trimStartUs)
                                        }
                                        latestOnScrubPosition(cutOffsetUs)
                                        val now = android.os.SystemClock.uptimeMillis()
                                        if (now - lastSeekDispatchMs >= SCRUB_SEEK_THROTTLE_MS) {
                                            lastSeekDispatchMs = now
                                            latestOnSeek(cutOffsetUs)
                                        }
                                    },
                                    onTrimDragEnd = {
                                        val committed = activeTrim
                                        activeTrim = null
                                        activeSnapAnchor = null
                                        latestOnScrubPosition(null)
                                        if (!isPinching && committed != null) {
                                            onTrimClip(
                                                committed.clipId,
                                                committed.previewStartUs,
                                                committed.previewEndUs,
                                            )
                                        }
                                    },
                                    onTrimDragCancel = {
                                        activeTrim = null
                                        activeSnapAnchor = null
                                        latestOnScrubPosition(null)
                                    },
                                    modifier = Modifier
                                        .offset { IntOffset(displayLeft.roundToInt(), 0) }
                                        .then(reorder)
                                        .width(widthDp)
                                        .height(VIDEO_TRACK_HEIGHT)
                                        .zIndex(if (lift != null) 4f else if (isSelected) 2f else 0f)
                                        .then(if (lift != null) Modifier.border(2.dp, TimelineAccent) else Modifier),
                                )
                            }
                            if (moving == null && activeTrim == null) {
                                for (index in 0 until clipLayouts.lastIndex) {
                                    val left = clipLayouts[index]
                                    val right = clipLayouts[index + 1]
                                    val x = right.leftPx
                                    if (x.toInt() !in window || selectedClipId == left.clip.id ||
                                        selectedClipId == right.clip.id) continue
                                    val node = left.clip.outTransition
                                    val limit = minOf(2_000_000L, left.clip.trimmedDurationUs, right.clip.trimmedDurationUs)
                                    if (limit <= 0L) continue
                                    val style = CutStyle.parse(node?.transitionId)
                                    val button = with(density) { minOf(30.dp, minOf(left.widthPx, right.widthPx).toDp()) }
                                    Box(
                                        Modifier.align(Alignment.CenterStart)
                                            .offset(x = with(density) { x.toDp() } - button / 2)
                                            .size(button).zIndex(3f)
                                            .clickable(role = androidx.compose.ui.semantics.Role.Button,
                                                onClickLabel = "Transition at cut ${index + 1}") {
                                                latestOnPause()
                                                onCut(CutDraft(left.clip.id, right.startUs, limit, style,
                                                    (node?.durationUs ?: 500_000L).coerceIn(minOf(100_000L, limit), limit)))
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(Modifier.size(21.dp).background(
                                            if (style == null) Color.White else TimelineAccent, RoundedCornerShape(4.dp)),
                                            contentAlignment = Alignment.Center) {
                                            Text(if (style == null) "▷◁" else "◆", color = Color.Black,
                                                fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            moving?.let { move ->
                                val target = clipLayouts.getOrNull(move.to) ?: return@let
                                val x = target.leftPx + if (move.to > move.from) target.widthPx - clipLayouts[move.from].widthPx else 0f
                                Box(Modifier.offset { IntOffset(x.roundToInt(), 0) }.width(3.dp)
                                    .fillMaxHeight().background(TimelineAccent).zIndex(5f))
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

                    // Image Overlay lanes (32dp each)
                    sortedImageOverlays.forEach { overlay ->
                        val drag = activeLayerDrag?.takeIf {
                            it.kind == LayerKind.OVERLAY && it.id == overlay.id
                        }
                        val displayStartUs = drag?.previewTrimStartUs ?: overlay.startUs
                        val displayEndUs = drag?.previewTrimEndUs ?: overlay.endUs
                        val clampedSpan = if (timelineBoundUs > 0L) {
                            TimelineGeometry.clampSpanToTimeline(displayStartUs, displayEndUs, timelineBoundUs)
                        } else {
                            displayStartUs to displayEndUs
                        } ?: return@forEach
                        val leftDp = with(density) { TimelineGeometry.timeUsToPx(clampedSpan.first, pxPerSec).toDp() }
                        val widthDp = with(density) {
                            TimelineGeometry.timeUsToPx((clampedSpan.second - clampedSpan.first).coerceAtLeast(0L), pxPerSec)
                                .coerceAtLeast(28f).toDp()
                        }
                        val isSelected = overlay.id == selectedImageOverlayId

                        Box(
                            modifier = Modifier
                                .width(maxOf(trackRowWidthDp, 180.dp))
                                .height(LAYER_LANE_HEIGHT),
                        ) {
                            DraggableLayerPill(
                                id = overlay.id,
                                motion = overlay.motion(),
                                playhead = if (isSelected && overlay.keys.isNotEmpty()) latestCurrentPositionUs else null,
                                label = overlay.displayName,
                                durationUs = (displayEndUs - displayStartUs).coerceAtLeast(0L),
                                icon = if (overlay.video != null) Icons.Rounded.Videocam else Icons.Rounded.Image,
                                bgColor = OverlayPillBg,
                                borderColor = if (isSelected) Color.White else OverlayPillBorder,
                                isSelected = isSelected,
                                pxPerSec = pxPerSec,
                                onClick = {
                                    onSelectImageOverlay(if (isSelected) null else overlay.id)
                                },
                                onBodyDragStart = {
                                    if (latestIsPlaying) latestOnPause()
                                    if (!isSelected) onSelectImageOverlay(overlay.id)
                                },
                                onBodyDrag = { deltaUs ->
                                    if (isPinching) return@DraggableLayerPill
                                    val dur = overlay.durationUs
                                    val rawStart = (overlay.startUs + deltaUs).coerceAtLeast(0L)
                                    val snapped = snapSpanMove(rawStart, dur, excludeLayerId = overlay.id)
                                    val nextStart = if (overlay.video == null) snapped else
                                        snapped.coerceIn(0L, (totalDurationUs - dur).coerceAtLeast(0L))
                                    activeLayerDrag = ActiveLayerDragState(
                                        kind = LayerKind.OVERLAY,
                                        id = overlay.id,
                                        mode = LayerDragMode.MOVE,
                                        previewTimelineStartUs = nextStart,
                                        previewTrimStartUs = nextStart,
                                        previewTrimEndUs = nextStart + dur,
                                    )
                                },
                                onBodyDragEnd = {
                                    val committed = activeLayerDrag
                                    activeLayerDrag = null
                                    activeSnapAnchor = null
                                    if (committed != null) {
                                        onMoveImageOverlay(committed.id, committed.previewTrimStartUs)
                                    }
                                },
                                onTrimDrag = { edge, deltaUs ->
                                    if (isPinching) return@DraggableLayerPill
                                    val minDur = minOf(TimelineOperations.MIN_CLIP_DURATION_US, overlay.durationUs)
                                    val nextStart: Long
                                    val nextEnd: Long
                                    if (edge == TrimEdge.LEFT) {
                                        nextEnd = overlay.endUs
                                        val rawStart = (overlay.startUs + deltaUs).coerceIn(0L, nextEnd - minDur)
                                        nextStart = snapSingleEdge(rawStart, excludeLayerId = overlay.id)
                                            .coerceIn(0L, nextEnd - minDur)
                                    } else {
                                        nextStart = overlay.startUs
                                        val rawEnd = (overlay.endUs + deltaUs).coerceAtLeast(nextStart + minDur)
                                        nextEnd = snapSingleEdge(rawEnd, excludeLayerId = overlay.id)
                                            .coerceAtLeast(nextStart + minDur)
                                    }
                                    val bounded = if (overlay.video != null) {
                                        TimelineOperations.trimVideoLayer(overlay, nextStart, nextEnd, totalDurationUs)
                                    } else null
                                    activeLayerDrag = ActiveLayerDragState(
                                        kind = LayerKind.OVERLAY,
                                        id = overlay.id,
                                        mode = if (edge == TrimEdge.LEFT) LayerDragMode.TRIM_LEFT else LayerDragMode.TRIM_RIGHT,
                                        previewTimelineStartUs = bounded?.startUs ?: nextStart,
                                        previewTrimStartUs = bounded?.startUs ?: nextStart,
                                        previewTrimEndUs = bounded?.endUs ?: nextEnd,
                                    )
                                },
                                onTrimDragEnd = {
                                    val committed = activeLayerDrag
                                    activeLayerDrag = null
                                    activeSnapAnchor = null
                                    if (committed != null) {
                                        onTrimImageOverlay(
                                            committed.id,
                                            committed.previewTrimStartUs,
                                            committed.previewTrimEndUs,
                                        )
                                    }
                                },
                                onDragCancel = {
                                    activeLayerDrag = null
                                    activeSnapAnchor = null
                                },
                                modifier = Modifier
                                    .offset(x = leftDp)
                                    .width(widthDp)
                                    .height(LAYER_LANE_HEIGHT),
                            )
                        }
                    }

                    // Text Overlay lanes (32dp each, amber/orange)
                    sortedTextOverlays.forEach { textOverlay ->
                        val drag = activeLayerDrag?.takeIf {
                            it.kind == LayerKind.TEXT && it.id == textOverlay.id
                        }
                        val displayStartUs = drag?.previewTrimStartUs ?: textOverlay.startUs
                        val displayEndUs = drag?.previewTrimEndUs ?: textOverlay.endUs
                        val clampedSpan = if (timelineBoundUs > 0L) {
                            TimelineGeometry.clampSpanToTimeline(displayStartUs, displayEndUs, timelineBoundUs)
                        } else {
                            displayStartUs to displayEndUs
                        } ?: return@forEach
                        val leftDp = with(density) { TimelineGeometry.timeUsToPx(clampedSpan.first, pxPerSec).toDp() }
                        val widthDp = with(density) {
                            TimelineGeometry.timeUsToPx((clampedSpan.second - clampedSpan.first).coerceAtLeast(0L), pxPerSec)
                                .coerceAtLeast(28f).toDp()
                        }
                        val isSelected = textOverlay.id == selectedTextOverlayId

                        Box(
                            modifier = Modifier
                                .width(maxOf(trackRowWidthDp, 180.dp))
                                .height(LAYER_LANE_HEIGHT),
                        ) {
                            DraggableLayerPill(
                                id = textOverlay.id,
                                motion = textOverlay.motion(),
                                playhead = if (isSelected && textOverlay.keys.isNotEmpty()) latestCurrentPositionUs else null,
                                label = textOverlay.text.ifBlank { "Text" },
                                durationUs = (displayEndUs - displayStartUs).coerceAtLeast(0L),
                                icon = Icons.Rounded.TextFields,
                                bgColor = TextPillBg,
                                borderColor = if (isSelected) Color.White else TextPillBorder,
                                isSelected = isSelected,
                                pxPerSec = pxPerSec,
                                onClick = {
                                    onSelectTextOverlay(if (isSelected) null else textOverlay.id)
                                },
                                onBodyDragStart = {
                                    if (latestIsPlaying) latestOnPause()
                                    if (!isSelected) onSelectTextOverlay(textOverlay.id)
                                },
                                onBodyDrag = { deltaUs ->
                                    if (isPinching) return@DraggableLayerPill
                                    val dur = textOverlay.durationUs
                                    val rawStart = (textOverlay.startUs + deltaUs).coerceAtLeast(0L)
                                    val nextStart = snapSpanMove(rawStart, dur, excludeLayerId = textOverlay.id)
                                    activeLayerDrag = ActiveLayerDragState(
                                        kind = LayerKind.TEXT,
                                        id = textOverlay.id,
                                        mode = LayerDragMode.MOVE,
                                        previewTimelineStartUs = nextStart,
                                        previewTrimStartUs = nextStart,
                                        previewTrimEndUs = nextStart + dur,
                                    )
                                },
                                onBodyDragEnd = {
                                    val committed = activeLayerDrag
                                    activeLayerDrag = null
                                    activeSnapAnchor = null
                                    if (committed != null) {
                                        onMoveTextOverlay(committed.id, committed.previewTrimStartUs)
                                    }
                                },
                                onTrimDrag = { edge, deltaUs ->
                                    if (isPinching) return@DraggableLayerPill
                                    val minDur = TimelineOperations.MIN_CLIP_DURATION_US
                                    val nextStart: Long
                                    val nextEnd: Long
                                    if (edge == TrimEdge.LEFT) {
                                        nextEnd = textOverlay.endUs
                                        val rawStart = (textOverlay.startUs + deltaUs).coerceIn(0L, nextEnd - minDur)
                                        nextStart = snapSingleEdge(rawStart, excludeLayerId = textOverlay.id)
                                            .coerceIn(0L, nextEnd - minDur)
                                    } else {
                                        nextStart = textOverlay.startUs
                                        val rawEnd = (textOverlay.endUs + deltaUs).coerceAtLeast(nextStart + minDur)
                                        nextEnd = snapSingleEdge(rawEnd, excludeLayerId = textOverlay.id)
                                            .coerceAtLeast(nextStart + minDur)
                                    }
                                    activeLayerDrag = ActiveLayerDragState(
                                        kind = LayerKind.TEXT,
                                        id = textOverlay.id,
                                        mode = if (edge == TrimEdge.LEFT) LayerDragMode.TRIM_LEFT else LayerDragMode.TRIM_RIGHT,
                                        previewTimelineStartUs = nextStart,
                                        previewTrimStartUs = nextStart,
                                        previewTrimEndUs = nextEnd,
                                    )
                                },
                                onTrimDragEnd = {
                                    val committed = activeLayerDrag
                                    activeLayerDrag = null
                                    activeSnapAnchor = null
                                    if (committed != null) {
                                        onTrimTextOverlay(
                                            committed.id,
                                            committed.previewTrimStartUs,
                                            committed.previewTrimEndUs,
                                        )
                                    }
                                },
                                onDragCancel = {
                                    activeLayerDrag = null
                                    activeSnapAnchor = null
                                },
                                modifier = Modifier
                                    .offset(x = leftDp)
                                    .width(widthDp)
                                    .height(LAYER_LANE_HEIGHT),
                            )
                        }
                    }

                    // Cyan Lyrics lane (28dp, shown when lyricCues is non-empty)
                    if (lyricCues.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .width(maxOf(trackRowWidthDp, 180.dp))
                                .height(LYRIC_LANE_HEIGHT),
                        ) {
                            lyricCues.forEach { cue ->
                                val clampedCue = if (timelineBoundUs > 0L) {
                                    TimelineGeometry.clampSpanToTimeline(cue.startUs, cue.endUs, timelineBoundUs)
                                } else {
                                    cue.startUs.coerceAtLeast(0L) to cue.endUs.coerceAtLeast(0L)
                                } ?: return@forEach
                                val leftDp = with(density) {
                                    TimelineGeometry.timeUsToPx(clampedCue.first, pxPerSec).toDp()
                                }
                                val widthDp = with(density) {
                                    TimelineGeometry.timeUsToPx((clampedCue.second - clampedCue.first).coerceAtLeast(0L), pxPerSec)
                                        .coerceAtLeast(24f).toDp()
                                }
                                Row(
                                    modifier = Modifier
                                        .offset(x = leftDp)
                                        .width(widthDp)
                                        .height(LYRIC_LANE_HEIGHT)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(LyricPillBg)
                                        .border(1.dp, LyricPillBorder.copy(alpha = 0.8f), RoundedCornerShape(5.dp))
                                        .clickable { onLyricCueClick(cue) }
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = cue.text,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Audio lanes (32dp each, grouped by laneIndex)
                    audioLanes.forEach { laneClips ->
                        val laneHeight = if (laneClips.any { it.id == selectedAudioClipId })
                            LAYER_LANE_HEIGHT + 28.dp else LAYER_LANE_HEIGHT
                        Box(
                            modifier = Modifier
                                .width(maxOf(trackRowWidthDp, 180.dp))
                                .height(laneHeight),
                        ) {
                            laneClips.forEach { audioClip ->
                                val drag = activeLayerDrag?.takeIf {
                                    it.kind == LayerKind.AUDIO && it.id == audioClip.id
                                }
                                val displayTimelineStartUs = drag?.previewTimelineStartUs ?: audioClip.timelineStartUs
                                val displayTrimStartUs = drag?.previewTrimStartUs ?: audioClip.trimStartUs
                                val displayTrimEndUs = drag?.previewTrimEndUs ?: audioClip.trimEndUs
                                val displayDurationUs = (displayTrimEndUs - displayTrimStartUs).coerceAtLeast(0L)
                                val clampedAudio = if (timelineBoundUs > 0L) {
                                    TimelineGeometry.clampSpanToTimeline(
                                        displayTimelineStartUs,
                                        displayTimelineStartUs + displayDurationUs,
                                        timelineBoundUs,
                                    )
                                } else {
                                    displayTimelineStartUs to (displayTimelineStartUs + displayDurationUs)
                                } ?: return@forEach
                                val visibleDurationUs = (clampedAudio.second - clampedAudio.first).coerceAtLeast(0L)
                                val leftDp = with(density) {
                                    TimelineGeometry.timeUsToPx(clampedAudio.first, pxPerSec).toDp()
                                }
                                val widthDp = with(density) {
                                    TimelineGeometry.timeUsToPx(visibleDurationUs, pxPerSec)
                                        .coerceAtLeast(28f).toDp()
                                }
                                val isSelected = audioClip.id == selectedAudioClipId

                                Box(
                                    modifier = Modifier
                                        .offset(x = leftDp)
                                        .width(widthDp)
                                        .height(if (isSelected) laneHeight else LAYER_LANE_HEIGHT)
                                        .zIndex(if (isSelected) 2f else 0f),
                                ) {
                                    val sourceStart = displayTrimStartUs + (clampedAudio.first - displayTimelineStartUs)
                                    val wave = audioWaveform(
                                        audioClip.sourceUri, audioClip.sourceDurationUs, sourceStart, visibleDurationUs,
                                        sourceStart + TimelineGeometry.pxToTimeUs((window.first + window.last) / 2f, pxPerSec) - clampedAudio.first,
                                        TimelineGeometry.pxToTimeUs((window.last - window.first) / 2f, pxPerSec) + 500_000L,
                                        audioClip.volume <= .001f,
                                    )
                                    DraggableLayerPill(
                                        waveform = wave,
                                        id = audioClip.id,
                                        label = audioClip.displayName,
                                        durationUs = visibleDurationUs,
                                        icon = Icons.Rounded.MusicNote,
                                        bgColor = AudioPillBg,
                                        borderColor = if (isSelected) Color.White else AudioPillBorder,
                                        isSelected = isSelected,
                                        pxPerSec = pxPerSec,
                                        onClick = {
                                            onSelectAudioClip(if (isSelected) null else audioClip.id)
                                        },
                                        onBodyDragStart = {
                                            if (latestIsPlaying) latestOnPause()
                                            if (!isSelected) onSelectAudioClip(audioClip.id)
                                        },
                                        onBodyDrag = { deltaUs ->
                                            if (isPinching) return@DraggableLayerPill
                                            val rawStart = (audioClip.timelineStartUs + deltaUs).coerceAtLeast(0L)
                                            val effectiveDur = if (timelineBoundUs > 0L) {
                                                minOf(audioClip.trimmedDurationUs, timelineBoundUs)
                                            } else {
                                                audioClip.trimmedDurationUs
                                            }
                                            val nextStart = snapSpanMove(rawStart, effectiveDur, excludeLayerId = audioClip.id)
                                            activeLayerDrag = ActiveLayerDragState(
                                                kind = LayerKind.AUDIO,
                                                id = audioClip.id,
                                                mode = LayerDragMode.MOVE,
                                                previewTimelineStartUs = nextStart,
                                                previewTrimStartUs = audioClip.trimStartUs,
                                                previewTrimEndUs = audioClip.trimEndUs,
                                            )
                                        },
                                        onBodyDragEnd = {
                                            val committed = activeLayerDrag
                                            activeLayerDrag = null
                                            activeSnapAnchor = null
                                            if (committed != null) {
                                                onMoveAudioClip(committed.id, committed.previewTimelineStartUs)
                                            }
                                        },
                                        onTrimDrag = { edge, deltaUs ->
                                            if (isPinching) return@DraggableLayerPill
                                            val left = edge == TrimEdge.LEFT
                                            val trimmed = TimelineGeometry.audioTrimEdgeUs(
                                                audioClip, left, deltaUs, timelineBoundUs,
                                            ) { snapSingleEdge(it, excludeLayerId = audioClip.id) }
                                            val nextTrimStart = if (left) trimmed else audioClip.trimStartUs
                                            val nextTrimEnd = if (left) audioClip.trimEndUs else trimmed
                                            activeLayerDrag = ActiveLayerDragState(
                                                kind = LayerKind.AUDIO,
                                                id = audioClip.id,
                                                mode = if (edge == TrimEdge.LEFT) LayerDragMode.TRIM_LEFT else LayerDragMode.TRIM_RIGHT,
                                                previewTimelineStartUs = audioClip.timelineStartUs + (nextTrimStart - audioClip.trimStartUs),
                                                previewTrimStartUs = nextTrimStart,
                                                previewTrimEndUs = nextTrimEnd,
                                            )
                                        },
                                        onTrimDragEnd = {
                                            val committed = activeLayerDrag
                                            activeLayerDrag = null
                                            activeSnapAnchor = null
                                            if (committed != null) {
                                                onTrimAudioClip(
                                                    committed.id,
                                                    committed.previewTrimStartUs,
                                                    committed.previewTrimEndUs,
                                                )
                                            }
                                        },
                                        onDragCancel = {
                                            activeLayerDrag = null
                                            activeSnapAnchor = null
                                        },
                                        modifier = Modifier.fillMaxWidth().height(LAYER_LANE_HEIGHT),
                                    )

                                    // Yellow CapCut-style beat dots along bottom edge of the audio pill
                                    if (audioClip.beatMarkersUs.isNotEmpty()) {
                                        Canvas(
                                            modifier = Modifier
                                                .fillMaxWidth().height(LAYER_LANE_HEIGHT),
                                        ) {
                                            val dotY = size.height - 4.dp.toPx()
                                            val normalRadius = 2.5.dp.toPx()
                                            val snappedRadius = 4.dp.toPx()
                                            val haloPad = 1.dp.toPx()
                                            for (sourceUs in audioClip.beatMarkersUs) {
                                                if (sourceUs in displayTrimStartUs..displayTrimEndUs) {
                                                    val timelineUs = displayTimelineStartUs + (sourceUs - displayTrimStartUs)
                                                    if (timelineUs in clampedAudio.first..clampedAudio.second) {
                                                        val relPx = TimelineGeometry.timeUsToPx(
                                                            timelineUs - clampedAudio.first,
                                                            pxPerSec,
                                                        )
                                                        if (relPx in 0f..size.width) {
                                                            val isSnapped = snappedBeatUs == timelineUs
                                                            val r = if (isSnapped) snappedRadius else normalRadius
                                                            drawCircle(
                                                                color = BeatDotHalo,
                                                                radius = r + haloPad,
                                                                center = Offset(relPx, dotY),
                                                            )
                                                            drawCircle(
                                                                color = BeatDotYellow,
                                                                radius = r,
                                                                center = Offset(relPx, dotY),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (isSelected) AudioFadeHandles(
                                        clip = audioClip, duration = visibleDurationUs, preview = fading,
                                        pause = { if (latestIsPlaying) latestOnPause() },
                                        show = { fading = it }, commit = onAudioFades,
                                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(28.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Muted + Add audio trigger row
                    Row(
                        modifier = Modifier
                            .width(maxOf(trackRowWidthDp, 180.dp))
                            .height(LAYER_LANE_HEIGHT)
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
        }
        }


        // Active magnetic snap guide line (1.5dp full-height: gold for beat, cyan for cuts/CTI/edges)
        val snapAnchor = activeSnapAnchor
        if (snapAnchor != null) {
            val guideColor = if (snapAnchor.kind == SnapAnchorKind.BEAT_MARKER) {
                BeatDotYellow
            } else {
                TimelineAccent
            }
            val anchorPx = TimelineGeometry.timeUsToPx(snapAnchor.timestampUs, pxPerSec)
            val centerViewportPx = with(density) { halfViewportDp.toPx() }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset((centerViewportPx + anchorPx).roundToInt() - scrollState.value, 0) }
                    .width(1.5.dp)
                    .fillMaxHeight()
                    .background(guideColor)
                    .zIndex(9f),
            )
        }

        // Compact Mute toggle pinned on left rail of the main video track
        if (clips.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = RULER_HEIGHT + 6.dp + (VIDEO_TRACK_HEIGHT - 28.dp) / 2, start = 6.dp)
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(RailToggleBg)
                    .border(
                        width = 1.dp,
                        color = if (isVideoMuted) Color(0xFFFF5C5C).copy(alpha = 0.75f) else TimelineBorder,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .clickable(onClick = onToggleMuteVideo)
                    .zIndex(12f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isVideoMuted) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = if (isVideoMuted) "Unmute video track" else "Mute video track",
                    tint = if (isVideoMuted) Color(0xFFFF5C5C) else Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Subtle bottom fade when multi-track lanes overflow vertically
        if (verticalScrollState.canScrollForward) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, TimelineBg),
                        ),
                    )
                    .zIndex(11f),
            )
        }

        // Overlay the ruler instead of resizing any track or displacing the playhead.
        val trim = activeTrim
        val drag = activeLayerDrag
        val snapLabel = when (activeSnapAnchor?.kind) {
            SnapAnchorKind.CTI -> "Playhead"
            SnapAnchorKind.BEAT_MARKER -> "Beat"
            SnapAnchorKind.VIDEO_CUT -> "Cut"
            SnapAnchorKind.LAYER_EDGE -> "Edge"
            null -> null
        }
        val contextLabel = when {
            fading != null -> fading?.let { (if (it.incoming) "Fade in " else "Fade out ") + preciseDuration(it.value) }
            moving != null -> moving?.let { "Move to " + (it.to + 1) + " / " + clips.size }
            trim != null -> {
                val edge = if (trim.edge == TrimEdge.LEFT) "Start" else "End"
                "$edge · ${preciseDuration(trim.previewEndUs - trim.previewStartUs)}"
            }
            drag?.mode == LayerDragMode.MOVE -> {
                val start = if (drag.kind == LayerKind.AUDIO) drag.previewTimelineStartUs else drag.previewTrimStartUs
                "Move · ${formatClipSeconds(start)}"
            }
            drag != null -> {
                val duration = drag.previewTrimEndUs - drag.previewTrimStartUs
                val visible = if (timelineBoundUs > 0) minOf(duration, timelineBoundUs - drag.previewTimelineStartUs) else duration
                "Trim · ${preciseDuration(visible)}"
            }
            selectedClipId != null -> "Trim ends · Hold to reorder"
            selectedAudioClipId != null -> "Drag to move · Dots to fade"
            selectedImageOverlayId != null -> "Overlay Studio  ›   ·   Drag to move"
            selectedTextOverlayId != null -> "Double-tap text to edit"
            else -> null
        }
        if (contextLabel != null) {
            Text(
                text = if (snapLabel != null && isInteractingWithItem) "$contextLabel · $snapLabel" else contextLabel,
                color = if (isInteractingWithItem) Color.Black else TimelineAccent,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart).zIndex(11f)
                    .widthIn(max = halfViewportDp - 3.dp)
                    .padding(start = 6.dp, top = 3.dp)
                    .background(if (isInteractingWithItem) TimelineAccent else TimelineBg, RoundedCornerShape(5.dp))
                    .then(if (selectedImageOverlayId != null && !isInteractingWithItem)
                        Modifier.background(TimelineAccent.copy(alpha = .13f), RoundedCornerShape(5.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button,
                                onClickLabel = "Open mask, blend and chroma controls", onClick = onOpenStudio)
                    else Modifier)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }

        // Fade scrolling ticks into a fixed, opaque control area.
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(12f)
                .background(Brush.horizontalGradient(
                    0f to TimelineBg.copy(alpha = 0f),
                    0.12f to TimelineBg,
                ))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimelineRailToggle(
                label = "Snap",
                enabled = isSnapEnabled,
                onClick = onToggleSnap,
            )
            Spacer(Modifier.width(1.dp).height(12.dp).background(TimelineBorder))
            TimelineRailToggle(
                label = "Link",
                enabled = isTrackLinkEnabled,
                onClick = onToggleTrackLink,
            )
        }

        // Fixed center white playhead (2dp wide) spanning ruler and all tracks
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxHeight()
                .zIndex(10f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 11.dp, height = 5.dp)
                    .background(Color.White, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)),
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
private fun TimelineRailToggle(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) TimelineAccent else TimelineRulerLabel
    Box(
        modifier = Modifier
            .width(50.dp)
            .height(RULER_HEIGHT + 6.dp)
            .toggleable(
                value = enabled,
                role = androidx.compose.ui.semantics.Role.Switch,
                onValueChange = { onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        if (enabled) {
            Spacer(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp)
                    .width(18.dp).height(2.dp)
                    .background(tint, RoundedCornerShape(1.dp)),
            )
        }
    }
}

@Composable
private fun DraggableLayerPill(
    id: String,
    label: String,
    durationUs: Long,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bgColor: Color,
    borderColor: Color,
    isSelected: Boolean,
    pxPerSec: Float,
    onClick: () -> Unit,
    onBodyDragStart: () -> Unit,
    onBodyDrag: (deltaUs: Long) -> Unit,
    onBodyDragEnd: () -> Unit,
    onTrimDrag: (edge: TrimEdge, deltaUs: Long) -> Unit,
    onTrimDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    motion: MotionTrack? = null,
    playhead: Long? = null,
    waveform: Modifier? = null,
    modifier: Modifier = Modifier,
) {
    val latestPxPerSec by rememberUpdatedState(pxPerSec)
    val latestOnBodyDragStart by rememberUpdatedState(onBodyDragStart)
    val latestOnBodyDrag by rememberUpdatedState(onBodyDrag)
    val latestOnBodyDragEnd by rememberUpdatedState(onBodyDragEnd)
    val latestOnTrimDrag by rememberUpdatedState(onTrimDrag)
    val latestOnTrimDragEnd by rememberUpdatedState(onTrimDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    val pillShape = RoundedCornerShape(4.dp)

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(pillShape)
                .background(bgColor)
                .then(waveform ?: Modifier)
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) TimelineAccent else borderColor.copy(alpha = .18f),
                    shape = pillShape,
                )
                .clickable(onClick = onClick)
                .then(
                    if (isSelected) {
                        Modifier.timelineDrag(
                            key = id, start = latestOnBodyDragStart,
                            change = { latestOnBodyDrag(signedPxToDeltaUs(it, latestPxPerSec)) },
                            end = latestOnBodyDragEnd, cancel = latestOnDragCancel,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (isSelected) 14.dp else 6.dp)
                .padding(bottom = if (waveform != null) 9.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(13.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = remember(durationUs) { formatClipSeconds(durationUs) },
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }

        motion?.let { KeyMarkers(it, playhead.takeIf { isSelected }) }
        if (isSelected) {
            LayerTrimHandle(
                edge = TrimEdge.LEFT,
                onDragStart = onBodyDragStart,
                onDragDeltaPx = { deltaPx ->
                    latestOnTrimDrag(TrimEdge.LEFT, signedPxToDeltaUs(deltaPx, latestPxPerSec))
                },
                onDragEnd = latestOnTrimDragEnd,
                onDragCancel = latestOnDragCancel,
                modifier = Modifier.align(Alignment.CenterStart),
            )
            LayerTrimHandle(
                edge = TrimEdge.RIGHT,
                onDragStart = onBodyDragStart,
                onDragDeltaPx = { deltaPx ->
                    latestOnTrimDrag(TrimEdge.RIGHT, signedPxToDeltaUs(deltaPx, latestPxPerSec))
                },
                onDragEnd = latestOnTrimDragEnd,
                onDragCancel = latestOnDragCancel,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun LayerTrimHandle(
    edge: TrimEdge,
    onDragStart: () -> Unit,
    onDragDeltaPx: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {

    val shape = if (edge == TrimEdge.LEFT) {
        RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
    } else {
        RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
    }

    Box(
        modifier = modifier
            .widthIn(max = 66.dp)
            .fillMaxWidth(.36f)
            .fillMaxHeight()
            .timelineDrag(edge, start = onDragStart, change = onDragDeltaPx, end = onDragEnd, cancel = onDragCancel),
        contentAlignment = if (edge == TrimEdge.LEFT) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Box(Modifier.width(LAYER_HANDLE_VISUAL_WIDTH).fillMaxHeight().background(Color.White, shape),
            contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(14.dp)
                    .background(TimelineHandleGrip, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun TimelineRuler(
    window: IntRange,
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
        val minorStepUs = (majorStepUs / 4L).coerceAtLeast(1L)
        val maxUs = minOf(totalDurationUs + majorStepUs,
            TimelineGeometry.pxToTimeUs(window.last.toFloat(), pxPerSec) + majorStepUs)
        val baselineY = size.height

        val leftUs = TimelineGeometry.pxToTimeUs(window.first.toFloat(), pxPerSec)
        var tickUs = (leftUs / majorStepUs - 1).coerceAtLeast(0L) * majorStepUs
        while (tickUs <= maxUs) {
            val x = TimelineGeometry.timeUsToPx(tickUs, pxPerSec)
            if (x > size.width + 40f) break

            val isMajor = tickUs % majorStepUs == 0L
            val tickHeight = when {
                isMajor -> 9.dp
                tickUs % (majorStepUs / 2L) == 0L -> 5.dp
                else -> 3.dp
            }.toPx()
            drawLine(
                color = if (isMajor) TimelineRulerLabel else TimelineRulerTick,
                start = Offset(x, baselineY - tickHeight),
                end = Offset(x, baselineY),
                strokeWidth = if (isMajor) 1.dp.toPx() else .65.dp.toPx(),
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
    window: IntRange,
    leftPx: Float,
    playhead: Long,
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
    val clipShape = RoundedCornerShape(4.dp)

    Box(modifier = modifier) {
        // Filmstrip tiles + duration badge
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(clipShape)
                .background(TimelineTilePlaceholder)
                .border(
                    width = if (isSelected) 2.5.dp else 1.dp,
                    color = if (isSelected) TimelineAccent else Color.Transparent,
                    shape = clipShape,
                )
                .clickable(onClick = onClick),
        ) {
            val widthPx = with(LocalDensity.current) { clipWidthDp.toPx() }
            val tiles = TimelineGeometry.visibleTiles(window, leftPx, widthPx, tileCount)
            val tileWidth = clipWidthDp / tileCount
            for (index in tiles) {
                key(index) {
                    val fraction = if (tileCount == 1) 0f else index.toFloat() / tileCount.toFloat()
                    val sourceTimeUs = clip.trimStartUs + (clip.trimmedDurationUs * fraction).toLong()
                    FilmstripTile(
                        sourceUri = clip.sourceUri,
                        timestampUs = sourceTimeUs,
                        thumbnailExtractor = thumbnailExtractor,
                        modifier = Modifier
                            .offset(x = tileWidth * index)
                            .width(tileWidth + with(LocalDensity.current) { 1.toDp() })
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
                    text = remember(clip.trimmedDurationUs) { formatClipSeconds(clip.trimmedDurationUs) },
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

        KeyMarkers(clip.motion(0L), playhead.takeIf { isSelected })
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
            .timelineDrag(
                key = originalClip.id to edge, start = latestOnDragStart,
                change = { dx ->
                    val preview = TimelineGeometry.computeTrimPreview(
                        clip = latestClip, edge = edge, deltaUs = signedPxToDeltaUs(dx, latestPxPerSec),
                    )
                    latestOnDrag(edge, preview)
                },
                end = latestOnDragEnd, cancel = latestOnDragCancel,
            ),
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
                    .height(23.dp)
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
    // Retain the last frame from this source while the replacement tile decodes during zoom.
    var bitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }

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

private fun preciseDuration(us: Long) = String.format(Locale.US, "%.2f s", us.coerceAtLeast(0L) / 1_000_000.0)

private fun formatClipSeconds(durationUs: Long): String {
    val seconds = (durationUs / 1_000_000f).coerceAtLeast(0f)
    return String.format(Locale.US, "%.1fs", seconds)
}
