package com.yourorg.appname.feature.editor

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import com.yourorg.appname.core.engine.RenderedScrubFrames
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.engine.CompositionCompiler
import com.yourorg.appname.core.model.*
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import com.yourorg.appname.core.overlays.TimelineBitmapOverlay
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.min

/** Only the preview compiler sees this copy. Edits and exports retain original URIs. */
internal fun Project.previewCopy(files: Map<String, String>): Project =
    if (files.isEmpty()) this else copy(videoClips = videoClips.map { clip ->
        files[clip.sourceUri]?.let { clip.copy(sourceUri = it) } ?: clip
    })

internal fun List<ImageOverlay>.previewLayers(files: Map<String, String>) = map { layer ->
    if (layer.video == null) layer else files[layer.sourceUri]?.let { layer.copy(sourceUri = it) } ?: layer
}

internal const val STEP_US = 200_000L
private const val RADIUS = 75

/** Preserve source trim and rotation, fitting the base video to the same canvas as Media3. */
internal fun Project.scrubLayers(files: Map<String, String>, width: Int, height: Int): List<ImageOverlay>? {
    if (imageOverlays.any { it.style != OverlayStyle() }) return null
    var start = 0L
    val base = videoClips.map { clip ->
        if (clip.keys.isNotEmpty() || !clip.transform.isIdentity || !clip.adjustments.isNeutral() ||
            clip.effects.isNotEmpty() || clip.outTransition != null) return null
        val uri = files[clip.sourceUri] ?: return null
        val rotated = clip.rotationDegrees % 180 != 0
        val w = if (rotated) clip.height else clip.width
        val h = if (rotated) clip.width else clip.height
        if (w <= 0 || h <= 0) return null
        val scale = min(1f, w.toFloat() * height / (h * width))
        ImageOverlay(id = "base-" + clip.id, sourceUri = uri, startUs = start,
            endUs = start + clip.trimmedDurationUs, zIndex = Int.MIN_VALUE, scale = scale,
            video = OverlayVideo(clip.sourceDurationUs, w, h, clip.trimStartUs))
            .also { start = it.endUs }
    }
    return base + imageOverlays.previewLayers(files)
}

// Decode in forward runs on both sides of the playhead, avoiding a decoder flush per sample.
internal fun scrubOrder(center: Long, last: Long): List<Long> = buildList {
    for (distance in 0 until RADIUS step 10) {
        val end = min(distance + 10, RADIUS)
        for (offset in distance until end) if (center + offset <= last) add(center + offset)
        for (offset in end downTo distance + 1) if (center >= offset) add(center - offset)
    }
}

// Sample the actual cut as well as the regular grid so the previous clip cannot flash
// at the start of the next one. Include visibility boundaries for stacked layers.
internal class ScrubTimes(project: Project?) {
    private val boundaries = buildSet<Long> {
        var start = 0L
        for (clip in project?.videoClips.orEmpty()) {
            add(start)
            start += clip.trimmedDurationUs
        }
        project?.imageOverlays?.forEach { add(it.startUs); add(it.endUs) }
        project?.textOverlays?.forEach { add(it.startUs); add(it.endUs) }
        project?.lyricCues?.forEach { add(it.startUs); add(it.endUs) }
    }.filter { it >= 0 && it < (project?.totalDurationUs ?: 0) }.sorted()
    private val byBucket = boundaries.groupBy { it / STEP_US }

    fun at(timeUs: Long): Long {
        val grid = timeUs / STEP_US * STEP_US
        val index = boundaries.binarySearch(timeUs)
        val prior = if (index >= 0) index else -index - 2
        return maxOf(grid, boundaries.getOrNull(prior) ?: 0L)
    }

    fun samples(bucket: Long): List<Long> =
        (listOf(bucket * STEP_US) + byBucket[bucket].orEmpty()).distinct()
}

internal fun needsOverlaySeek(
    rendered: Boolean, playRequested: Boolean, editing: Boolean, expectedUs: Long, currentUs: Long,
) = !rendered && !playRequested && !editing && expectedUs == currentUs

