package com.yourorg.appname.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yourorg.appname.core.model.AudioClip

internal data class FadePreview(val id: String, val incoming: Boolean, val value: Long)

@Composable
internal fun AudioFadeHandles(
    clip: AudioClip, duration: Long, preview: FadePreview?,
    pause: () -> Unit, show: (FadePreview?) -> Unit,
    commit: (String, Long, Long) -> Unit, modifier: Modifier,
) {
    if (duration <= 0L) return
    val (initialIn, initialOut) = clip.fadesFor(duration)
    val edit = preview?.takeIf { it.id == clip.id }
    val fadeIn = edit?.takeIf { it.incoming }?.value ?: initialIn
    val fadeOut = edit?.takeUnless { it.incoming }?.value ?: initialOut
    BoxWithConstraints(modifier.background(Color(0xFF12332F))) {
        val width = maxWidth
        val px = with(LocalDensity.current) { width.toPx() }.coerceAtLeast(1f)
        val touch = minOf(32.dp, width / 2)
        val ink = Color(0xFF79F2CE)
        Canvas(Modifier.fillMaxSize()) {
            val top = size.height * .26f
            val bottom = size.height * .85f
            val a = Offset(size.width * fadeIn / duration, top)
            val b = Offset(size.width * (1f - fadeOut.toFloat() / duration), top)
            drawLine(ink, Offset(0f, bottom), a, 1.5.dp.toPx())
            drawLine(ink.copy(alpha = .5f), a, b, 1.dp.toPx())
            drawLine(ink, b, Offset(size.width, bottom), 1.5.dp.toPx())
        }
        for (incoming in listOf(true, false)) {
            var lastValue by remember(clip.id, incoming) { mutableLongStateOf(0L) }
            val amount = if (incoming) fadeIn else fadeOut
            val inset = (width * (amount.toFloat() / duration) - touch / 2)
                .coerceIn(0.dp, width / 2 - touch)
            Box(
                Modifier.align(if (incoming) Alignment.CenterStart else Alignment.CenterEnd)
                    .offset(x = if (incoming) inset else -inset)
                    .width(touch).fillMaxHeight()
                    .semantics { contentDescription = if (incoming) "Fade in" else "Fade out" }
                    .timelineDrag(
                        key = clip.id to incoming,
                        start = {
                            lastValue = amount
                            pause()
                        },
                        change = { dx ->
                            val delta = (dx / px * duration).toLong()
                            val value = if (incoming) initialIn + delta else initialOut - delta
                            lastValue = value.coerceIn(0L, duration / 2)
                            show(FadePreview(clip.id, incoming, lastValue))
                        },
                        end = {
                            // Release can arrive before the final preview recomposes.
                            if (incoming) commit(clip.id, lastValue, clip.fadeOutUs)
                            else commit(clip.id, clip.fadeInUs, lastValue)
                            show(null)
                        },
                        cancel = { show(null) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(12.dp).background(ink, CircleShape).border(2.dp, Color.White, CircleShape))
            }
        }
    }
}
