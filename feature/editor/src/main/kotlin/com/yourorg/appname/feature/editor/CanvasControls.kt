package com.yourorg.appname.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yourorg.appname.core.model.*
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import kotlin.math.*

internal data class CanvasTargets(
    val project: Project?, val time: Long, val cache: OverlayBitmapCache, val enabled: Boolean,
    val select: (CanvasBox) -> Unit, val duplicate: () -> Unit, val delete: () -> Unit,
)

@Composable
internal fun canvasBoxes(targets: CanvasTargets, fonts: FontRegistry, w: Float, h: Float): List<CanvasBox> {
    val project = targets.project ?: return emptyList()
    val boxes = mutableListOf<CanvasBox>()
    val images = remember(project.imageOverlays) { project.imageOverlays.sortedBy { it.zIndex } }
    val texts = remember(project.textOverlays) { project.textOverlays.sortedBy { it.zIndex } }
    for (source in images) {
        if (targets.time !in source.startUs until source.endUs) continue
        val layer = source.atTime(targets.time)
        if (layer.opacity <= 0f) continue
        key(layer.id) {
            val video = layer.video
            val ratio by produceState(1f, source.sourceUri, video) {
                if (video != null) value = video.width.toFloat() / video.height.coerceAtLeast(1)
                else targets.cache.preload(source.sourceUri)?.let { value = it.width.toFloat() / it.height }
            }
            boxes.add(CanvasBox(layer.id, false, w*layer.xNorm, h*layer.yNorm,
                w*layer.scale, w*layer.scale / ratio.coerceAtLeast(.1f), layer.rotationDegrees))
        }
    }
    for (source in texts) {
        if (targets.time !in source.startUs until source.endUs || source.text.isBlank()) continue
        val layer = source.atTime(targets.time)
        if (layer.opacity <= 0f) continue
        key(layer.id) {
            val bounds = remember(source, fonts) { textBounds(source, fonts) }
            boxes.add(textBox(layer, bounds, w, h))
        }
    }
    return boxes
}

private fun textBox(layer: TextOverlay, bounds: TextBounds, w: Float, h: Float): CanvasBox {
    val factor = w / 720f * layer.scale
    val radians = Math.toRadians(layer.rotationDegrees.toDouble())
    return CanvasBox(layer.id, true, w*layer.xNorm + bounds.offset*factor*cos(radians).toFloat(),
        h*layer.yNorm + bounds.offset*factor*sin(radians).toFloat(),
        bounds.width*factor, bounds.height*factor, layer.rotationDegrees)
}

private val guideColor = Color(0xFF00D1FF)
private enum class Grip { Resize, Rotate, Copy, Delete }

