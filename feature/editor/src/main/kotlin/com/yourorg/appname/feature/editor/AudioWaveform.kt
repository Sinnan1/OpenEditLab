package com.yourorg.appname.feature.editor

import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yourorg.appname.core.lyrics.TimelineAudioExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sqrt

// The audio extractor returns mono 16 kHz PCM. Keep one peak per 10 ms.
internal fun waveformPeaks(samples: FloatArray): FloatArray {
    val peaks = FloatArray((samples.size + 159) / 160)
    samples.forEachIndexed { i, sample ->
        val bin = i / 160
        peaks[bin] = maxOf(peaks[bin], abs(sample).coerceAtMost(1f))
    }
    return peaks
}

private const val CHUNK = 8_000_000L
private data class Window(val source: String, val start: Long, val length: Long)
private val cache = LruCache<Window, FloatArray>(96)
private val decoder = Semaphore(1)

internal fun waveformWindows(origin: Long, end: Long, center: Long, radius: Long): LongRange {
    val left = maxOf(origin, center - radius)
    val right = minOf(end, center + radius)
    return if (left >= right) LongRange.EMPTY else left / CHUNK .. (right - 1) / CHUNK
}

@Composable
internal fun audioWaveform(
    uri: String, sourceDuration: Long, origin: Long, duration: Long,
    center: Long, radius: Long, muted: Boolean,
): Modifier {
    val context = LocalContext.current.applicationContext
    val end = minOf(origin + duration, sourceDuration)
    val windows = waveformWindows(origin, end, center, radius)
    val data = mutableListOf<Pair<Long, FloatArray>>()
    for (index in windows) {
        val start = index * CHUNK
        val window = Window(uri, start, minOf(CHUNK, sourceDuration - start))
        key(window) {
            val peaks by produceState(cache.get(window), window) {
                if (value != null) return@produceState
                value = withContext(Dispatchers.IO) {
                    decoder.withPermit {
                        cache.get(window) ?: run {
                            val result = TimelineAudioExtractor(context)
                                .extractSingleAudioClipWindow(uri, start, window.length)
                            ensureActive()
                            waveformPeaks(result.samples).also { cache.put(window, it) }
                        }
                    }
                }
            }
            peaks?.let { data.add(start to it) }
        }
    }
    if (data.isEmpty() || duration <= 0) return Modifier
    return remember(data, origin, end, duration, muted) {
        Modifier.drawBehind {
            val step = 2.5.dp.toPx()
            val mid = size.height - 7.dp.toPx()
            val ink = Color(0xff60ebc3).copy(alpha = if (muted) .25f else .9f)
            val pxPerUs = size.width / duration
            for ((start, peaks) in data) {
                var i = ((origin - start).coerceAtLeast(0L) / 10_000L).toInt()
                while (i < peaks.size && start + i * 10_000L < end) {
                    val t = start + i * 10_000L
                    val x = ((t - origin) * pxPerUs).coerceAtLeast(0f)
                    var peak = 0f
                    var energy = 0f
                    val first = i
                    do {
                        val amplitude = peaks[i++]
                        peak = maxOf(peak, amplitude)
                        energy += amplitude * amplitude
                    } while (i < peaks.size && start + i * 10_000L < end &&
                        (start + i * 10_000L - t)*pxPerUs < step)
                    // Preserve short attacks while distinguishing sustained sound from gaps.
                    val strength = .35f * peak + .65f * sqrt(energy / (i-first))
                    val h = strength * 5.dp.toPx()
                    drawLine(ink, Offset(x, mid - h), Offset(x, mid + h), 1.5.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}
