package com.yourorg.appname.feature.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

internal val LocalTimelineDrag = staticCompositionLocalOf<TimelineDrag> { error("Missing timeline viewport") }

// Share the viewport's pointer coordinates. A handle's local coordinates change as it moves.
internal class TimelineDrag {
    var x = 0f
    var blocked = false
    private var scrolled = false
    var settleViewport: () -> Unit = {}
    var active by mutableStateOf(false)
        private set
    private var update: ((Float) -> Unit)? = null
    private var travel = 0f
    private var moved = false

    fun begin(callback: (Float) -> Unit) {
        travel = 0f
        moved = false
        update = callback
        scrolled = false
        active = true
    }

    fun move(px: Float) {
        if (blocked || !active) return
        travel += px
        if (abs(travel) > 1f) moved = true
        update?.invoke(travel)
    }

    fun stop(commit: Boolean = false) {
        if (commit && scrolled && !blocked) settleViewport()
        active = false
        update = null
    }

    suspend fun follow(scroll: ScrollState, width: Int, density: Float, limit: Int) {
        var last = withFrameNanos { it }
        while (active && !blocked) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
            if (!active || !moved || blocked) continue
            val speed = edgeSpeed(x, width, density)
            if (speed == 0f) continue
            val before = scroll.value
            val distance = (speed * dt).coerceIn(-before.toFloat(), (limit - before).coerceAtLeast(0).toFloat())
            scroll.dispatchRawDelta(distance)
            val consumed = scroll.value - before
            if (consumed != 0) {
                scrolled = true
                move(consumed.toFloat())
            }
        }
    }
}

internal fun edgeSpeed(x: Float, width: Int, density: Float): Float {
    val band = minOf(48f * density, width / 3f)
    if (band <= 0f) return 0f
    val depth = ((band - minOf(x, width - x)) / band).coerceIn(0f, 1f)
    return (if (x < width / 2f) -1 else 1) * 360f * density * depth * depth
}

internal fun reorderShift(index: Int, from: Int, to: Int, width: Float): Float = when {
    index > from && index <= to -> -width
    index < from && index >= to -> width
    else -> 0f
}

internal fun reorderTarget(layouts: List<ClipLayout>, index: Int, travel: Float): Int {
    val source = layouts[index]
    val edge = source.leftPx + travel + if (travel > 0) source.widthPx else 0f
    var target = index
    while (travel > 0 && target < layouts.lastIndex) {
        val next = layouts[target + 1]
        if (edge < next.leftPx + next.widthPx / 2) break
        target++
    }
    while (travel < 0 && target > 0) {
        val previous = layouts[target - 1]
        if (edge > previous.leftPx + previous.widthPx / 2) break
        target--
    }
    return target
}

@Composable
internal fun Modifier.timelineDrag(
    key: Any, longPress: Boolean = false,
    start: () -> Unit, change: (Float) -> Unit, end: () -> Unit, cancel: () -> Unit,
): Modifier {
    val controller = LocalTimelineDrag.current
    val begin by rememberUpdatedState(start)
    val update by rememberUpdatedState(change)
    val finish by rememberUpdatedState(end)
    val abort by rememberUpdatedState(cancel)
    return pointerInput(key, longPress, controller) {
        var owns = false
        fun acquire() {
            if (controller.active || controller.blocked) return
            owns = true
            controller.begin { update(it) }
            begin()
        }
        fun release(commit: Boolean) {
            if (!owns) return
            owns = false
            controller.stop(commit)
            if (commit && !controller.blocked) finish() else abort()
        }
        try {
            if (longPress) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { acquire() }, onDragEnd = { release(true) },
                    onDragCancel = { release(false) },
                ) { event, offset ->
                    if (owns) { event.consume(); controller.move(offset.x) }
                }
            } else {
                detectHorizontalDragGestures(
                    onDragStart = { acquire() }, onDragEnd = { release(true) },
                    onDragCancel = { release(false) },
                ) { event, dx ->
                    if (owns) { event.consume(); controller.move(dx) }
                }
            }
        } finally {
            release(false)
        }
    }
}