@Composable
internal fun BoxScope.CanvasControls(
    text: TextOverlay?, image: ImageOverlay?, fonts: FontRegistry, imageRatio: Float,
    w: Float, h: Float, boxes: List<CanvasBox>, targets: CanvasTargets, snap: Boolean,
    onChange: (MotionKey) -> Unit, onCommit: (MotionKey) -> Unit,
    onTap: (Offset) -> Unit, onEdit: () -> Unit,
) {
    val pose = text?.pose(0) ?: image?.pose(0) ?: return
    val box = if (text != null) {
        val bounds = remember(text.copy(xNorm=0f, yNorm=0f, rotationDegrees=0f, scale=1f), fonts) {
            textBounds(text, fonts)
        }
        textBox(text, bounds, w, h)
    } else CanvasBox(image!!.id, false, w*pose.x, h*pose.y, w*pose.scale,
        w*pose.scale / imageRatio.coerceAtLeast(.1f), pose.rotation)
    val latest by rememberUpdatedState(pose)
    val currentBox by rememberUpdatedState(box)
    val peers by rememberUpdatedState(boxes)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val tap by rememberUpdatedState(onTap)
    val edit by rememberUpdatedState(onEdit)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var gx by remember(box.id) { mutableStateOf<AlignmentResult?>(null) }
    var gy by remember(box.id) { mutableStateOf<AlignmentResult?>(null) }
    var dragging by remember(box.id) { mutableStateOf(false) }
    val radius = with(density) { 5.dp.toPx() }
    Box(Modifier.fillMaxSize()
        .pointerInput(box.id, targets.enabled) {
            detectTapGestures(onTap = { tap(it) }, onDoubleTap = { point ->
                if (currentBox.text && currentBox.contains(point.x, point.y, radius)) edit() else tap(point)
            })
        }
        .pointerInput(box.id, w, h, snap) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val initial = currentBox
                val other = peers.filter { it.id != initial.id }
                val xs = other.map { it.x-it.halfX..it.x+it.halfX }.sortedBy { it.start }
                val ys = other.map { it.y-it.halfY..it.y+it.halfY }.sortedBy { it.start }
                val origin = latest
                var raw = origin
                var output = raw
                var angleHeld = false
                var total = Offset.Zero
                try {
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.any { it.pressed }
                        if (pressed) {
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            val turn = event.calculateRotation()
                            total += pan
                            if (!dragging && total.getDistance() < viewConfiguration.touchSlop && zoom == 1f && turn == 0f) continue
                            val delta = if (dragging) pan else total
                            dragging = true
                            raw = raw.copy(x = (raw.x + delta.x/w).coerceIn(0f,1f),
                                y = (raw.y + delta.y/h).coerceIn(0f,1f),
                                scale = (raw.scale * zoom).coerceIn(.05f,3f),
                                rotation = TimelineOperations.normalizeRotationDegrees(raw.rotation + turn))
                            val angle = (raw.rotation / 45f).roundToInt() * 45f
                            val lock = snap && event.changes.size > 1 && abs(raw.rotation-angle) <= 3f
                            val rotation = if (lock) angle else if (turn == 0f) output.rotation else raw.rotation
                            val candidate = initial.copy(width = initial.width * raw.scale / origin.scale,
                                height = initial.height * raw.scale / origin.scale, angle = rotation)
                            val offset = ((initial.x - origin.x*w) * initial.c + (initial.y - origin.y*h) * initial.s) *
                                raw.scale / origin.scale
                            val dx = offset * candidate.c
                            val dy = offset * candidate.s
                            val x = alignAxis(raw.x*w+dx, candidate.halfX, w, xs,
                                if (!snap) 0f else if (gx?.guide != null) radius*1.5f else radius)
                            val y = alignAxis(raw.y*h+dy, candidate.halfY, h, ys,
                                if (!snap) 0f else if (gy?.guide != null) radius*1.5f else radius)
                            if ((x.guide != null && gx?.guide != x.guide) || (y.guide != null && gy?.guide != y.guide) ||
                                (lock && !angleHeld)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            gx = x
                            gy = y
                            angleHeld = lock
                            val next = raw.copy(x = ((x.center-dx)/w).coerceIn(0f,1f),
                                y = ((y.center-dy)/h).coerceIn(0f,1f), rotation = rotation)
                            if (next != output) change(next)
                            output = next
                            event.changes.forEach { it.consume() }
                        }
                    } while (pressed)
                    if (dragging) commit(output)
                } finally {
                    dragging = false
                    gx = null
                    gy = null
                }
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            if (dragging && snap) {
                drawRect(guideColor.copy(alpha=.35f), Offset(.05f*w,.05f*h),
                    androidx.compose.ui.geometry.Size(.9f*w,.9f*h), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                gx?.guide?.let { drawLine(guideColor, Offset(it,0f), Offset(it,h), 1.dp.toPx()) }
                gy?.guide?.let { drawLine(guideColor, Offset(0f,it), Offset(w,it), 1.dp.toPx()) }
                gx?.gaps?.forEach { drawLine(Color.Yellow,Offset(it.start,box.y),Offset(it.endInclusive,box.y),3.dp.toPx()) }
                gy?.gaps?.forEach { drawLine(Color.Yellow,Offset(box.x,it.start),Offset(box.x,it.endInclusive),3.dp.toPx()) }
            }

        }
        Box(Modifier.offset { IntOffset((box.x-box.width/2).roundToInt(),(box.y-box.height/2).roundToInt()) }
            .requiredSize(with(density){box.width.toDp()},with(density){box.height.toDp()})
            .graphicsLayer { rotationZ = box.angle }.border(1.dp, guideColor))
    }
    if (targets.enabled && !dragging) {
        for (grip in Grip.entries) key(grip) {
            val sx = if (grip == Grip.Copy || grip == Grip.Rotate) -1 else 1
            val sy = if (grip == Grip.Copy || grip == Grip.Delete) -1 else 1
            val r = with(density) { 19.dp.toPx() }.coerceAtMost(min(w,h)/2)
            // Reserve the keyframe strip and keep both handles reachable at canvas edges.
            val xGap = max(box.halfX, r * 1.3f)
            val left = (box.x - xGap).coerceIn(r, max(r, w - 3*r))
            val x = if (sx < 0) left else (box.x + xGap).coerceIn(min(left + 2*r, w-r), w-r)
            val bottom = if (box.x + xGap > w * .55f) max(3*r, h-3*r) else h-r
            val yGap = max(box.halfY, r * 1.3f)
            val top = (box.y - yGap).coerceIn(r, max(r, bottom - 2*r))
            val y = if (sy < 0) top else (box.y + yGap).coerceIn(min(top + 2*r, bottom), bottom)
            val action = when (grip) {
                Grip.Copy -> Modifier.clickable(onClick = targets.duplicate)
                Grip.Delete -> Modifier.clickable(onClick = targets.delete)
                else -> Modifier.pointerInput(box.id, grip) {
                    var start = latest
                    var result = start
                    var vector = Offset.Zero
                    var base = Offset.Zero
                    detectDragGestures(
                        onDragStart = {
                            start = latest
                            result = start
                            val b = currentBox
                            base = Offset(sx*max(b.halfX,r), sy*max(b.halfY,r))
                            vector = base
                        },
                        onDragEnd = { commit(result) },
                        onDragCancel = { commit(start) },
                    ) { event, amount ->
                        event.consume()
                        vector += amount
                        if (grip == Grip.Resize) {
                            result = start.copy(scale = (start.scale*vector.getDistance()/base.getDistance()).coerceIn(.05f,3f))
                        } else {
                            val delta = atan2(vector.y,vector.x)-atan2(base.y,base.x)
                            val degrees = TimelineOperations.normalizeRotationDegrees(start.rotation + delta*180f/PI.toFloat())
                            val nearest = (degrees/45f).roundToInt()*45f
                            result = start.copy(rotation = if (snap && abs(degrees-nearest)<3f) nearest else degrees)
                        }
                        change(result)
                    }
                }
            }
            Box(Modifier.align(Alignment.TopStart).offset { IntOffset((x-r).roundToInt(),(y-r).roundToInt()) }
                .size(38.dp).then(action), contentAlignment = Alignment.Center) {
                val icon = when(grip) {
                    Grip.Copy -> Icons.Rounded.ContentCopy
                    Grip.Delete -> Icons.Rounded.DeleteOutline
                    Grip.Rotate -> Icons.Rounded.RotateRight
                    Grip.Resize -> Icons.Rounded.OpenInFull
                }
                Icon(icon, grip.name, Modifier.size(24.dp).background(Color(0xEE151518), CircleShape)
                    .padding(4.dp), tint = Color.White)
            }
        }
    }
}