// A layer can move in time. Invalidate both spans, including the area it vacated.
internal fun reusableSamples(before: Project, after: Project): (Long) -> Boolean {
    if (before.videoClips != after.videoClips || before.aspectRatio != after.aspectRatio ||
        before.lyricStyle != after.lyricStyle || before.lyricCues != after.lyricCues) return { false }
    val dirty = mutableListOf<LongRange>()
    fun <T> changed(old: List<T>, new: List<T>, id: (T) -> String, span: (T) -> LongRange) {
        if (old == new) return
        val previous = old.associateBy(id)
        val next = new.associateBy(id)
        for (item in old) if (item != next[id(item)]) dirty.add(span(item))
        for (item in new) if (item != previous[id(item)]) dirty.add(span(item))
    }
    changed(before.imageOverlays, after.imageOverlays, { it.id }) { it.startUs until it.endUs }
    changed(before.textOverlays, after.textOverlays, { it.id }) { it.startUs until it.endUs }
    return { time -> dirty.none { time in it } }
}

internal class ScrubCache(private val cacheMb: Int, private val project: Project?, previous: ScrubCache? = null) {
    private val times = ScrubTimes(project)
    private val frames = object : LruCache<Long, Bitmap>(cacheMb.coerceAtLeast(1) * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }
    init {
        // Only immutable frame references cross generations. A cancelled decoder can
        // finish in the old LRU without publishing stale pixels into the new one.
        if (project != null && previous?.project != null && cacheMb > 0) {
            val keep = reusableSamples(previous.project, project)
            for ((time, bitmap) in previous.frames.snapshot()) {
                if (keep(time) && !bitmap.isRecycled) frames.put(time, bitmap)
            }
        }
    }
    fun get(us: Long): Bitmap? = frames.get(times.at(us))

    @OptIn(UnstableApi::class)
    suspend fun fill(context: Context, project: Project, files: Map<String, String>, cache: OverlayBitmapCache,
                     fonts: FontRegistry?, centerUs: Long) = withContext(Dispatchers.IO) {
        val (w, h) = CompositionCompiler.outputDimensions(project.aspectRatio, 144)
        val last = (project.totalDurationUs - 1).coerceAtLeast(0) / STEP_US
        val order = scrubOrder((centerUs / STEP_US).coerceIn(0, last), last)
            .flatMap(times::samples)
            .take(cacheMb * 1024 * 1024 / (w * h * 4))
            .filter { frames.get(it) == null }
        if (order.isEmpty()) return@withContext
        val layers = project.scrubLayers(files, w, h)
        if (layers == null) {
            val preview = project.previewCopy(files).copy(imageOverlays = project.imageOverlays.previewLayers(files))
            RenderedScrubFrames.fill(context, preview, cache, fonts, order) { time, bitmap ->
                if (!bitmap.isRecycled) frames.put(time, bitmap)
            }
            return@withContext
        }
        val renderer = TimelineBitmapOverlay({ layers }, cache, w, h, { project.textOverlays },
            { project.lyricCues }, { project.lyricStyle }, fonts)
        try {
            var count = 0
            for (index in order) {
                ensureActive()
                if (frames.get(index) != null) continue
                val bitmap = renderer.getBitmap(index)
                if (bitmap.width == w && bitmap.height == h) {
                    // Renderer reuses its two buffers. Never publish a mutable render target.
                    frames.put(index, bitmap.copy(Bitmap.Config.ARGB_8888, false))
                    count++
                }
            }
            if (count > 0) Log.d("PreviewProxies", "Scrub cache added $count frames")
        } finally {
            renderer.release()
        }
    }
}

@Composable
internal fun ProxyPreview(
    project: Project, files: Map<String, String>, frames: ScrubCache,
    cache: OverlayBitmapCache, fonts: FontRegistry?, player: Player,
    position: () -> Long, scrub: () -> Long?, playing: Boolean,
) {
    if (playing) return
    val context = LocalContext.current.applicationContext
    val currentPosition by rememberUpdatedState(position)
    val currentScrub by rememberUpdatedState(scrub)
    var shown by remember(frames) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(frames) {
        snapshotFlow { currentScrub() }.collectLatest { drag ->
            if (drag != null) {
                shown = frames.get(drag)
                delay(170)
            }
            if (shown != null) {
                // Keep the preview visible during the handoff to the precise paused frame.
                delay(50)
                withTimeoutOrNull(1200) {
                    while (player.playbackState == Player.STATE_BUFFERING) delay(32)
                }
                shown = null
            }
        }
    }
    LaunchedEffect(frames) {
        snapshotFlow { if (currentScrub() != null) null else currentPosition() / STEP_US }
            .collectLatest { sample ->
                if (sample == null) return@collectLatest
                delay(550)
                try {
                    frames.fill(context, project, files, cache, fonts, sample * STEP_US)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("PreviewProxies", "Scrub fallback: " + e.javaClass.simpleName)
                }
            }
    }
    shown?.let {
        Image(it.asImageBitmap(), null, Modifier.fillMaxSize().background(Color.Black))
    }
}
